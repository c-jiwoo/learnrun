package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// 최종 목표를 넣으려면 고정값도 정해야 한다(FR-005, 2026-11-09).
class FixedValueRequiredTest {
    private val thirtyMinutes = 1_800_000L

    @Test
    fun `시간 고정에서 목표 거리만 넣으면 고정 시간을 요구한다`() {
        assertEquals(
            GoalViolation(GoalInputValidator.FIXED_VALUE_REQUIRED, "goal.durationMs"),
            GoalInputValidator.fixedValueViolation(Axis.DURATION, GoalInput(distanceMeters = 5_000.0)),
        )
    }

    @Test
    fun `거리 고정에서 목표 기록만 넣으면 고정 거리를 요구한다`() {
        assertEquals(
            GoalViolation(GoalInputValidator.FIXED_VALUE_REQUIRED, "goal.distanceMeters"),
            GoalInputValidator.fixedValueViolation(Axis.DISTANCE, GoalInput(targetTimeMs = thirtyMinutes)),
        )
    }

    @Test
    fun `고정값이 있거나 둘 다 비우면 위반이 아니다`() {
        assertNull(GoalInputValidator.fixedValueViolation(Axis.DURATION, GoalInput(durationMs = thirtyMinutes, distanceMeters = 5_000.0)))
        assertNull(GoalInputValidator.fixedValueViolation(Axis.DURATION, GoalInput()))
        assertNull(GoalInputValidator.fixedValueViolation(Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes)))
        assertNull(GoalInputValidator.fixedValueViolation(Axis.DISTANCE, GoalInput()))
    }

    @Test
    fun `예전 기록 줄이기 검사는 바꾸지 않는다`() {
        assertNull(GoalInputValidator.fixedValueViolation(Axis.RECORD, GoalInput(targetTimeMs = thirtyMinutes)))
    }

    @Test
    fun `시간 고정 30분에 목표 거리 15km는 세계 기록 수준을 넘어 받지 않는다`() {
        assertEquals(
            listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters")),
            GoalInputValidator.validate(Axis.DURATION, GoalInput(durationMs = thirtyMinutes, distanceMeters = 15_000.0), null),
        )
    }
}
