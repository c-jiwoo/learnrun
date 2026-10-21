package com.learnrun.core.fixtures.tracking

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.LiveGap
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeState
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.VoiceGuidance
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/**
 * 003·007·008이 006 엔진 없이 정책·판정을 확인하는 fake 엔진(T010). 위치·센서 대신 초마다 [speedMps]·[liveGap]·[cadenceSpm]을 쓴다.
 * 1초 tick과 [PolicyDecision.wakeAtMovingMs] 예약 tick을 실제 엔진과 같은 순서로 부르고, 일시정지 중에는 이동 시간을 늘리지 않는다.
 * 음성 요청은 [voiceRequests]에 쌓고 곧바로 Spoken으로 돌려준다(등록되지 않은 키는 UNKNOWN_PHRASE).
 */
class FakeRunEngine(
    private val start: RunStartSnapshot,
    private val kind: RunKind,
    private val policy: RunPolicy = StageRunPolicy,
    private val policyInput: PolicyInput = NoPolicyInput,
    private val mode: RunMode = RunMode.PHONE,
    val clock: ReplayClock = ReplayClock(),
    private val phrases: PhraseRegistry? = null,
) : RunSessionReader,
    VoiceGuidance,
    MetronomeRequests {
    val runId: RunId get() = start.runId

    /** 다음 초부터 쓸 Doppler 속도. 0이면 멈춘 것으로 본다. */
    var speedMps: Double = TrackReplaySource.EASY_SPEED_MPS
    var liveGap: LiveGap? = null
    var cadenceSpm: Double? = 170.0
    var heartRateBpm: Int? = null
    var signalLost: Boolean = false

    private val snapshotFlow = MutableStateFlow<RunSessionSnapshot?>(null)
    private val eventFlow = MutableSharedFlow<RunEvent>(extraBufferCapacity = 256)
    private val sampleFlow = MutableSharedFlow<RunSample>(extraBufferCapacity = 120)
    private val resultFlow = MutableSharedFlow<GuidanceResult>(extraBufferCapacity = 256)
    private val metronomeFlow = MutableStateFlow(MetronomeState(false, DEFAULT_SPM, MetronomeTargetSource.DEFAULT, false))

    override val snapshot: StateFlow<RunSessionSnapshot?> = snapshotFlow.asStateFlow()
    override val events: SharedFlow<RunEvent> = eventFlow.asSharedFlow()
    override val samples: SharedFlow<RunSample> = sampleFlow.asSharedFlow()
    override val results: SharedFlow<GuidanceResult> = resultFlow.asSharedFlow()
    override val state: StateFlow<MetronomeState> = metronomeFlow.asStateFlow()

    // 구독 없이 확인할 수 있게 낸 값을 모두 남긴다.
    val voiceRequests = mutableListOf<GuidanceRequest>()
    val emittedEvents = mutableListOf<RunEvent>()
    val emittedSamples = mutableListOf<RunSample>()
    val decisions = mutableListOf<PolicyDecision>()
    var finished: PolicyResult? = null
        private set

    private var policyState: PolicyState = policy.initialState(policyInput, start)
    private var lastDecision: PolicyDecision? = null
    private var elapsedMs = 0L
    private var movingMs = 0L
    private var distanceMeters = 0.0
    private var pauseKind: PauseKind? = null
    private var stoppedSinceMs: Long? = null
    private var continuousMs = 0L
    private var nextTicket = 1L

    /** 시작. Started 이벤트를 내고 RUNNING이 된다. */
    fun begin() {
        emit(RunEvent.Started(runId))
        publishSnapshot()
    }

    /** [seconds]초를 1초 단위로 진행한다. 정책이 예약한 이동 시간이 그 사이에 있으면 그 시점에 한 번 더 부른다. */
    fun advanceSeconds(seconds: Int) {
        repeat(seconds) { advanceOneSecond() }
    }

    fun pause(kind: PauseKind = PauseKind.MANUAL) {
        if (pauseKind != null) return
        pauseKind = kind
        continuousMs = 0
        emitAndDecide(RunEvent.Paused(kind))
    }

    fun resume() {
        if (pauseKind == null) return
        pauseKind = null
        emitAndDecide(RunEvent.Resumed)
    }

    /** 008 신호를 정책에 넘긴다. */
    fun signal(signal: FatigueSignal) {
        apply(policy.onExternalSignal(policyState, signal))
    }

    /** 종료. 정책이 tracking을 마무리한 결과를 돌려준다. */
    fun finish(reason: FinishReason = FinishReason.USER): PolicyResult {
        emit(RunEvent.Finishing(reason))
        val draft =
            Tracking.empty().copy(
                endedAt = clock.now(),
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                distanceMeters = distanceMeters,
                trackingEndReason = reason.toEndReason(),
            )
        val result = policy.finalize(policyState, draft, reason)
        finished = result
        emit(RunEvent.Finished(runId))
        snapshotFlow.value = null
        return result
    }

    /** 사용자가 메트로놈을 켜고 끈다. 끄면 이번 달리기에서 직접 끈 것으로 남는다. */
    fun setMetronome(enabled: Boolean) {
        metronomeFlow.value = metronomeFlow.value.copy(enabled = enabled, userTurnedOff = metronomeFlow.value.userTurnedOff || !enabled)
    }

    override fun request(req: GuidanceRequest): GuidanceTicket {
        val ticket = GuidanceTicket(nextTicket++)
        voiceRequests += req
        val text = if (phrases == null) req.phraseKey else phrases.find(req.phraseKey)?.text
        val result =
            when {
                snapshotFlow.value == null -> GuidanceResult.Skipped(ticket, SkipReason.NO_SESSION)
                text == null -> GuidanceResult.Skipped(ticket, SkipReason.UNKNOWN_PHRASE)
                else -> GuidanceResult.Spoken(ticket, clock.now(), fill(text, req.refreshArgs?.invoke() ?: req.args))
            }
        resultFlow.tryEmit(result)
        return ticket
    }

    override fun requestOn(
        source: MetronomeSource,
        signalId: Id?,
    ): MetronomeOutcome {
        val current = metronomeFlow.value
        return when {
            current.enabled -> {
                MetronomeOutcome.AlreadyOn
            }

            current.userTurnedOff -> {
                MetronomeOutcome.SuggestedOnly
            }

            else -> {
                metronomeFlow.value = current.copy(enabled = true)
                MetronomeOutcome.TurnedOn(current.targetSpm)
            }
        }
    }

    private fun advanceOneSecond() {
        val wakeAt = lastDecision?.wakeAtMovingMs
        val moving = pauseKind == null
        if (moving && wakeAt != null && wakeAt > movingMs && wakeAt < movingMs + 1_000) {
            val first = wakeAt - movingMs
            step(first)
            // 예약 tick은 실제 엔진처럼 샘플 없이 부른다.
            tick(sample = null)
            step(1_000 - first)
        } else {
            step(1_000)
        }
        // 1초 tick에는 이번 초 샘플을 넘긴다(실제 엔진과 같다). policyTag는 직전 결정 값이다.
        tick(sample = buildSample())
        emitSample()
        publishSnapshot()
    }

    private fun step(ms: Long) {
        if (ms <= 0) return
        clock.advanceMs(ms)
        elapsedMs += ms
        if (pauseKind != null) return
        movingMs += ms
        distanceMeters += speedMps * ms / 1_000
        if (speedMps <= STOP_SPEED_MPS) {
            stoppedSinceMs = stoppedSinceMs ?: (elapsedMs - ms)
            continuousMs = 0
        } else {
            stoppedSinceMs = null
            continuousMs += ms
        }
    }

    private fun tick(sample: RunSample?) {
        val stoppedFor = stoppedSinceMs?.let { elapsedMs - it } ?: 0L
        apply(
            policy.onTick(
                policyState,
                EngineTick(
                    at = clock.now(),
                    elapsedMs = elapsedMs,
                    movingMs = movingMs,
                    distanceMeters = distanceMeters,
                    paused = pauseKind != null,
                    stoppedForMs = stoppedFor,
                    stoppedSince = stoppedSinceMs?.let { clock.now().minusMillis(elapsedMs - it) },
                    currentContinuousMs = continuousMs,
                    signalLost = signalLost,
                    appGapMs = 0,
                    sample = sample,
                ),
            ),
        )
    }

    private fun emitAndDecide(event: RunEvent) {
        emit(event)
        apply(policy.onEvent(policyState, event))
        publishSnapshot()
    }

    private fun apply(decision: PolicyDecision) {
        decisions += decision
        lastDecision = decision
        policyState = decision.state
        decision.voice.forEach { request(it) }
    }

    private fun emit(event: RunEvent) {
        emittedEvents += event
        eventFlow.tryEmit(event)
    }

    private fun emitSample() {
        val sample = buildSample()
        emittedSamples += sample
        sampleFlow.tryEmit(sample)
    }

    private fun buildSample(): RunSample {
        val paused = pauseKind
        val reason =
            when {
                paused == PauseKind.MANUAL -> ExcludedReason.PAUSED_MANUAL
                paused == PauseKind.AUTO -> ExcludedReason.PAUSED_AUTO
                stoppedSinceMs != null -> ExcludedReason.STOPPED_EXCLUDED
                signalLost -> ExcludedReason.SIGNAL_LOST
                else -> null
            }
        val moving = reason == null
        return RunSample(
            at = clock.now(),
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            speedMps = speedMps.takeIf { moving },
            paceSecPerKm = speedMps.takeIf { moving && it > 0 }?.let { 1_000 / it },
            liveGap = liveGap.takeIf { moving },
            cadenceSpm = cadenceSpm,
            cadenceSource = cadenceSpm?.let { if (mode == RunMode.PHONE_WATCH) CadenceSource.WATCH else CadenceSource.PHONE },
            heartRateBpm = heartRateBpm,
            altitudeMeters = null,
            excluded = !moving,
            excludedReason = reason,
            policyTag = lastDecision?.policyTag,
            paceState = null,
        )
    }

    private fun publishSnapshot() {
        val decision = lastDecision
        val moving = pauseKind == null && stoppedSinceMs == null && !signalLost && speedMps > 0
        snapshotFlow.value =
            RunSessionSnapshot(
                runId = runId,
                kind = kind,
                mode = mode,
                state = if (pauseKind != null) RunSessionState.PAUSED else RunSessionState.RUNNING,
                pauseKind = pauseKind,
                stopped = stoppedSinceMs != null,
                signalLost = signalLost,
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                distanceMeters = distanceMeters,
                currentPaceSecPerKm = if (moving) 1_000 / speedMps else null,
                averagePaceSecPerKm = if (distanceMeters > 0) movingMs / distanceMeters else null,
                paceState = null,
                targetPace = decision?.targetPace,
                cadenceSpm = cadenceSpm,
                cadenceSource = cadenceSpm?.let { if (mode == RunMode.PHONE_WATCH) CadenceSource.WATCH else CadenceSource.PHONE },
                heartRateBpm = heartRateBpm,
                remaining = null,
                goalCompleted = false,
                currentSplitIndex = (distanceMeters / 1_000).toInt(),
                firstKilometer = distanceMeters < 1_000,
                metronome = MetronomeView(metronomeFlow.value.enabled, metronomeFlow.value.targetSpm),
                policyView = decision?.view,
                suggestFinish = decision?.suggestFinish == true,
            )
    }

    private fun fill(
        text: String,
        args: Map<String, String>,
    ): String = args.entries.fold(text) { acc, (key, value) -> acc.replace("{$key}", value) }

    /** 테스트에서 지금 시각을 읽는다. */
    fun now(): Instant = clock.now()

    private companion object {
        const val DEFAULT_SPM = 170
        const val STOP_SPEED_MPS = 1.5 / 3.6
    }
}
