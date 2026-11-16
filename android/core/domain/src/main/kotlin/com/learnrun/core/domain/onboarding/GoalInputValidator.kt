package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.stage.WorldRecordLimit
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 목표 화면 입력. 단위는 001 Goal·프로필과 같다. 고른 축에 쓰지 않는 값은 검사하지 않고 [GoalProfileMapper]가 버린다.
 * [distanceMeters]는 DURATION의 선택 최종 목표 거리, DISTANCE의 고정 거리, RECORD의 목표 거리(targetDistanceMeters)다.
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
    const val CURRENT_WEIGHT_REQUIRED = "CURRENT_WEIGHT_REQUIRED"
    const val WEIGHT_OUT_OF_RANGE = "WEIGHT_OUT_OF_RANGE"
    const val WEIGHT_STEP_MISMATCH = "WEIGHT_STEP_MISMATCH"
    const val TARGET_WEIGHT_NOT_LOWER = "TARGET_WEIGHT_NOT_LOWER"
    const val PERIOD_OUT_OF_RANGE = "PERIOD_OUT_OF_RANGE"
}

/** 목표 범위·단위 검사(FR-005~012, research R8~R10). 서버 GoalInputPolicy와 같은 규칙이다. */
object GoalInputValidator {
    private const val MINUTE_MS = 60_000L

    /** 최종 목표를 넣으려면 고정값도 정해야 한다(FR-005). 서버 계약 코드 목록([GoalValidationCode])에는 아직 없다. */
    const val FIXED_VALUE_REQUIRED = "FIXED_VALUE_REQUIRED"
    private val worldRecordLimit = WorldRecordLimit()

    fun validate(
        axis: Axis,
        input: GoalInput,
        currentWeightKg: Double?,
    ): List<GoalViolation> =
        when (axis) {
            Axis.DURATION -> durationViolations(input)
            Axis.DISTANCE -> distanceViolations(input)
            Axis.RECORD -> recordViolations(input)
            Axis.WEIGHT -> weightViolations(input, currentWeightKg)
        }

    /**
     * 최종 목표만 넣고 고정값을 비웠으면 위반이다(FR-005, 2026-11-09). 시간 고정은 목표 거리, 거리 고정은 목표 기록이 최종 목표다.
     * [validate]와 서버 공용 표(shared/onboarding/goal-input-cases.json)에는 아직 넣지 않아 설정·서버 검사는 그대로다.
     */
    fun fixedValueViolation(
        axis: Axis,
        input: GoalInput,
    ): GoalViolation? =
        when (axis) {
            Axis.DURATION -> {
                GoalViolation(FIXED_VALUE_REQUIRED, "goal.durationMs").takeIf { input.durationMs == null && input.distanceMeters != null }
            }

            Axis.DISTANCE -> {
                GoalViolation(FIXED_VALUE_REQUIRED, "goal.distanceMeters").takeIf {
                    input.distanceMeters == null && input.targetTimeMs != null
                }
            }

            Axis.RECORD, Axis.WEIGHT -> {
                null
            }
        }

    /**
     * 주당 감량 폭이 1kg을 넘으면 true(FR-012). 목표 체중·기간·현재 체중이 모두 있을 때만 본다.
     * 저장은 막지 않고 화면이 한 번 알린다.
     */
    fun weightLossWarning(
        input: GoalInput,
        currentWeightKg: Double?,
    ): Boolean {
        val current = currentWeightKg ?: return false
        val target = input.targetWeightKg ?: return false
        val weeks = input.periodWeeks ?: return false
        return (current - target) / weeks > OnboardingRules.WEEKLY_LOSS_WARNING_KG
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

    /** 프리셋은 그대로 받고, 직접 입력은 범위 안의 0.1km 배수만 받는다. 반올림하지 않는다. */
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
        return listOfNotNull(targetTimeViolation(distance, targetTimeMs))
    }

    private fun durationViolations(input: GoalInput): List<GoalViolation> {
        val duration = input.durationMs ?: OnboardingRules.DEFAULT_FIXED_DURATION_MS
        input.durationMs?.let(::durationViolation)?.let { return listOf(it) }
        val distance = input.distanceMeters ?: return emptyList()
        return if (!distance.isFinite() || distance <= 0 || !worldRecordLimit.isDistanceInRange(duration, distance)) {
            listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters"))
        } else {
            emptyList()
        }
    }

    private fun distanceViolations(input: GoalInput): List<GoalViolation> {
        input.distanceMeters?.let { distanceViolation(it, "goal.distanceMeters") }?.let { return listOf(it) }
        val time = input.targetTimeMs ?: return emptyList()
        return listOfNotNull(targetTimeViolation(input.distanceMeters ?: OnboardingRules.DEFAULT_FIXED_DISTANCE_METERS, time))
    }

    private fun targetTimeViolation(
        distanceMeters: Double,
        targetTimeMs: Long,
    ): GoalViolation? {
        val secPerKm = targetTimeMs / distanceMeters
        return if (!worldRecordLimit.isRecordInRange(distanceMeters, targetTimeMs) ||
            secPerKm > OnboardingRules.TARGET_TIME_MAX_SEC_PER_KM
        ) {
            GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs")
        } else {
            null
        }
    }

    /** 현재 체중은 꼭 받고, 목표 체중(< 현재)과 기간은 각각 선택이다(FR-010, research R4). */
    private fun weightViolations(
        input: GoalInput,
        currentWeightKg: Double?,
    ): List<GoalViolation> {
        val currentField = "currentWeightKg"
        val current =
            if (currentWeightKg == null) {
                GoalViolation(GoalValidationCode.CURRENT_WEIGHT_REQUIRED, currentField)
            } else {
                weightViolation(currentWeightKg, currentField)
            }
        // 현재 체중이 유효할 때만 목표 체중과 비교한다.
        val validCurrent = currentWeightKg.takeIf { current == null }
        val targetField = "goal.targetWeightKg"
        val target =
            input.targetWeightKg?.let { targetWeight ->
                weightViolation(targetWeight, targetField)
                    ?: GoalViolation(GoalValidationCode.TARGET_WEIGHT_NOT_LOWER, targetField)
                        .takeIf { validCurrent != null && targetWeight >= validCurrent }
            }
        val period =
            input.periodWeeks
                ?.takeIf { it !in OnboardingRules.PERIOD_WEEKS }
                ?.let { GoalViolation(GoalValidationCode.PERIOD_OUT_OF_RANGE, "goal.periodWeeks") }
        return listOfNotNull(current, target, period)
    }

    private fun weightViolation(
        kg: Double,
        field: String,
    ): GoalViolation? =
        when {
            kg !in OnboardingRules.WEIGHT_KG -> GoalViolation(GoalValidationCode.WEIGHT_OUT_OF_RANGE, field)
            !isMultipleOf(kg, OnboardingRules.WEIGHT_STEP_KG) -> GoalViolation(GoalValidationCode.WEIGHT_STEP_MISMATCH, field)
            else -> null
        }

    private fun isMultipleOf(
        value: Double,
        step: Double,
    ): Boolean {
        val ratio = value / step
        return abs(ratio - ratio.roundToLong()) < 1e-9
    }
}
