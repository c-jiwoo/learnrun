package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.jupiter.api.Assertions.assertEquals

/**
 * 세션 행과 중간 저장·종료 확정을 메모리에 남기는 저장소. 종료 tracking은 001 규칙(Tracking.validate)으로 검사한다.
 * [runs]를 주면 RunCheckpointWriter처럼 001 저장소에 중간 저장·종료 확정을 같이 쓴다.
 */
class FakeRunSessionStore(
    private val runs: RunRepository? = null,
) : RunSessionStore {
    val checkpoints = mutableListOf<Pair<RunSessionRecord, TrackingPatch?>>()
    val finished = mutableListOf<Tracking>()

    // finish 호출마다 넘어온 009 짧은 기록 전송 보류 여부.
    val holdUploads = mutableListOf<Boolean>()
    var row: RunSessionRecord? = null
    var failFinish = 0

    // 지정하면 Room 오류처럼 예외를 던진다.
    var checkpointError: Throwable? = null
    var finishError: Throwable? = null

    // 저장(Room 쓰기)이 suspend한 사이 같은 엔진 스레드에서 끼어드는 입력을 흉내 낸다. 저장 기록을 남기기 전에 부른다.
    var duringCheckpoint: (suspend () -> Unit)? = null
    private val flow = MutableStateFlow<RunSessionRecord?>(null)

    override suspend fun active(): RunSessionRecord? = row

    override fun observeActive() = flow

    override suspend fun checkpoint(
        session: RunSessionRecord,
        patch: TrackingPatch?,
    ): DomainResult<Unit> {
        checkpointError?.let { throw it }
        duringCheckpoint?.invoke()
        checkpoints += session to patch
        patch?.let { runs?.appendTracking(session.runId, it) }
        row = session
        flow.value = session
        return DomainResult.Success(Unit)
    }

    override suspend fun finish(
        session: RunSessionRecord,
        result: TrackingResult,
        holdUpload: Boolean,
    ): DomainResult<Unit> {
        holdUploads += holdUpload
        finishError?.let { throw it }
        assertEquals(DomainResult.Success(result.tracking), result.tracking.validate(), "종료 tracking이 001 규칙을 어긴다")
        if (failFinish > 0) {
            failFinish -= 1
            row = session
            return DomainResult.Failure(DomainError.Unavailable())
        }
        val saved = runs?.finish(session.runId, result, holdUpload = holdUpload)
        val alreadyFinished = (saved as? DomainResult.Failure)?.error.let { it is DomainError.Validation && it.field == "tracking.endedAt" }
        if (saved is DomainResult.Failure && !alreadyFinished) return saved
        finished += result.tracking
        row = null
        flow.value = null
        return DomainResult.Success(Unit)
    }
}

/** 음성 요청을 남기기만 한다. 재생 로그는 [spokenLogs]에 직접 넣는다. */
class RecordingVoice : VoiceGuidance {
    val requests = mutableListOf<GuidanceRequest>()
    val spokenLogs = mutableListOf<VoiceLog>()

    // 실제 큐는 진행 중 snapshot이 없을 때 온 요청을 NO_SESSION으로 버린다. 그런 요청을 따로 남긴다.
    var sessionActive: () -> Boolean = { true }
    val withoutSession = mutableListOf<GuidanceRequest>()
    private var ticket = 0L

    override fun request(req: GuidanceRequest): GuidanceTicket {
        requests += req
        if (!sessionActive()) withoutSession += req
        return GuidanceTicket(++ticket)
    }

    override val results: SharedFlow<GuidanceResult> = MutableSharedFlow()

    fun drain(): List<VoiceLog> = spokenLogs.toList().also { spokenLogs.clear() }
}

/** 정책 호출을 남기고, 정해 둔 tick에 종료를 요청하는 정책. */
class RecordingPolicy(
    private val finishAtMovingMs: Long? = null,
    private val finishReason: FinishReason = FinishReason.GOAL,
    private val tag: String? = null,
) : RunPolicy {
    val ticks = mutableListOf<EngineTick>()
    val events = mutableListOf<RunEvent>()
    val signals = mutableListOf<FatigueSignal>()

    override fun initialState(
        input: PolicyInput,
        start: com.learnrun.core.domain.model.run.RunStartSnapshot,
    ): PolicyState = com.learnrun.core.domain.tracking.EmptyPolicyState

    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision {
        ticks += tick
        val finish = finishAtMovingMs?.takeIf { tick.movingMs >= it }?.let { finishReason }
        return PolicyDecision(null, emptySet(), finish = finish, state = state, policyTag = tag)
    }

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision {
        events += event
        return PolicyDecision(null, emptySet(), state = state, policyTag = tag)
    }

    override fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ): PolicyDecision {
        signals += signal
        return PolicyDecision(null, emptySet(), state = state, policyTag = tag)
    }

    override fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ) = PolicyResult(tracking.copy(completed = null))
}

