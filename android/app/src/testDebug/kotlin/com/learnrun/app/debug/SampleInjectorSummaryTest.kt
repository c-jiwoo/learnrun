package com.learnrun.app.debug

import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class SampleInjectorSummaryTest {
    private val clock = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    @Test
    fun `OFFLINE_PENDING 요약은 진행 중 run과 stage 단계를 보여 준다`() {
        val summary = summarize(SampleRunGenerator.generate(SampleScenario.OFFLINE_PENDING, 42, clock, owner))

        assertEquals(4, summary.runCount)
        assertEquals(1, summary.inProgressCount)
        assertEquals(3, summary.stageNumber)
        assertNull(summary.validationError)
    }

    @Test
    fun `INVALID_ASSESSMENT 요약은 stage 없음으로 보인다`() {
        val summary = summarize(SampleRunGenerator.generate(SampleScenario.INVALID_ASSESSMENT, 42, clock, owner))

        assertNull(summary.stageNumber)
        assertEquals("측정 1개, stage 없음", summary.lines()[2])
    }
}
