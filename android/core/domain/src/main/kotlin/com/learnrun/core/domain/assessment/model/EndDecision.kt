package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.stage.MeasurementEndReason

/** [com.learnrun.core.domain.assessment.AssessmentEndPolicy] 결과. */
sealed interface EndDecision {
    data class Continue(
        val hud: AssessmentHudState,
    ) : EndDecision

    /**
     * 측정을 끝낸다. 006은 [cutoffElapsedMs] 시점을 종료 기준으로 저장하고 [cuePhraseKey]가 있으면 확인 없이 재생한다.
     * 20초 멈춤이면 [cutoffElapsedMs]는 멈춤이 시작된 시점이다.
     */
    data class End(
        val endReason: MeasurementEndReason,
        val cutoffElapsedMs: Long,
        val cuePhraseKey: String?,
    ) : EndDecision
}

/** 측정 화면 표시 값(FR-004). */
data class AssessmentHudState(
    val elapsedMs: Long,
    val distanceMeters: Double,
    val currentPaceSecPerKm: Double?,
    val remaining: Remaining,
    // 멈춤·일시정지로 측정이 끝나기까지 남은 시간(FR-006, 2026-11-13). 쉬고 있지 않으면 null.
    val stopEndRemainingMs: Long? = null,
) : com.learnrun.core.domain.tracking.PolicyView

/**
 * 목표까지 남은 값. 목표가 없으면 안전 상한까지 남은 시간이고, 목표에 닿았지만 이동 10분 전이면 이동 10분까지 남은 시간이다(FR-004).
 * 값은 0 아래로 내려가지 않는다.
 */
sealed interface Remaining {
    data class GoalDuration(
        val remainingMs: Long,
    ) : Remaining

    data class GoalDistance(
        val remainingMeters: Double,
    ) : Remaining

    data class SafetyLimit(
        val remainingMs: Long,
    ) : Remaining

    data class MinimumMoving(
        val remainingMs: Long,
    ) : Remaining
}