/**
 * 목표를 채워도 자동 종료(006 FR-025)하지 않는 스테이지 정책. 목표를 채운 뒤의 완료·연속 계산이나 긴 기록만 보는 테스트가 쓴다.
 * 자동 종료는 [StageRunPolicy]를 그대로 쓰는 테스트에서 따로 검증한다.
 */
object KeepRecordingStagePolicy : RunPolicy by StageRunPolicy {
    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision = StageRunPolicy.onTick(state, tick).copy(finish = null)

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision = StageRunPolicy.onEvent(state, event).copy(finish = null)
}

/** 시작 요청 하나로 엔진을 만들고 재생 스트림을 1초씩 넣는다. */
class EngineHarness(
    request: StartRequest,
    scope: CoroutineScope,
    val policy: RunPolicy = StageRunPolicy,
    val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    session: RunSessionRecord? = null,
    restored: Tracking? = null,
    val clock: ReplayClock = ReplayClock(),
    val store: FakeRunSessionStore = FakeRunSessionStore(),
    phoneCadenceAvailable: Boolean = true,
    // 실제 음성 큐를 붙일 때 쓴다. 없으면 요청만 남기는 RecordingVoice다.
    guidance: VoiceGuidance? = null,
    drainLogs: (() -> List<VoiceLog>)? = null,
    awaitVoiceStarted: suspend () -> Unit = {},
    discardShortRun: (suspend (RunId) -> DomainResult<DiscardOutcome>)? = null,
    // 스테이지 러닝 시작 입력. 자동 종료를 끈 러닝은 StagePolicyInput(false)를 넘긴다(006 FR-025, 2026-11-17).
    policyInput: PolicyInput = NoPolicyInput,
) {
    var pauseLongNotices = 0
    var pauseLongDismissals = 0

    // 버티기 쉬는 시간 제한 알림(FR-044). 운영에서는 진동으로 나간다.
    val restAlerts = mutableListOf<com.learnrun.core.domain.tracking.HoldRestLimit.Alert>()

    val context =
        RunContext(
            runId = request.runId!!,
            kind = request.kind,
            mode = request.mode,
            goalSnapshot = request.goalSnapshot!!,
            start = request.startSnapshot!!,
            startedAt = TrackReplaySource.DEFAULT_START,
            weather = request.weather,
        )
    val voice = RecordingVoice()
    val holder = ActiveRunSessionHolder()
    val events = mutableListOf<RunEvent>()
    val samples = mutableListOf<com.learnrun.core.domain.tracking.RunSample>()
    val engine: RunEngine

    init {
        voice.sessionActive = { holder.snapshot.value != null }
        holder.events.onEach { events += it }.launchIn(scope)
        holder.samples.onEach { samples += it }.launchIn(scope)
        engine =
            RunEngine(
                context = context,
                session = session ?: RunSessions.fresh(context, clock, clock, config),
                restored = restored,
                policy = policy,
                policyInput = context.policyInput(policyInput),
                config = config,
                clock = clock,
                monotonic = clock,
                store = store,
                voice = guidance ?: voice,
                drainVoiceLogs = drainLogs ?: voice::drain,
                holder = holder,
                phoneCadenceAvailable = phoneCadenceAvailable,
                onPauseLong = { pauseLongNotices += 1 },
                onPauseLongDismiss = { pauseLongDismissals += 1 },
                awaitVoiceStarted = awaitVoiceStarted,
                discardShortRun = discardShortRun,
                onRestAlert = { restAlerts += it },
            )
    }

    /** 재생 스트림을 초마다 넣고 tick한다. [beforeTick]으로 그 초에 할 일을 끼운다. */
    suspend fun replay(
        track: ReplayTrack,
        fromSecond: Long = 1,
        toSecond: Long = track.durationMs / 1_000,
        beforeTick: suspend (Long) -> Unit = {},
    ) {
        val fixes = track.fixes.groupBy { it.elapsedRealtimeNanos / SECOND }
        val steps = track.steps.associateBy { it.elapsedRealtimeNanos / SECOND }
        val pressure = track.pressure.associateBy { it.elapsedRealtimeNanos / SECOND }
        for (second in fromSecond..toSecond) {
            clock.advanceTo(second * SECOND)
            pressure[second]?.let { engine.onPressure(it) }
            steps[second]?.let { engine.onSteps(it) }
            fixes[second].orEmpty().forEach { engine.onLocation(it) }
            beforeTick(second)
            if (engine.finished) return
            engine.tick()
        }
    }

    /** 위치 없이 시간만 보낸다. */
    suspend fun idle(seconds: Int) {
        repeat(seconds) {
            clock.advanceMs(1_000)
            engine.tick()
        }
    }

    companion object {
        const val SECOND = 1_000_000_000L
    }
}
