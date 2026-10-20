package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class DefaultRecommenderTest {
    @ParameterizedTest
    @CsvSource(
        "NEW, DURATION",
        "PAST, DURATION",
        "CURRENT, DISTANCE",
    )
    fun `경험별로 기본 축을 추천한다`(
        experience: Experience,
        axis: Axis,
    ) {
        assertEquals(axis, DefaultRecommender.recommend(experience).axis)
    }
}
