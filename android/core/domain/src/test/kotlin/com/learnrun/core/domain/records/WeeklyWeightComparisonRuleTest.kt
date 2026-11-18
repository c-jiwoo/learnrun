package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class WeeklyWeightComparisonRuleTest {
    private val week = LocalDate.of(2026, 10, 19)
    private val rule = WeeklyWeightComparisonRule()

    @Test fun `WEIGHT_TWO_WEEKS uses last representative in each stored week`() {
        val points = listOf(point(-8, 80.0), point(-7, 73.0), point(-1, 72.0), point(0, 71.9), point(4, 70.5), point(7, 60.0))
        assertEquals(WeeklyWeightComparison(70.5, 72.0, WeightComparisonState.OK), rule.compare(points, week))
    }

    @Test fun `WEIGHT_INSUFFICIENT never substitutes zero or carries older weeks`() {
        for (points in listOf(emptyList(), listOf(point(-8, 72.0), point(1, 70.5)), listOf(point(-1, 72.0)))) {
            assertEquals(WeightComparisonState.INSUFFICIENT, rule.compare(points, week).state)
        }
    }

    private fun point(
        offset: Long,
        kg: Double,
    ) = DailyWeight(week.plusDays(offset), kg, WeightRecordSource.MANUAL, Id(UUID.randomUUID()))
}
