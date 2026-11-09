package com.learnrun.core.domain.tracking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CadenceDiagnosticsTest {
    @Test
    fun `현재 정책의 경계와 제외 사유를 구분하고 동일 판정은 반복하지 않는다`() {
        val lines = mutableListOf<String>()
        val trace = CadenceDiagnostics(lines::add)
        trace.decision(0, null, 5_000)
        trace.decision(1_000_000, null, 5_000)
        trace.decision(0, 1_000_000_000, 5_000)
        trace.decision(6_000_000_000, 1_000_000_000, 5_000)
        trace.decision(6_001_000_000, 1_000_000_000, 5_000)
        assertEquals(listOf("no_sample", "future", "available", "expired"), lines.map { it.substringAfter("reason=") })
        assertTrue(lines.last().contains("ageMs=5001"))
    }

    @Test
    fun `수신 로그는 같은 기기 기준 측정 시각과 수신 지연만 기록한다`() {
        val lines = mutableListOf<String>()
        CadenceDiagnostics(lines::add).received("phone_engine", 8_000_000_000, 2_000_000_000)
        assertEquals("stage=phone_engine sampleMs=2000 nowMs=8000 ageMs=6000", lines.single())
    }
}
