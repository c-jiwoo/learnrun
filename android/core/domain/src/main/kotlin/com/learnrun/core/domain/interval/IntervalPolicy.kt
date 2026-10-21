package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RecordSupplement
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.TrackingCue

/**
 * 엔진이 들고 다니는 인터벌 정책 상태. [RunPolicy.onTick]은 상태만 받으므로 구성([plan])을 같이 둔다.
 * 구성은 복구 때 `policyInput`으로 다시 받으니 `run_sessions.policyState`에는 [progress]만 저장하면 된다.
 */
data class IntervalRunState(
    val plan: IntervalPlan,
    val progress: IntervalPolicyState,
) : PolicyState

/**
 * 007 인터벌 정책(006 contracts/run-session.md `RunPolicy`). Hilt에서 `INTERVAL` key로 등록한다.
 * 시작 입력은 [IntervalPlan]이다. 순수 함수이고 시간은 엔진이 넘긴 값만 쓴다.
 */
object IntervalPolicy : RunPolicy {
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

    // 구간 타이머·안내(T020), 종료 판정(T024), 피로 조정(T032)은 다음 task에서 채운다. 지금은 상태를 그대로 둔다.
    override fun onTick(
        state: PolicyState,
        tick: EngineTick,
    ): PolicyDecision = hold(state)

    override fun onEvent(
        state: PolicyState,
        event: RunEvent,
    ): PolicyDecision = hold(state)

    override fun onExternalSignal(
        state: PolicyState,
        signal: FatigueSignal,
    ): PolicyDecision = hold(state)

    override fun finalize(
        state: PolicyState,
        tracking: Tracking,
        reason: FinishReason,
    ): PolicyResult = PolicyResult(tracking)

    private fun hold(state: PolicyState): PolicyDecision =
        PolicyDecision(
            targetPace = null,
            paceCues = emptySet(),
            disableCues = setOf(TrackingCue.GOAL_COMPLETED),
            state = state,
        )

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
