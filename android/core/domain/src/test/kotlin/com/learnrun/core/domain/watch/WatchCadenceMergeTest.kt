package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class WatchCadenceMergeTest {
    private val start = Instant.parse("2026-10-23T06:00:00Z")

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)

    private fun live(vararg seconds: Long): List<CadenceSample> =
        seconds.mapIndexed { index, s -> CadenceSample(index, at(s), 168.0, CadenceSource.WATCH) }

    private fun reading(seconds: Long) = CadenceReading(at(seconds), 172.0)

    @Test
    fun `재전송 케이던스는 기존 표본과 5초 안에 겹치지 않는 곳에만 5초 간격으로 넣고 seq를 시각 순으로 다시 매긴다`() {
        val merged = WatchCadenceMerge.addWatchRetry(live(0, 5, 60), listOf(reading(3), reading(30), reading(32), reading(35), reading(57)))

        assertEquals(listOf(at(0), at(5), at(30), at(35), at(60)), merged.map { it.at })
        assertEquals(listOf(0, 1, 2, 3, 4), merged.map { it.seq })
        assertTrue(merged.filter { it.at == at(30) || it.at == at(35) }.all { it.spm == 172.0 && it.source == CadenceSource.WATCH })
    }

    @Test
    fun `저장된 표본을 모두 같은 값으로 가진 목록만 더하기로 본다`() {
        val existing = live(0, 5)
        val merged = WatchCadenceMerge.addWatchRetry(existing, listOf(reading(30)))

        assertTrue(WatchCadenceMerge.keepsAll(existing, merged))
        assertFalse(WatchCadenceMerge.keepsAll(existing, live(0)))
        assertFalse(WatchCadenceMerge.keepsAll(existing, listOf(existing[0], existing[1].copy(spm = 150.0))))
    }

    @Test
    fun `두 기기에서 더한 표본을 합치고 같은 표본은 한 번만 남긴다`() {
        val server = WatchCadenceMerge.addWatchRetry(live(0, 5), listOf(reading(30)))
        val local = WatchCadenceMerge.addWatchRetry(live(0, 5), listOf(reading(60)))

        val union = WatchCadenceMerge.union(server, local)

        assertEquals(listOf(at(0), at(5), at(30), at(60)), union.map { it.at })
        assertTrue(WatchCadenceMerge.sameSamples(union, WatchCadenceMerge.union(local, server)))
    }
}
