package com.learnrun.feature.onboarding.settings

import com.learnrun.core.domain.assessment.ExpectedRecord
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.stage.Vdot
import kotlin.math.floor

/**
 * 설정 운동 목표의 목표 칸에 흐린 안내 글자로 보이는 예상값(T199). 마지막 유효 측정의 VDOT로 지금 고정값에 맞춰 환산한다.
 * "예상 기록 … 쓰기" 링크([com.learnrun.core.domain.onboarding.RecordGoalSuggestion])와 달리 측정 거리와 고정 거리가 달라도 보인다.
 * 칸 값은 채우지 않는다. 측정이 없거나 고정값이 비었거나 계산할 수 없으면 null이다.
 */
internal object GoalPrediction {
    private const val MS_PER_MINUTE = 60_000L

    // 부동소수 오차로 1.7km가 1.6km로 내려가지 않게 아주 작은 값을 더하고 내린다.
    private const val EPSILON = 1e-9

    /** 거리 고정 목표 기록 예상(분). 1초라도 넘으면 다음 분으로 올린다(004 목표 기록 범위와 같은 쪽). */
    fun recordMinutes(
        measurement: MeasurementResult?,
        fixedDistanceMeters: Double?,
    ): Long? {
        val measured = measurement?.takeIf { it.valid } ?: return null
        val distance = fixedDistanceMeters?.takeIf { it > 0.0 } ?: return null
        val ms =
            runCatching { ExpectedRecord.of(measured.distanceMeters, measured.sustainedMs, distance) }
                .getOrNull() ?: return null
        return (ms + MS_PER_MINUTE - 1) / MS_PER_MINUTE
    }

    /** 시간 고정 목표 거리 예상(m). 0.1km 단위로 내린다. */
    fun targetDistanceMeters(
        measurement: MeasurementResult?,
        fixedDurationMs: Long?,
    ): Double? {
        val measured = measurement?.takeIf { it.valid } ?: return null
        val duration = fixedDurationMs?.takeIf { it > 0 } ?: return null
        val meters =
            runCatching {
                Vdot.distanceMeters(Vdot.of(measured.distanceMeters, measured.sustainedMs.toDouble()), duration.toDouble())
            }.getOrNull() ?: return null
        val step = OnboardingRules.DISTANCE_STEP_METERS
        return (floor(meters / step + EPSILON) * step).takeIf { it > 0.0 }
    }
}
