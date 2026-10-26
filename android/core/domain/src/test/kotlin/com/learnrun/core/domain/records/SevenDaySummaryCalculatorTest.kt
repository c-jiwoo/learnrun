package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Split
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class SevenDaySummaryCalculatorTest {
    private val calculator = SevenDaySummaryCalculator()

    @Test fun `AGG_PACE uses paired totals while arithmetic averages exclude only missing values`() {
        val result = calculator.calculate(listOf(entry(1_000.0, 360_000), entry(5_000.0, 2_400_000)))
        assertEquals(460.0, result.aggregatePaceSecPerKm!!, 0.0001)
        assertEquals(3_000.0, result.avgDistanceMeters!!, 0.0001)
        assertEquals(1_380_000.0, result.avgMovingMs!!, 0.0001)
        val missing = calculator.calculate(listOf(entry(null, 600_000), entry(1_000.0, null), entry(0.0, 0)))
        assertEquals(500.0, missing.avgDistanceMeters!!, 0.0001)
        assertEquals(300_000.0, missing.avgMovingMs!!, 0.0001)
        assertNull(missing.aggregatePaceSecPerKm)
    }

    @Test fun `CADENCE_WEIGHTED uses valid measurement duration and excludes missing cadence`() {
        val id = Id(UUID(0, 1))
        val entries =
            listOf(
                entry(1_000.0, 600_000).copy(cadence = RunCadenceSummary(id, 160.0, 600_000, 1)),
                entry(2_000.0, 1_200_000).copy(cadence = RunCadenceSummary(id, 180.0, 1_200_000, 1)),
                entry(1_000.0, 600_000),
            )
        val result = calculator.calculate(entries)
        assertEquals(173.333333, result.weightedCadenceSpm!!, 0.0001)
        assertEquals(1_800_000L, result.cadenceValidMs)
        assertNull(calculator.calculate(listOf(entry(1_000.0, 600_000))).weightedCadenceSpm)
    }

    @Test fun `SPLIT_AVG groups completed valid splits by index with distance weighting`() {
        val result =
            calculator.calculate(
                listOf(
                    entry(
                        3_000.0,
                        1_200_000,
                    ).copy(
                        splits =
                            listOf(
                                Split(0, 1_000.0, 360_000, 360.0),
                                Split(1, 1_000.0, 420_000, 420.0),
                                Split(2, 999.5, 420_000, 420.0),
                            ),
                    ),
                    entry(
                        1_400.0,
                        600_000,
                    ).copy(
                        splits =
                            listOf(
                                Split(0, 1_000.0, 480_000, 480.0),
                                Split(1, 400.0, 120_000, 300.0),
                                Split(3, 999.4, 420_000, 420.0),
                                Split(4, 1_000.0, 420_000, null),
                            ),
                    ),
                ),
            )
        assertEquals(listOf(0, 1, 2), result.splitPaces.map { it.index })
        assertEquals(listOf(2, 1, 1), result.splitPaces.map { it.sampleCount })
        assertEquals(420.0, result.splitPaces.first().paceSecPerKm, 0.0001)
        assertEquals(420_000.0 / 999.5, result.splitPaces.last().paceSecPerKm, 0.0001)
    }

    @Test fun `NO_RECENT and zero denominators stay missing`() {
        val empty = calculator.calculate(emptyList())
        assertEquals(0, empty.runCount)
        assertNull(empty.avgDistanceMeters)
        assertNull(empty.avgMovingMs)
        assertNull(empty.aggregatePaceSecPerKm)
        assertNull(empty.weightedCadenceSpm)
        val zero = calculator.calculate(listOf(entry(0.0, 0)))
        assertEquals(0.0, zero.avgDistanceMeters!!, 0.0)
        assertNull(zero.aggregatePaceSecPerKm)
    }

    private fun entry(
        distance: Double?,
        moving: Long?,
    ) = SevenDaySummaryCalculator.Entry(distance, moving)
}
