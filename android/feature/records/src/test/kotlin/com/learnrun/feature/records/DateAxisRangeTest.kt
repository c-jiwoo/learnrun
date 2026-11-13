package com.learnrun.feature.records

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate

// S15P31E104-572: 날짜가 하루뿐인 체중·성장 그래프의 가로축이 몇 년씩 벌어지지 않게 앞뒤 3일만 보인다.
class DateAxisRangeTest {
    @Test
    fun `체중 날짜가 하루뿐이면 앞뒤 3일 범위를 준다`() {
        val day = LocalDate.parse("2026-11-13").toEpochDay().toDouble()

        val range = singleDateRange(listOf(day, day), SINGLE_DATE_PADDING_DAYS.toDouble())!!

        assertEquals(LocalDate.parse("2026-11-10"), LocalDate.ofEpochDay(range.min.toLong()))
        assertEquals(LocalDate.parse("2026-11-16"), LocalDate.ofEpochDay(range.max.toLong()))
    }

    @Test
    fun `성장 그래프의 시각 값도 하루뿐이면 앞뒤 3일 범위를 준다`() {
        val at = 1_794_000_000_000.0
        val padding = Duration.ofDays(SINGLE_DATE_PADDING_DAYS).toMillis().toDouble()

        val range = singleDateRange(listOf(at), padding)!!

        assertEquals(at - padding, range.min, 0.0)
        assertEquals(at + padding, range.max, 0.0)
    }

    @Test
    fun `값이 둘 이상이거나 없으면 그래프가 스스로 범위를 정한다`() {
        assertNull(singleDateRange(listOf(1.0, 2.0), 3.0))
        assertNull(singleDateRange(emptyList(), 3.0))
    }
}
