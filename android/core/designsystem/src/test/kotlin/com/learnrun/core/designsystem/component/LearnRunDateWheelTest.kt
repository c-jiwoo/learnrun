package com.learnrun.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** 날짜 휠은 범위 끝 연도·달에서 고를 수 있는 월·일을 줄이고, 없는 날은 말일이나 범위 끝으로 맞춘다. */
class LearnRunDateWheelTest {
    private val min = LocalDate.of(2025, 3, 10)
    private val max = LocalDate.of(2026, 11, 13)

    @Test
    fun `범위 끝 연도는 끝 달까지만 고른다`() {
        assertEquals((3..12).toList(), monthsOf(2025, min, max))
        assertEquals((1..11).toList(), monthsOf(2026, min, max))
    }

    @Test
    fun `범위 끝 달은 끝 날까지만 고르고 나머지 달은 말일까지다`() {
        assertEquals((10..31).toList(), daysOf(YearMonth.of(2025, 3), min, max))
        assertEquals((1..13).toList(), daysOf(YearMonth.of(2026, 11), min, max))
        assertEquals((1..28).toList(), daysOf(YearMonth.of(2026, 2), min, max))
    }

    @Test
    fun `없는 날은 말일로, 범위 밖은 끝으로 맞춘다`() {
        assertEquals(LocalDate.of(2026, 2, 28), fit(2026, 2, 31, min, max))
        assertEquals(max, fit(2026, 11, 30, min, max))
        assertEquals(min, fit(2025, 3, 1, min, max))
    }
}
