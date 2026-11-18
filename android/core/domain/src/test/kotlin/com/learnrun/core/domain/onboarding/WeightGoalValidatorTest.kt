package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 표본 표(goalInputCases)로 다 보기 어려운 WEIGHT 조합과 감량 경고(FR-012). */
class WeightGoalValidatorTest {
    @Test
    fun `현재 체중이 범위 밖이면 목표 체중 비교는 하지 않는다`() {
        val violations = GoalInputValidator.validate(Axis.WEIGHT, GoalInput(targetWeightKg = 250.0), currentWeightKg = 210.0)

        assertEquals(
            listOf(
                GoalViolation(GoalValidationCode.WEIGHT_OUT_OF_RANGE, "currentWeightKg"),
                GoalViolation(GoalValidationCode.WEIGHT_OUT_OF_RANGE, "goal.targetWeightKg"),
            ),
            violations,
        )
    }

    @Test
    fun `목표 체중도 30~200kg·0_1kg 단위다`() {
        assertEquals(
            listOf(GoalViolation(GoalValidationCode.WEIGHT_STEP_MISMATCH, "goal.targetWeightKg")),
            GoalInputValidator.validate(Axis.WEIGHT, GoalInput(targetWeightKg = 65.05), currentWeightKg = 70.0),
        )
    }

    @Test
    fun `위반이 여러 개면 모두 돌려준다`() {
        val violations =
            GoalInputValidator.validate(
                Axis.WEIGHT,
                GoalInput(targetWeightKg = 72.0, periodWeeks = 30),
                currentWeightKg = 70.0,
            )

        assertEquals(
            listOf(
                GoalViolation(GoalValidationCode.TARGET_WEIGHT_NOT_LOWER, "goal.targetWeightKg"),
                GoalViolation(GoalValidationCode.PERIOD_OUT_OF_RANGE, "goal.periodWeeks"),
            ),
            violations,
        )
    }

    @Test
    fun `주당 감량 폭이 1kg을 넘으면 경고한다`() {
        // 70 → 60kg을 8주에: 주당 1.25kg
        assertTrue(GoalInputValidator.weightLossWarning(GoalInput(targetWeightKg = 60.0, periodWeeks = 8), currentWeightKg = 70.0))
    }

    @Test
    fun `주당 정확히 1kg이면 경고하지 않는다`() {
        assertFalse(GoalInputValidator.weightLossWarning(GoalInput(targetWeightKg = 62.0, periodWeeks = 8), currentWeightKg = 70.0))
    }

    @Test
    fun `목표 체중이나 기간 중 하나라도 비면 경고하지 않는다`() {
        assertFalse(GoalInputValidator.weightLossWarning(GoalInput(targetWeightKg = 50.0), currentWeightKg = 70.0))
        assertFalse(GoalInputValidator.weightLossWarning(GoalInput(periodWeeks = 4), currentWeightKg = 70.0))
        assertFalse(GoalInputValidator.weightLossWarning(GoalInput(targetWeightKg = 50.0, periodWeeks = 4), currentWeightKg = null))
    }

    @Test
    fun `경고는 저장을 막지 않는다`() {
        val input = GoalInput(targetWeightKg = 60.0, periodWeeks = 8)

        assertTrue(GoalInputValidator.weightLossWarning(input, currentWeightKg = 70.0))
        assertTrue(GoalInputValidator.validate(Axis.WEIGHT, input, currentWeightKg = 70.0).isEmpty())
    }
}
