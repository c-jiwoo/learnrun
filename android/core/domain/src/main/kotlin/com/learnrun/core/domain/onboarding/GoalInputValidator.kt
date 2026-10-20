package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 목표 화면 입력. 단위는 001 Goal·프로필과 같다. 고른 축에 쓰지 않는 값은 검사하지 않고 [GoalProfileMapper]가 버린다.
 * [distanceMeters]는 DISTANCE의 목표 거리이자 RECORD의 목표 거리(targetDistanceMeters)다.
 */
data class GoalInput(
    val durationMs: Long? = null,
    val distanceMeters: Double? = null,
    val targetTimeMs: Long? = null,
    val targetWeightKg: Double? = null,
    val periodWeeks: Int? = null,
)

/** [code]는 contracts/onboarding-api.yaml GoalValidationCode, [field]는 프로필 필드 경로다. */
data class GoalViolation(
    val code: String,
    val field: String,
)

object GoalValidationCode {
    const val DURATION_OUT_OF_RANGE = "DURATION_OUT_OF_RANGE"
    const val DURATION_STEP_MISMATCH = "DURATION_STEP_MISMATCH"
    const val DISTANCE_OUT_OF_RANGE = "DISTANCE_OUT_OF_RANGE"
    const val DISTANCE_STEP_MISMATCH = "DISTANCE_STEP_MISMATCH"
    const val TARGET_DISTANCE_REQUIRED = "TARGET_DISTANCE_REQUIRED"
    const val TARGET_TIME_OUT_OF_RANGE = "TARGET_TIME_OUT_OF_RANGE"
}

/** 목표 범위·단위 검사(FR-005~008, research R8·R9). 서버 GoalInputPolicy와 같은 규칙이다. */
object GoalInputValidator {
    private const val MINUTE_MS = 60_000L

    fun validate(
        axis: Axis,
        input: GoalInput,
        currentWeightKg: Double?,
    ): List<GoalViolation> =
        when (axis) {
            Axis.DURATION -> listOfNotNull(input.durationMs?.let(::durationViolation))

            Axis.DISTANCE -> listOfNotNull(input.distanceMeters?.let { distanceViolation(it, "goal.distanceMeters") })

            Axis.RECORD -> recordViolations(input)

            // WEIGHT 규칙은 US4에서 더한다.
            Axis.WEIGHT -> emptyList()
        }

    private fun durationViolation(durationMs: Long): GoalViolation? {
        val field = "goal.durationMs"
        val minutes = durationMs / MINUTE_MS
        return when {
            durationMs < OnboardingRules.DURATION_MINUTES.first * MINUTE_MS ||
                durationMs > OnboardingRules.DURATION_MINUTES.last * MINUTE_MS -> {
                GoalViolation(GoalValidationCode.DURATION_OUT_OF_RANGE, field)
            }

            durationMs % MINUTE_MS != 0L || minutes % OnboardingRules.DURATION_STEP_MINUTES != 0L -> {
                GoalViolation(GoalValidationCode.DURATION_STEP_MISMATCH, field)
            }

            else -> {
                null
            }
        }
    }

    /** 프리셋은 그대로 받고, 직접 입력은 범위 안의 0.5km 배수만 받는다. 반올림하지 않는다. */
    private fun distanceViolation(
        meters: Double,
        field: String,
    ): GoalViolation? =
        when {
            meters in OnboardingRules.DISTANCE_PRESETS_METERS -> null
            meters !in OnboardingRules.DISTANCE_RANGE_METERS -> GoalViolation(GoalValidationCode.DISTANCE_OUT_OF_RANGE, field)
            !isMultipleOf(meters, OnboardingRules.DISTANCE_STEP_METERS) -> GoalViolation(GoalValidationCode.DISTANCE_STEP_MISMATCH, field)
            else -> null
        }

    private fun recordViolations(input: GoalInput): List<GoalViolation> {
        val field = "targetDistanceMeters"
        val distance = input.distanceMeters ?: return listOf(GoalViolation(GoalValidationCode.TARGET_DISTANCE_REQUIRED, field))
        // 목표 거리가 틀리면 1km당 기록 범위를 계산할 수 없다.
        distanceViolation(distance, field)?.let { return listOf(it) }
        val targetTimeMs = input.targetTimeMs ?: return emptyList()
        val secPerKm = targetTimeMs / 1_000.0 / (distance / 1_000.0)
        val range = OnboardingRules.TARGET_TIME_SEC_PER_KM
        return if (secPerKm < range.first || secPerKm > range.last) {
            listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs"))
        } else {
            emptyList()
        }
    }

    private fun isMultipleOf(
        value: Double,
        step: Double,
    ): Boolean {
        val ratio = value / step
        return abs(ratio - ratio.roundToLong()) < 1e-9
    }
}
