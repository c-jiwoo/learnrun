package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.EmptyPolicyState
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.PaceCue
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RecordSupplement
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.TrackingCue
import java.time.Instant

/**
 * 시작한 구간의 실제 경계. 종료 때 001 [Interval]의 시각·이동 시간·평균 페이스가 된다.
 * 끝 값은 구간이 끝나야 채워지고, 진행 중에 달리기가 끝나면 종료 시점 값을 쓴다.
 */
data class IntervalSegmentRecord(
    val startedAt: Instant,
    val startMovingMs: Long,
    val startDistanceMeters: Double,
    // 이 구간에 실제로 쓴 목표. 피로 조정(U4)이 바꾸면 계획과 달라진다.
    val targetPace: PaceRange?,
    val endedAt: Instant? = null,
    val endMovingMs: Long? = null,
    val endDistanceMeters: Double? = null,
)

/**
 * 엔진이 들고 다니는 인터벌 정책 상태. [RunPolicy.onTick]은 상태만 받으므로 구성([plan])을 같이 둔다.
 * 006 복구는 policyInput 없이 [IntervalPolicy.decodeState]를 부르므로 `run_sessions.policyState`에 구성까지 함께 저장한다.
 */
data class IntervalRunState(
    val plan: IntervalPlan,
    val progress: IntervalPolicyState,
    // plan.segments와 같은 순서. 아직 시작하지 않은 구간은 null.
    val records: List<IntervalSegmentRecord?> = plan.segments.map { null },
    // 빠른·회복 구간 안 초별 페이스(SegmentJudge 입력). 페이스가 없는 초는 남기지 않는다.
    val paceSeconds: List<PaceSecond> = emptyList(),
    val warmupAnnounced: Boolean = false,
    // 마지막 tick의 이동 시간·시각. 이벤트 때 화면 값과 종료 시각 대체값으로 쓴다.
    val lastMovingMs: Long = 0,
    val lastTickAt: Instant? = null,
) : PolicyState

/**
 * 007 인터벌 정책(006 contracts/run-session.md `RunPolicy`). Hilt에서 `INTERVAL` key로 등록한다.
 * 시작 입력은 [IntervalPlan]이다. 순수 함수이고 시간은 엔진이 넘긴 값만 쓴다.
 *
 * - 구간 타이머는 엔진 이동 시간 기준이다. 일시정지 동안 이동 시간이 멈추므로 남은 시간도 멈춘다(FR-011).
 * - 전환 [IntervalRuleConfig.preAnnounceMs] 전에 예고하고 전환 시각에 안내한다. 두 시점은 `wakeAtMovingMs`로 엔진에 예약한다(research 2절).
 * - 쿨다운이 끝나면 "인터벌을 마쳤어요"를 한 번 말하고, 그 뒤로는 구간 없이 `AFTER`로 기록만 이어진다(FR-029).
 */
object IntervalPolicy : RunPolicy {
    private val config = IntervalRuleConfig.DEFAULT

    /**
     * 인터벌 중에는 006 기본 "목표를 채웠어요"를 끈다. run 목표(시간·거리)와 인터벌 구간이 따로 놀아서
     * 구간 중간에 목표 달성 안내가 끼어들면 전환 안내와 헷갈린다. 끝은 [IntervalPhrases.DONE]으로 알린다.
     */
    private val DISABLED_CUES = setOf(TrackingCue.GOAL_COMPLETED)

    // 빠른 구간만 빠름·범위 안 안내를 켠다. 느림 안내는 006이 원래 하지 않고, 흔들림·첫 1km 안내는 1분 구간에 맞지 않는다.
    private val FAST_CUES = setOf(PaceCue.FAST, PaceCue.IN_RANGE)

    private const val AFTER_TAG = "AFTER"
    private const val SECOND_MS = 1_000L

    /** 시작 보충값: 계획 `intervals`(실제 값 null)와 `intervalSummary` 구성 정보(결과 값 null). plan이 아니면 null. */
    override fun initialRecord(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): RecordSupplement? {
        val plan = input as? IntervalPlan ?: return null
        return RecordSupplement(
            intervals = plan.segments.map { it.toPlannedInterval() },
            intervalSummary = plan.initialSummary(),
        )
    }

