package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class WeightPaceNoticeRuleTest {
    private val week = LocalDate.of(2026, 10, 19)
    private val rule = WeightPaceNoticeRule()

    @Test fun `WEIGHT_TOO_FAST uses last representative in each stored week`() {
        val points = listOf(point(-8, 80.0), point(-7, 73.0), point(-1, 72.0), point(0, 71.9), point(4, 70.5), point(7, 60.0))
        assertEquals(WeeklyWeightComparison(70.5, 72.0, 1.5, WeightComparisonState.TOO_FAST), rule.compare(points, week))
    }

    @Test fun `WEIGHT_INSUFFICIENT never substitutes zero or carries older weeks`() {
        for (points in listOf(emptyList(), listOf(point(-8, 72.0), point(1, 70.5)), listOf(point(-1, 72.0)))) {
            val result = rule.compare(points, week)
            assertEquals(WeightComparisonState.INSUFFICIENT, result.state)
            assertNull(result.lossKg)
        }
    }

    @Test fun `WEIGHT_BOUNDARY manual decimal one kilogram and normal gains remain OK`() {
        for ((previous, current) in listOf(64.2 to 63.2, 72.0 to 71.0, 72.0 to 71.5, 72.0 to 72.0, 72.0 to 73.0)) {
            assertEquals(WeightComparisonState.OK, rule.compare(listOf(point(-1, previous), point(1, current)), week).state)
        }
        assertEquals(WeightComparisonState.TOO_FAST, rule.compare(listOf(point(-1, 72.0), point(1, 70.9)), week).state)
    }

    private fun point(
        offset: Long,
        kg: Double,
    ) = DailyWeight(week.plusDays(offset), kg, WeightRecordSource.MANUAL, Id(UUID.randomUUID()))
}
