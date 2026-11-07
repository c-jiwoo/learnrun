package com.learnrun.feature.stage.nextgoal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.stage.NextGoalInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T157: 다음 목표 정하기 입력 칸 글과 NextGoalInput 사이 변환.
class NextGoalModelTest {
    private val thirtyMinutes = Goal(Axis.DURATION, durationMs = 1_800_000)

    @Test
    fun `시간 고정은 분과 km로 읽고 최종 목표는 비워도 된다`() {
        assertEquals(
            ParsedNextGoal.Valid(NextGoalInput(Axis.DURATION, thirtyMinutes, thirtyMinutes.copy(distanceMeters = 5_080.0))),
            parseNextGoal(Axis.DURATION, "30", "5.08"),
        )
        assertEquals(ParsedNextGoal.Valid(NextGoalInput(Axis.DURATION, thirtyMinutes)), parseNextGoal(Axis.DURATION, " 30 ", " "))
    }

    @Test
    fun `거리 고정의 최종 목표 기록은 분초와 시분초와 분을 받는다`() {
        val fixed = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)
        listOf("75:59" to 4_559_000L, "1:15:59" to 4_559_000L, "76" to 4_560_000L).forEach { (text, ms) ->
            assertEquals(
                ParsedNextGoal.Valid(NextGoalInput(Axis.DISTANCE, fixed, fixed.copy(targetTimeMs = ms))),
                parseNextGoal(Axis.DISTANCE, "10", text),
            )
        }
    }

    @Test
    fun `숫자가 아니거나 60초를 넘는 기록은 입력 오류다`() {
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID), parseNextGoal(Axis.DURATION, "", "5"))
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID), parseNextGoal(Axis.DURATION, "-3", "5"))
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FINAL_INVALID), parseNextGoal(Axis.DISTANCE, "10", "75:60"))
        assertEquals(ParsedNextGoal.Invalid(NextGoalInputError.FINAL_INVALID), parseNextGoal(Axis.DURATION, "30", "5km"))
    }

    @Test
    fun `저장된 목표를 입력 칸 글로 되돌린다`() {
        assertEquals("30", fixedText(thirtyMinutes))
        assertEquals("21.098", fixedText(Goal(Axis.DISTANCE, distanceMeters = 21_097.5)))
        assertEquals("5.08", finalText(thirtyMinutes.copy(distanceMeters = 5_080.0)))
        assertEquals("75:59", finalText(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000)))
        assertEquals("", finalText(null))
    }
}
