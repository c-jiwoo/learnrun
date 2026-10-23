package com.learnrun.core.fixtures.fatigue

import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.interval.ActiveSegment
import com.learnrun.core.domain.interval.IntervalSegmentsReader
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeState
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.VoiceGuidance
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

// 008이 006·007 없이 실시간 세션을 확인하는 fake(T037). 값은 테스트가 직접 넣는다.

/** 006 [RunSessionReader] 대신. [start]·[emit]·[finish]로 이벤트와 1Hz 샘플을 흘린다. */
class FakeRunSessionReader : RunSessionReader {
    private val snapshotFlow = MutableStateFlow<RunSessionSnapshot?>(null)
    private val eventFlow = MutableSharedFlow<RunEvent>(extraBufferCapacity = 64)
    private val sampleFlow = MutableSharedFlow<RunSample>(extraBufferCapacity = 256)

    override val snapshot: StateFlow<RunSessionSnapshot?> = snapshotFlow.asStateFlow()
    override val events: SharedFlow<RunEvent> = eventFlow.asSharedFlow()
    override val samples: SharedFlow<RunSample> = sampleFlow.asSharedFlow()

    suspend fun start(
        runId: RunId,
        kind: RunKind = RunKind.MAINTENANCE,
        mode: RunMode = RunMode.PHONE,
        cadenceSource: CadenceSource? = CadenceSource.PHONE,
    ) {
        snapshotFlow.value = snapshotOf(runId, kind, mode, cadenceSource)
        eventFlow.emit(RunEvent.Started(runId))
    }

    suspend fun emit(sample: RunSample) = sampleFlow.emit(sample)

    suspend fun emit(event: RunEvent) = eventFlow.emit(event)

    suspend fun finish(runId: RunId) {
        eventFlow.emit(RunEvent.Finished(runId))
        snapshotFlow.value = null
    }

    private fun snapshotOf(
        runId: RunId,
        kind: RunKind,
        mode: RunMode,
        cadenceSource: CadenceSource?,
    ) = RunSessionSnapshot(
        runId = runId,
        kind = kind,
        mode = mode,
        state = RunSessionState.RUNNING,
        pauseKind = null,
        stopped = false,
        signalLost = false,
        elapsedMs = 0,
        movingMs = 0,
        distanceMeters = 0.0,
        currentPaceSecPerKm = null,
        averagePaceSecPerKm = null,
        paceState = null,
        targetPace = null,
        cadenceSpm = null,
        cadenceSource = cadenceSource,
        heartRateBpm = null,
        remaining = null,
        goalCompleted = false,
        currentSplitIndex = 0,
        firstKilometer = false,
        metronome = MetronomeView(false, 170),
        policyView = null,
    )
}

/**
 * 006 [VoiceGuidance] 대신. 요청마다 [delayMs]만큼 뒤에 재생한 것으로 보고 결과를 바로 낸다.
 * 지연이 `expiresAfterMs`를 넘으면 `Skipped(EXPIRED)`, [voiceDisabled]면 `Skipped(VOICE_DISABLED)`다.
 * [firstKilometer]가 true일 때 `fatigue.overload`는 006처럼 "처음부터 너무 빨라요, 늦춰요"로 바꿔 `Spoken`을 낸다.
 * 재생 시각은 [now]에 지연을 더한 값이다. 테스트가 지금 샘플 시각을 [now]에 넣는다.
 */
class FakeVoiceGuidance(
    var now: () -> Instant,
    var delayMs: (GuidanceRequest) -> Long = { 0L },
) : VoiceGuidance {
    var voiceDisabled = false
    var firstKilometer = false

    val requests = mutableListOf<Pair<GuidanceTicket, GuidanceRequest>>()
    val outcomes = mutableListOf<GuidanceResult>()
    private val resultFlow = MutableSharedFlow<GuidanceResult>(extraBufferCapacity = 64)
    private var nextTicket = 1L

    override val results: SharedFlow<GuidanceResult> = resultFlow.asSharedFlow()

    override fun request(req: GuidanceRequest): GuidanceTicket {
        val ticket = GuidanceTicket(nextTicket++)
        requests += ticket to req
        val delay = delayMs(req)
        val result =
            when {
                voiceDisabled -> {
                    GuidanceResult.Skipped(ticket, SkipReason.VOICE_DISABLED)
                }

                req.expiresAfterMs != null && delay > req.expiresAfterMs!! -> {
                    GuidanceResult.Skipped(ticket, SkipReason.EXPIRED)
                }

                firstKilometer && req.phraseKey == FatiguePhrases.OVERLOAD -> {
                    GuidanceResult.Spoken(
                        ticket,
                        now().plusMillis(delay),
                        FIRST_KM_OVERLOAD,
                    )
                }

                else -> {
                    GuidanceResult.Spoken(ticket, now().plusMillis(delay), FatiguePhrases.VOICE[req.phraseKey] ?: req.phraseKey)
                }
            }
        outcomes += result
        resultFlow.tryEmit(result)
        return ticket
    }

    companion object {
        // 006 pace.first_km_overload 문구.
        const val FIRST_KM_OVERLOAD = "처음부터 너무 빨라요, 늦춰요"
    }
}

/** 006 [MetronomeRequests] 대신. [userTurnedOff]면 켜지 않고 `SuggestedOnly`다. */
class FakeMetronomeRequests(
    var userTurnedOff: Boolean = false,
) : MetronomeRequests {
    val calls = mutableListOf<Pair<MetronomeSource, Id?>>()
    private val stateFlow = MutableStateFlow(MetronomeState(false, 170, MetronomeTargetSource.DEFAULT, false))

    override val state: StateFlow<MetronomeState> = stateFlow.asStateFlow()

    override fun requestOn(
        source: MetronomeSource,
        signalId: Id?,
    ): MetronomeOutcome {
        calls += source to signalId
        if (userTurnedOff) return MetronomeOutcome.SuggestedOnly
        if (stateFlow.value.enabled) return MetronomeOutcome.AlreadyOn
        stateFlow.value = stateFlow.value.copy(enabled = true)
        return MetronomeOutcome.TurnedOn(stateFlow.value.targetSpm)
    }
}

/** 007 [IntervalSegmentsReader] 대신. */
class FakeIntervalSegmentsReader : IntervalSegmentsReader {
    override val current = MutableStateFlow<ActiveSegment?>(null)
}