    /** 첫 구간(워밍업)을 ACTIVE로 두고 이동 시간 0에서 시작한다. 005가 plan을 넘기지 않았으면 호출부 오류다. */
    override fun initialState(
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState {
        val plan = requireNotNull(input as? IntervalPlan) { "INTERVAL 정책 입력은 IntervalPlan이어야 한다" }
        return IntervalRunState(
            plan = plan,
            progress =
                IntervalPolicyState(
                    currentIndex = 0,
                    segmentStartMovingMs = 0,
                    plannedMsOverride = null,
                    preAnnounced = false,
                    paceOffsetSecPerKm = 0,
                    adjustmentCount = 0,
                    handledSignalIds = emptySet(),
                    finishSuggested = false,
                    segmentStatus = plan.segments.mapIndexed { i, _ -> if (i == 0) SegmentStatus.ACTIVE else SegmentStatus.PLANNED },
                ),
        )
    }

    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision {
        var run = state as? IntervalRunState ?: return inactive(state)
        val voice = mutableListOf<GuidanceRequest>()
        if (run.records[0] == null) {
            // 워밍업은 run 시작과 함께 시작한다. 첫 tick의 경과 시간만큼 거슬러 올라간 시각이다.
            run = run.startSegment(0, tick.at.minusMillis(tick.elapsedMs), movingMs = 0, distanceMeters = 0.0)
        }
        if (!run.warmupAnnounced) {
            voice += transitionRequest(IntervalPhrases.WARMUP)
            run = run.copy(warmupAnnounced = true)
        }
        run = run.collectPace(tick)
        run = run.advance(tick, voice)
        run = run.copy(lastMovingMs = tick.movingMs, lastTickAt = tick.at)
        return decide(run, voice)
    }

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision {
        var run = state as? IntervalRunState ?: return inactive(state)
        val voice = mutableListOf<GuidanceRequest>()
        // 006 엔진은 시작(과 복구) 때 Started로 먼저 부른다. 복구한 상태는 이미 안내했으니 다시 말하지 않는다.
        if (event is RunEvent.Started && !run.warmupAnnounced) {
            voice += transitionRequest(IntervalPhrases.WARMUP)
            run = run.copy(warmupAnnounced = true)
        }
        return decide(run, voice)
    }

    // 피로 조정(T032)은 U4에서 채운다. 지금은 상태를 그대로 둔다.
    override fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ): PolicyDecision {
        val run = state as? IntervalRunState ?: return inactive(state)
        return decide(run, emptyList())
    }

