package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Experience
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource

class RunAnswerChoiceTest {
    private fun DomainResult<*>.validation(): DomainError.Validation? = errorOrNull() as? DomainError.Validation

    @ParameterizedTest
    @CsvSource(
        "UNDER_5, 0",
        "FROM_5_TO_10, 5",
        "FROM_10_TO_20, 10",
        "FROM_20_TO_30, 20",
        "OVER_30, 30",
        "UNKNOWN, 0",
    )
    fun `선택지는 구간 하한(분)으로 저장한다`(
        choice: RunAnswerChoice,
        minutes: Int,
    ) {
        assertEquals(minutes, choice.minutes)
        assertEquals(minutes, choice.toMinutes(Experience.NEW).getOrNull())
    }

    @Test
    fun `처음 달려요에는 잘 모르겠어요를 마지막에 더한다`() {
        assertEquals(RunAnswerChoice.entries.toList(), runAnswerChoicesFor(Experience.NEW))
    }

    @ParameterizedTest
    @EnumSource(value = Experience::class, names = ["PAST", "CURRENT"])
    fun `처음 달려요가 아니면 잘 모르겠어요를 보여 주지 않는다`(experience: Experience) {
        assertEquals(RunAnswerChoice.entries - RunAnswerChoice.UNKNOWN, runAnswerChoicesFor(experience))
    }

    @ParameterizedTest
    @EnumSource(value = Experience::class, names = ["PAST", "CURRENT"])
    fun `처음 달려요가 아닌데 잘 모르겠어요를 고르면 RUN_ANSWER_INVALID다`(experience: Experience) {
        val error = RunAnswerChoice.UNKNOWN.toMinutes(experience).validation()

        assertEquals(RunAnswerChoice.RUN_ANSWER_INVALID, error?.code)
        assertEquals("runAnswerChoice", error?.field)
    }

    @ParameterizedTest
    @EnumSource(value = RunAnswerChoice::class, names = ["UNKNOWN"], mode = EnumSource.Mode.EXCLUDE)
    fun `구간 선택지는 모든 경험에서 받는다`(choice: RunAnswerChoice) {
        Experience.entries.forEach { assertEquals(choice.minutes, choice.toMinutes(it).getOrNull()) }
    }
}
