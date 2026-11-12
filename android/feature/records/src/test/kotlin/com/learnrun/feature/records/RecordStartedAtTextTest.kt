package com.learnrun.feature.records

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class RecordStartedAtTextTest {
    @Test
    fun `같은 날짜의 기록을 시작 시각으로 구분한다`() {
        val zone = ZoneId.of("Asia/Seoul")
        assertEquals("11월 12일 목요일 · 오전 6:30", recordStartedAtText(Instant.parse("2026-11-11T21:30:00Z"), zone))
        assertEquals("11월 12일 목요일 · 오후 6:30", recordStartedAtText(Instant.parse("2026-11-12T09:30:00Z"), zone))
    }

    @Test
    fun `자정 전후 날짜와 시각은 기록 당시 시간대를 따른다`() {
        val start = Instant.parse("2026-11-11T15:05:00Z")
        assertEquals("11월 12일 목요일 · 오전 12:05", recordStartedAtText(start, ZoneId.of("Asia/Seoul")))
        assertEquals("11월 11일 수요일 · 오전 7:05", recordStartedAtText(start, ZoneId.of("America/Los_Angeles")))
    }
}
