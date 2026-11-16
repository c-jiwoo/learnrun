package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

class GrowthBodySignalsCalculatorTest {
    private val calculator = GrowthBodySignalsCalculator()

    @Test fun `groups runs by month and compares the first and latest month`() {
        val id = Id(UUID(0, 1))
        val result =
            calculator.calculate(
                listOf(
                    entry("2026-09-03", 1_000.0, 420_000, RunCadenceSummary(id, 160.0, 600_000, 1)),
                    entry("2026-09-20", 3_000.0, 1_140_000, RunCadenceSummary(id, 170.0, 1_200_000, 1)),
                    entry("2026-10-05", 2_000.0, 700_000),
                    entry("2026-11-02", 5_000.0, 1_500_000, RunCadenceSummary(id, 178.0, 900_000, 1)),
                ),
            )!!
        assertEquals(YearMonth.of(2026, 9), result.first.month)
        assertEquals(390.0, result.first.paceSecPerKm!!, 0.0001)
        assertEquals(166.666666, result.first.cadenceSpm!!, 0.0001)
        assertEquals(YearMonth.of(2026, 11), result.latest.month)
        assertEquals(300.0, result.latest.paceSecPerKm!!, 0.0001)
        assertEquals(178.0, result.latest.cadenceSpm!!, 0.0001)
    }

    @Test fun `a single month has nothing to compare`() {
        assertNull(calculator.calculate(listOf(entry("2026-11-02", 5_000.0, 1_500_000), entry("2026-11-10", 3_000.0, 900_000))))
        assertNull(calculator.calculate(emptyList()))
    }

    @Test fun `months without pace or cadence are skipped`() {
        val result =
            calculator.calculate(
                listOf(
                    entry("2026-08-01", null, 600_000),
                    entry("2026-09-01", 0.0, 0),
                    entry("2026-10-01", 2_000.0, 800_000),
                    entry("2026-11-01", 2_000.0, 700_000),
                ),
            )!!
        assertEquals(YearMonth.of(2026, 10), result.first.month)
        assertNull(result.first.cadenceSpm)
        assertEquals(YearMonth.of(2026, 11), result.latest.month)
        assertNull(calculator.calculate(listOf(entry("2026-08-01", null, 600_000), entry("2026-11-01", 2_000.0, 700_000))))
    }

    @Test fun `months list valid months oldest to newest and keeps only the last six while first stays the oldest`() {
        // 2026-01 ~ 2026-08 중 3월은 페이스·케이던스가 없어 빠지고, 유효한 7달 중 마지막 6달만 남는다.
        val entries =
            (1..8).map { month ->
                if (month == 3) {
                    entry("2026-%02d-10".format(month), null, 600_000)
                } else {
                    entry("2026-%02d-10".format(month), 1_000.0, 300_000L + month * 1_000)
                }
            }
        val result = calculator.calculate(entries.reversed())!!
        val expected = listOf(2, 4, 5, 6, 7, 8).map { YearMonth.of(2026, it) }
        assertEquals(GrowthBodySignalsCalculator.MAX_MONTHS, result.months.size)
        assertEquals(expected, result.months.map { it.month })
        assertEquals(YearMonth.of(2026, 1), result.first.month)
        assertEquals(301.0, result.first.paceSecPerKm!!, 0.0001)
        assertEquals(YearMonth.of(2026, 8), result.latest.month)
        assertEquals(result.latest, result.months.last())
        assertEquals(listOf(302.0, 304.0, 305.0, 306.0, 307.0, 308.0), result.months.map { it.paceSecPerKm })
    }

    @Test fun `months keep every valid month when there are six or fewer`() {
        val result =
            calculator.calculate(
                listOf(
                    entry("2026-11-02", 5_000.0, 1_500_000),
                    entry("2026-09-03", 1_000.0, 420_000),
                    entry("2026-10-05", null, 700_000),
                ),
            )!!
        assertEquals(listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 11)), result.months.map { it.month })
        assertEquals(listOf(result.first, result.latest), result.months)
    }

    private fun entry(
        date: String,
        meters: Double?,
        movingMs: Long?,
        cadence: RunCadenceSummary? = null,
    ) = GrowthBodySignalsCalculator.Entry(LocalDate.parse(date), SevenDaySummaryCalculator.Entry(meters, movingMs, cadence))
}