    /**
     * 진행 중 구간을 UNFINISHED로 닫고 구간마다 실제 값과 [SegmentJudge] 판정을 채운 뒤 [IntervalSummaryCalculator]로 요약한다.
     * `tracking.completed`에는 요약의 완료 값을 그대로 넣는다(006이 저장, 004·012가 읽는다).
     */
    override fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ): PolicyResult {
        val run = state as? IntervalRunState ?: return PolicyResult(tracking)
        val endedAt = tracking.endedAt ?: run.lastTickAt
        val endMovingMs = maxOf(tracking.movingMs, run.lastMovingMs)
        val statuses = run.progress.segmentStatus.map { if (it == SegmentStatus.ACTIVE) SegmentStatus.UNFINISHED else it }
        val intervals =
            run.plan.segments.mapIndexed { i, segment ->
                val planned = segment.toPlannedInterval()
                val record = run.records[i]
                if (record == null || statuses[i] == SegmentStatus.PLANNED) return@mapIndexed planned
                val end = record.endedAt ?: endedAt ?: record.startedAt
                val moving = ((record.endMovingMs ?: endMovingMs) - record.startMovingMs).coerceAtLeast(0)
                val distance = ((record.endDistanceMeters ?: tracking.distanceMeters) - record.startDistanceMeters).coerceAtLeast(0.0)
                val actual =
                    planned.copy(
                        targetPace = record.targetPace,
                        startedAt = record.startedAt,
                        endedAt = maxOf(end, record.startedAt),
                        movingMs = moving,
                        averagePaceSecPerKm = if (distance > 0 && moving > 0) moving / distance else null,
                    )
                SegmentJudge.judge(actual, statuses[i], run.plan.stageTargetPace, run.paceSeconds, tracking, config).applyTo(actual)
            }
        // 조정 내역·종료 제안 시각은 U4(T033)에서 넣는다.
        val summary = IntervalSummaryCalculator.summarize(run.plan, intervals, statuses, config = config)
        return PolicyResult(tracking.copy(intervals = intervals, intervalSummary = summary, completed = summary.completed))
    }

    override fun encodeState(state: PolicyState): String? = (state as? IntervalRunState)?.let { IntervalStateCodec.encode(it) }

    /** 저장 값을 못 읽으면 구성 입력으로 처음부터 시작하고, 구성도 없으면 안내 없는 빈 상태로 둔다. */
    override fun decodeState(
        text: String?,
        input: PolicyInput,
        start: RunStartSnapshot,
    ): PolicyState =
        text?.let { IntervalStateCodec.decode(it) }
            ?: (input as? IntervalPlan)?.let { initialState(it, start) }
            ?: EmptyPolicyState

    // ---------- 구간 진행 ----------

    /** 지금 구간이 빠른·회복이면 이번 초 페이스를 모은다. 샘플 시각은 그 초가 끝난 때라 1초 앞으로 당겨 남긴다. */
    private fun IntervalRunState.collectPace(tick: EngineTick): IntervalRunState {
        val sample = tick.sample ?: return this
        val pace = sample.paceSecPerKm ?: return this
        if (tick.paused || progress.finished) return this
        val kind = plan.segments[progress.currentIndex].kind
        if (kind != SegmentKind.FAST && kind != SegmentKind.RECOVERY) return this
        return copy(paceSeconds = paceSeconds + PaceSecond(sample.at.minusMillis(SECOND_MS), pace))
    }

    /** 이동 시간이 구간 길이에 닿으면 다음 구간으로 넘기고, 예고 시점이면 예고한다. 한 tick에 여러 구간을 넘으면 마지막 전환만 말한다. */
    private fun IntervalRunState.advance(
        tick: EngineTick,
        voice: MutableList<GuidanceRequest>,
    ): IntervalRunState {
        var run = this
        var switched: GuidanceRequest? = null
        while (!run.progress.finished) {
            val boundary = run.boundaryMs()
            if (tick.movingMs < boundary) break
            // 예약 tick이 늦었으면 넘은 만큼 거슬러 올라간 시각이 경계다.
            val at = tick.at.minusMillis(tick.movingMs - boundary)
            run = run.finishSegment(at, boundary, tick.distanceMeters)
            switched =
                if (run.progress.finished) {
                    GuidanceRequest(IntervalPhrases.DONE, GuidanceSource.INTERVAL)
                } else {
                    transitionRequest(run.plan.transitionKey(run.progress.currentIndex))
                }
        }
        switched?.let { voice += it }
        val next = run.progress.currentIndex + 1
        if (switched == null && !run.progress.finished && !run.progress.preAnnounced && next < run.plan.segments.size) {
            if (tick.movingMs >= run.boundaryMs() - config.preAnnounceMs) {
                // 예고가 늦게 재생돼 전환 안내 뒤에 나오지 않게 예고 시간 안에 만료한다.
                voice += GuidanceRequest(run.plan.preAnnounceKey(next), GuidanceSource.INTERVAL, expiresAfterMs = config.preAnnounceMs)
                run = run.copy(progress = run.progress.copy(preAnnounced = true))
            }
        }
        return run
    }

    private fun IntervalRunState.finishSegment(
        at: Instant,
        boundaryMs: Long,
        distanceMeters: Double,
    ): IntervalRunState {
        val index = progress.currentIndex
        val closed = records[index]?.copy(endedAt = at, endMovingMs = boundaryMs, endDistanceMeters = distanceMeters)
        val statuses = progress.segmentStatus.toMutableList().also { it[index] = SegmentStatus.DONE }
        val next = index + 1
        if (next < statuses.size) statuses[next] = SegmentStatus.ACTIVE
        val moved =
            copy(
                records = records.toMutableList().also { it[index] = closed },
                progress =
                    progress.copy(
                        currentIndex = next,
                        segmentStartMovingMs = boundaryMs,
                        plannedMsOverride = null,
                        preAnnounced = false,
                        segmentStatus = statuses,
                    ),
            )
        return if (next < statuses.size) moved.startSegment(next, at, boundaryMs, distanceMeters) else moved
    }

    private fun IntervalRunState.startSegment(
        index: Int,
        at: Instant,
        movingMs: Long,
        distanceMeters: Double,
    ): IntervalRunState {
        val record = IntervalSegmentRecord(at, movingMs, distanceMeters, targetPaceOf(index))
        return copy(records = records.toMutableList().also { it[index] = record })
    }

    /**
     * 구간 [index]를 시작할 때 쓸 목표 페이스. 구간별 목표는 여기서만 정한다.
     * 피로 조정(U4)은 이 자리에서 다음 빠른 구간부터 [IntervalPolicyState.paceOffsetSecPerKm]를 더한다.
     */
    private fun IntervalRunState.targetPaceOf(index: Int): PaceRange? = plan.segments[index].targetPace

    private fun IntervalRunState.plannedMsNow(): Long = progress.plannedMsOverride ?: plan.segments[progress.currentIndex].plannedMs

    private fun IntervalRunState.boundaryMs(): Long = progress.segmentStartMovingMs + plannedMsNow()

    // ---------- 결정 ----------

    private fun decide(
        run: IntervalRunState,
        voice: List<GuidanceRequest>,
    ): PolicyDecision {
        if (run.progress.finished) {
            return PolicyDecision(
                targetPace = null,
                paceCues = emptySet(),
                voice = voice,
                disableCues = DISABLED_CUES,
                state = run,
                policyTag = AFTER_TAG,
            )
        }
        val index = run.progress.currentIndex
        val segment = run.plan.segments[index]
        val record = run.records[index]
        val target = if (segment.kind == SegmentKind.FAST) record?.targetPace ?: run.targetPaceOf(index) else null
        val remaining = (run.boundaryMs() - run.lastMovingMs).coerceAtLeast(0)
        val hasNext = index + 1 < run.plan.segments.size
        val wakeAt = if (hasNext && !run.progress.preAnnounced) run.boundaryMs() - config.preAnnounceMs else run.boundaryMs()
        val repetition =
            run.plan.segments
                .take(index + 1)
                .count { it.kind == SegmentKind.FAST }
        val view =
            record?.let {
                IntervalView(
                    kind = segment.kind,
                    label = run.plan.labelOf(segment.kind),
                    remainingMs = remaining,
                    index = repetition,
                    total = run.plan.repetitions,
                    targetPace = target,
                    targetHeartRate = heartRateOf(segment),
                    totalRemainingMs =
                        remaining +
                            run.plan.segments
                                .drop(index + 1)
                                .sumOf { it.plannedMs },
                    adjusted = false,
                    finishSuggested = run.progress.finishSuggested,
                    segmentIndex = index,
                    segmentStartedAt = it.startedAt,
                )
            }
        return PolicyDecision(
            targetPace = target,
            paceCues = if (segment.kind == SegmentKind.FAST) FAST_CUES else emptySet(),
            voice = voice,
            suggestFinish = run.progress.finishSuggested,
            view = view,
            wakeAtMovingMs = wakeAt,
            disableCues = DISABLED_CUES,
            state = run,
            policyTag = tagOf(segment.kind, repetition),
        )
    }

    // 구성을 못 읽은 상태. 엔진은 그대로 돌리고 인터벌 안내만 하지 않는다.
    private fun inactive(state: PolicyState): PolicyDecision =
        PolicyDecision(
            targetPace = null,
            paceCues = emptySet(),
            disableCues = DISABLED_CUES,
            state = state,
        )

    private fun transitionRequest(phraseKey: String): GuidanceRequest =
        GuidanceRequest(phraseKey, GuidanceSource.INTERVAL, interruptLower = true)

    private fun tagOf(
        kind: SegmentKind,
        repetition: Int,
    ): String =
        when (kind) {
            SegmentKind.WARMUP, SegmentKind.COOLDOWN -> "${kind.name}:0"
            SegmentKind.FAST, SegmentKind.RECOVERY -> "${kind.name}:$repetition"
        }

    private fun heartRateOf(segment: IntervalSegmentPlan): IntRange? {
        val min = segment.targetHeartRateMin ?: return null
        val max = segment.targetHeartRateMax ?: return null
        return min..max
    }

    private fun IntervalPlan.walkRun(): Boolean = variant == IntervalVariant.WALK_RUN

    private fun IntervalPlan.labelOf(kind: SegmentKind): String =
        when (kind) {
            SegmentKind.FAST -> fastLabel
            SegmentKind.RECOVERY -> recoveryLabel
            SegmentKind.WARMUP, SegmentKind.COOLDOWN -> EASY_LABEL
        }

    private fun IntervalPlan.transitionKey(index: Int): String =
        when (segments[index].kind) {
            SegmentKind.WARMUP -> IntervalPhrases.WARMUP
            SegmentKind.FAST -> if (walkRun()) IntervalPhrases.RUN else IntervalPhrases.FAST
            SegmentKind.RECOVERY -> if (walkRun()) IntervalPhrases.WALK else IntervalPhrases.RECOVERY
            SegmentKind.COOLDOWN -> IntervalPhrases.COOLDOWN
        }

    private fun IntervalPlan.preAnnounceKey(index: Int): String =
        when (segments[index].kind) {
            SegmentKind.FAST -> if (walkRun()) IntervalPhrases.PRE_RUN else IntervalPhrases.PRE_FAST

            SegmentKind.RECOVERY -> if (walkRun()) IntervalPhrases.PRE_WALK else IntervalPhrases.PRE_RECOVERY

            SegmentKind.COOLDOWN -> IntervalPhrases.PRE_COOLDOWN

            // 워밍업은 첫 구간이라 예고할 일이 없다.
            SegmentKind.WARMUP -> IntervalPhrases.WARMUP
        }

    private const val EASY_LABEL = "편하게"

    private fun IntervalPlan.initialSummary(): IntervalSummary =
        IntervalSummary(
            variant = variant,
            source = source,
            stageTargetPace = stageTargetPace,
            maxHeartRate = heartRateBasis?.maxHeartRate,
            maxHeartRateEstimated = heartRateBasis?.estimated,
            plannedWorkSegments = segments.count { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY },
            finishedWorkSegments = 0,
            completed = null,
            fastAverageRatio = null,
            recoveryAverageRatio = null,
            judgeable = null,
            passed = null,
            adjustmentCount = 0,
            adjustments = emptyList(),
            finishSuggestedAt = null,
            ruleVersion = ruleVersion,
        )
}
