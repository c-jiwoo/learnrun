package com.learnrun.feature.stage.nextgoal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.stage.NextGoalInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T157·T189: 다음 목표 정하기 고정값 칸 글과 NextGoalInput 사이 변환. 최종 목표 칸은 없고 넘겨받은 프로필 최종 목표만 붙인다.
class NextGoalModelTest {
    private val thirtyMinutes = Goal(Axis.DURATION, durationMs = 1_800_000)

    @Test
    fun `시간 고정은 분으로 읽고 넘겨받은 최종 목표는 고정값이 같을 때만 붙인다`() {
        val final = thirtyMinutes.copy(distanceMeters = 5_080.0)
        assertEquals(ParsedNextGoal.Valid(NextGoalInput(Axis.DURATION, thirtyMinutes, final)), parseNextGoal(Axis.DURATION, "30", final))
        assertEquals(ParsedNextGoal.Valid(NextGoalInput(Axis.DURATION, thirtyMinutes)), parseNextGoal(Axis.DURATION, " 30 "))
        // 고정값이나 축을 바꾸면 예전 최종 목표는 쓰지 않는다.
        assertEquals(
            ParsedNextGoal.Valid(NextGoalInput(Axis.DURATION, Goal(Axis.DURATION, durationMs = 2_400_000))),
            parseNextGoal(Axis.DURATION, "40", final),
        )
        assertEquals(
            ParsedNextGoal.Valid(NextGoalInput(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))),
            parseNextGoal(Axis.DISTANCE, "5", final),
        )
    }

    @Test
    fun `고정값이 비었거나 숫자가 아니면 입력 오류다`() {
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID), parseNextGoal(Axis.DURATION, ""))
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID), parseNextGoal(Axis.DURATION, "-3"))
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID), parseNextGoal(Axis.DISTANCE, "5km"))
    }

    @Test
    fun `저장된 고정값을 입력 칸 글로 되돌린다`() {
        assertEquals("30", fixedText(thirtyMinutes))
        assertEquals("21.098", fixedText(Goal(Axis.DISTANCE, distanceMeters = 21_097.5)))
    }
}
