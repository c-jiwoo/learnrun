package com.learnrun.core.data.records

import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class CadenceSummaryProjectorTest {
    private val start = Instant.parse("2026-10-23T12:00:00Z")

    @Test
    fun `CADENCE_WEIGHTED uses the preceding sample over each valid interval`() {
        val result = calculate(listOf(sample(0, 0, 160.0), sample(1, 5, 180.0), sample(2, 15, 200.0)))!!
        assertEquals(15_000L, result.validMs)
        assertEquals(173.33333333333334, result.avgSpm, 0.000001)
        assertEquals(7L, result.trackingRevision)
        assertEquals(3L, result.trackingLocalRevision)
    }

    @Test
    fun `CADENCE_GAP accepts ten seconds and excludes longer adjacent intervals`() {
        val result = calculate(listOf(sample(0, 0, 160.0), sample(1, 10, 180.0), sample(2, 21, 200.0)))!!
        assertEquals(10_000L, result.validMs)
        assertEquals(160.0, result.avgSpm)
    }

    @Test
    fun `CADENCE_PAUSE discards the whole interval even for a short overlap`() {
        for (kind in PauseKind.entries) {
            val result =
                calculate(
                    listOf(sample(0, 0, 100.0), sample(1, 10, 180.0), sample(2, 20, 200.0)),
                    listOf(pause(4, 5, kind)),
                )!!
            assertEquals(10_000L, result.validMs)
            assertEquals(180.0, result.avgSpm)
        }
    }

    @Test
    fun `CADENCE_PAUSE excludes covering and unfinished pauses without double counting overlaps`() {
        val samples = listOf(sample(0, 0, 160.0), sample(1, 10, 180.0), sample(2, 20, 200.0))
        assertNull(calculate(samples, listOf(pause(-1, 21))))
        assertNull(calculate(samples, listOf(pause(-1, null))))
        val result = calculate(samples, listOf(pause(2, 8), pause(4, 12), pause(15, null)))
        assertNull(result)
    }

    @Test
    fun `CADENCE_PAUSE touching endpoints and empty pauses do not remove active intervals`() {
        val result =
            calculate(
                listOf(sample(0, 0, 160.0), sample(1, 10, 180.0)),
                listOf(pause(-10, 0), pause(10, 20), pause(4, 4)),
            )!!
        assertEquals(10_000L, result.validMs)
    }

    @Test
    fun `NO_CADENCE does not turn missing or zero valid time into a zero summary`() {
        assertNull(calculate(emptyList()))
        assertNull(calculate(listOf(sample(0, 0, 160.0))))
        assertNull(calculate(listOf(sample(0, 0, 160.0), sample(1, 0, 180.0))))
        assertNull(calculate(listOf(sample(0, 1, 160.0), sample(1, 0, 180.0))))
        assertNull(calculate(listOf(sample(0, 0, 160.0), sample(1, 11, 180.0))))
    }

    @Test
    fun `CADENCE_ORDER uses sequence order and preserves a measured zero`() {
        val result = calculate(listOf(sample(1, 10, 180.0), sample(0, 0, 0.0)))!!
        assertEquals(10_000L, result.validMs)
        assertEquals(0.0, result.avgSpm)
    }

    private fun calculate(
        samples: List<RunCadenceSampleEntity>,
        pauses: List<RunPauseEntity> = emptyList(),
    ) = CadenceSummaryProjector.calculate("run", 7, 3, samples, pauses)

    private fun sample(
        seq: Int,
        seconds: Long,
        spm: Double,
    ) = RunCadenceSampleEntity("run", seq, start.plusSeconds(seconds), spm, CadenceSource.PHONE)

    private fun pause(
        startSeconds: Long,
        endSeconds: Long?,
        kind: PauseKind = PauseKind.MANUAL,
    ) = RunPauseEntity("run", 0, start.plusSeconds(startSeconds), endSeconds?.let(start::plusSeconds), kind)
}
