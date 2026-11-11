package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import java.time.Instant

/**
 * 목표 변경 여정의 근거 고르기(research §9, FR-042). [JourneyTransitionRule]과 002 설정 목표 화면의 닿는지 미리 보기가 같이 쓴다.
 */
object JourneyBasisRules {
    /**
     * 여정과 관계없이 가장 최근 통과한 기록 도전. 최근 순서는 판정 도착 시각이 아니라 `tracking.endedAt`(같으면 id)다.
     * [now] 뒤에 끝났거나 판정이 확정된 기록은 보지 않는다.
     */
    fun latestPassedChallenge(
        runs: List<RunRecord>,
        owner: Id,
        now: Instant,
    ): RunRecord? =
        runs
            .filter {
                it.userId == owner && it.kind == RunKind.CHALLENGE && it.judgement.status == JudgementStatus.PASSED &&
                    it.tracking.endedAt?.let { end -> !end.isAfter(now) } == true &&
                    it.judgement.finalizedAt?.isAfter(now) != true
            }.maxWithOrNull(compareBy({ it.tracking.endedAt }, { it.id.toString() }))

    /**
     * 새 고정값을 쉬지 않고 달려 본 기록이 있는지. 시간 고정 T면 최대 연속 이동 시간 ≥ T,
     * 거리 고정 D면 연속 이동 거리 ≥ D인 끝난 기록이 하나라도 있으면 해 본 것으로 본다.
     * 연속 값을 저장하지 않은 기록은 `JourneyRules`의 근거 계산과 같이 전체 이동 값·평균 페이스로 대신한다.
     */
    fun hasDoneFixedValue(
        runs: List<RunRecord>,
        owner: Id,
        profile: AppliedProfileGoal,
        now: Instant,
        config: StageRuleConfig = StageRuleConfig.DEFAULT,
    ): Boolean {
        val goal = requireNotNull(profile.goal)
        return runs.any { run ->
            val tracking = run.tracking
            run.userId == owner && tracking.endedAt?.let { !it.isAfter(now) } == true && tracking.movingMs > 0L &&
                tracking.distanceMeters > 0.0 &&
                when (profile.axis) {
                    Axis.DURATION -> (tracking.maxContinuousMovingMs ?: tracking.movingMs) >= requireNotNull(goal.durationMs)
                    else -> continuousDistance(tracking) >= requireNotNull(goal.distanceMeters) - config.tolerance
                }
        }
    }

    private fun continuousDistance(tracking: Tracking): Double =
        tracking.maxContinuousDistanceMeters ?: run {
            val continuousMs = tracking.maxContinuousMovingMs ?: tracking.movingMs
            if (continuousMs == tracking.movingMs) tracking.distanceMeters else tracking.distanceMeters * continuousMs / tracking.movingMs
        }
}
