package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.AssessmentLiveState
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndDecision
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.assessment.model.Remaining
import com.learnrun.core.domain.model.stage.MeasurementEndReason

/**
 * 측정 진행 중 종료 판정(FR-002·005·006·009, research R3~R5). 006 추적 루프가 위치 갱신·1초 tick마다 부른다.
 * 계산은 O(1)이다. 같은 tick에 여러 조건이면 권한 회수, 앱 종료, 사용자 종료, 멈춤, 목표, 안전 상한 순으로 고른다.
 */
object AssessmentEndPolicy {
    fun evaluate(
        plan: AssessmentPlan,
        live: AssessmentLiveState,
    ): EndDecision {
        val elapsed = live.elapsedMs
        if (live.permissionRevoked) return EndDecision.End(MeasurementEndReason.PERMISSION_REVOKED, elapsed, null)

        // 20초를 넘는 앱 종료 공백은 공백이 시작된(마지막 저장) 시점에 끝낸다.
        val gap = live.resumedGapMs
        if (gap != null && gap > AssessmentRules.APP_GAP_CONTINUE_MS) {
            return EndDecision.End(MeasurementEndReason.APP_EXIT, (elapsed - gap).coerceAtLeast(0), null)
        }

        if (live.userRequestedStop) return EndDecision.End(MeasurementEndReason.USER, elapsed, null)

        // 멈춘 시각으로 본다. 버틴 시간은 멈춘 시점까지다(FR-006).
        val stoppedSince = live.stoppedSinceMs
        if (stoppedSince != null && elapsed - stoppedSince >= AssessmentRules.STOP_END_MS) {
            return EndDecision.End(MeasurementEndReason.STOP, stoppedSince, AssessmentPhrases.STOPPED)
        }

        // 목표에 닿아도 이동 10분을 채운 뒤에만 끝낸다. 바로 끝내면 무효 기준(이동 10분)에 걸린다(FR-002).
        val reached = goalReached(plan, live)
        if (reached &&
            live.movingMs >= AssessmentRules.MIN_MOVING_MS
        ) {
            return EndDecision.End(MeasurementEndReason.GOAL, elapsed, AssessmentPhrases.GOAL_REACHED)
        }

        if (elapsed >= plan.safetyLimitMs) {
            return EndDecision.End(MeasurementEndReason.SAFETY_LIMIT, elapsed, AssessmentPhrases.SAFETY_LIMIT)
        }

        return EndDecision.Continue(
            AssessmentHudState(
                movingMs = live.timerMs,
                distanceMeters = live.distanceMeters,
                currentPaceSecPerKm = live.currentPaceSecPerKm,
                remaining = if (reached) remainingMinimum(live) else remaining(plan, live),
                stopEndsInMs = stoppedSince?.let { (AssessmentRules.STOP_END_MS - (elapsed - it)).coerceAtLeast(0) },
                judgedMovingMs = live.movingMs,
            ),
        )
    }

    private fun goalReached(
        plan: AssessmentPlan,
        live: AssessmentLiveState,
    ): Boolean =
        when (val target = plan.endTarget) {
            is EndTarget.Duration -> live.movingMs >= target.durationMs
            is EndTarget.Distance -> live.distanceMeters >= target.distanceMeters
            null -> false
        }

    // 목표에 닿았지만 이동 10분 전이면 이동 10분까지 남은 시간을 보인다(FR-004).
    private fun remainingMinimum(live: AssessmentLiveState): Remaining =
        Remaining.MinimumMoving((AssessmentRules.MIN_MOVING_MS - live.movingMs).coerceAtLeast(0))

    private fun remaining(
        plan: AssessmentPlan,
        live: AssessmentLiveState,
    ): Remaining =
        when (val target = plan.endTarget) {
            is EndTarget.Duration -> Remaining.GoalDuration((target.durationMs - live.movingMs).coerceAtLeast(0))
            is EndTarget.Distance -> Remaining.GoalDistance((target.distanceMeters - live.distanceMeters).coerceAtLeast(0.0))
            null -> Remaining.SafetyLimit((plan.safetyLimitMs - live.elapsedMs).coerceAtLeast(0))
        }
}
