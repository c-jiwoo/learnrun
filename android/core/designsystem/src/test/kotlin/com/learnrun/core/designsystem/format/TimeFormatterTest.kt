package com.learnrun.core.designsystem.format

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class TimeFormatterTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val newYork = ZoneId.of("America/New_York")

    // 2026-10-18(일) 23:30 UTC = 서울 2026-10-19(월) 08:30 = 뉴욕 2026-10-18(일) 19:30
    private val startedAt = Instant.parse("2026-10-18T23:30:00Z")

    @Test
    fun `UTC 시각을 사용자 시간대 날짜·요일·시각으로 보여 준다`() {
        val formatter = TimeFormatter { seoul }

        assertEquals("2026년 10월 19일", formatter.date(startedAt))
        assertEquals("월", formatter.dayOfWeek(startedAt))
        assertEquals("2026년 10월 19일 (월)", formatter.dateWithDayOfWeek(startedAt))
        assertEquals("오전 8:30", formatter.time(startedAt))
        assertEquals("2026년 10월 19일 (월) 오전 8:30", formatter.dateTime(startedAt))
    }

    @Test
    fun `오후와 자정 시각을 12시간제로 보여 준다`() {
        val formatter = TimeFormatter { ZoneId.of("UTC") }

        assertEquals("오후 1:05", formatter.time(Instant.parse("2026-10-19T13:05:00Z")))
        assertEquals("오전 12:00", formatter.time(Instant.parse("2026-10-19T00:00:00Z")))
        assertEquals("오후 12:00", formatter.time(Instant.parse("2026-10-19T12:00:00Z")))
    }

    @Test
    fun `기기 시간대를 바꾸면 표시만 바뀌고 저장된 localDate·belongingWeek는 그대로다`() {
        var deviceZone = seoul
        val formatter = TimeFormatter { deviceZone }

        // 시작할 때 고정해 저장하는 값(data-model 9절 zoneId·localDate·belongingWeek)
        val storedLocalDate = startedAt.atZone(seoul).toLocalDate()
        val storedBelongingWeek = storedLocalDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val beforeDisplay = formatter.dateTime(startedAt)

        deviceZone = newYork

        assertEquals("2026년 10월 18일 (일) 오후 7:30", formatter.dateTime(startedAt))
        assertNotEquals(beforeDisplay, formatter.dateTime(startedAt))
        assertEquals(LocalDate.of(2026, 10, 19), storedLocalDate)
        assertEquals(LocalDate.of(2026, 10, 19), storedBelongingWeek)
        // 달력 소속은 저장된 날짜를 그대로 보여 준다.
        assertEquals("2026년 10월 19일 (월)", formatter.localDate(storedLocalDate))
        assertEquals("2026년 10월 19일 (월)", formatter.localDate(storedBelongingWeek))
    }

    @Test
    fun `경과 시간은 한 시간 미만이면 분·초, 넘으면 시·분·초로 보여 준다`() {
        val formatter = TimeFormatter { seoul }

        assertEquals("0:00", formatter.elapsed(0))
        assertEquals("0:59", formatter.elapsed(59_999))
        assertEquals("32:05", formatter.elapsed(32 * 60_000L + 5_000))
        assertEquals("1:02:03", formatter.elapsed(3_723_000))
        assertEquals("12:00:00", formatter.elapsed(12 * 3_600_000L))
    }

    @Test
    fun `음수 경과 시간은 받지 않는다`() {
        val formatter = TimeFormatter { seoul }

        assertThrows<IllegalArgumentException> { formatter.elapsed(-1) }
    }

    @Test
    fun `페이스는 km당 분·초로 보여 주고 값이 없으면 대시로 보여 준다`() {
        val formatter = TimeFormatter { seoul }

        assertEquals("5'30\"", formatter.pace(330.0))
        assertEquals("5'30\"", formatter.pace(329.6))
        assertEquals("6'00\"", formatter.pace(359.5))
        assertEquals("12'05\"", formatter.pace(725.0))
        assertEquals("-'--\"", formatter.pace(null))
    }

    @Test
    fun `0 이하나 숫자가 아닌 페이스는 값 없음으로 보여 준다`() {
        val formatter = TimeFormatter { seoul }

        assertEquals("-'--\"", formatter.pace(0.0))
        assertEquals("-'--\"", formatter.pace(Double.NaN))
        assertEquals("-'--\"", formatter.pace(Double.POSITIVE_INFINITY))
    }
}
