package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class WatchSampleMergeTest {
    private val start = Instant.parse("2026-10-23T06:00:00Z")
    private val end = start.plusSeconds(600)
    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000320"))

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)

    private fun live(vararg seconds: Long): List<HeartRateSample> =
        seconds.mapIndexed { index, s -> HeartRateSample(index, at(s), 140, trusted = true, HeartRateSource.WATCH_LIVE) }

    private fun reading(
        seconds: Long,
        bpm: Int = 150,
    ) = HeartRateReading(at(seconds), bpm)

    private fun sample(
        seconds: Long,
        source: HeartRateSource,
        bpm: Int = 130,
    ) = HeartRateSample(0, at(seconds), bpm, trusted = true, source)

    @Nested
    inner class RetryDedupe {
        private fun packet(seq: Long) = WatchLivePacket(runId, seq, seq * 1_000_000_000L, 170.0, 150, trusted = true)

        @Test
        fun `재전송 packet은 이미 받은 seq와 같은 묶음 안 중복을 버린다`() {
            val fresh = WatchSampleMerge.unseenPackets(listOf(packet(3), packet(4), packet(4), packet(5)), received = setOf(3L))

            assertEquals(listOf(4L, 5L), fresh.map { it.seq })
        }

        @Test
        fun `다른 run의 packet은 버린다`() {
            val other = packet(9).copy(runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000420")))

            assertTrue(WatchSampleMerge.unseenPackets(listOf(other), received = emptySet(), runId = runId).isEmpty())
        }
    }

    @Nested
    inner class Gaps {
        @Test
        fun `처음·중간·끝에서 10초 넘게 비면 공백이다`() {
            val gaps = WatchSampleMerge.gaps(live(15, 20, 200, 205), start, end)

            assertEquals(
                listOf(
                    HeartRateGap(at(0), at(15)),
                    HeartRateGap(at(20), at(200)),
                    HeartRateGap(at(205), end),
                ),
                gaps,
            )
        }

        @Test
        fun `10초 이하 간격은 공백이 아니다`() {
            assertTrue(WatchSampleMerge.gaps(live(0, 10, 20), start, at(25)).isEmpty())
        }

        @Test
        fun `심박이 하나도 없으면 전체가 공백이다`() {
            assertEquals(listOf(HeartRateGap(start, end)), WatchSampleMerge.gaps(emptyList(), start, end))
        }
    }

    @Nested
    inner class Merge {
        @Test
        fun `측정 실패는 기존 Health Connect 값을 대체하지 않고 양수 이상치는 두 보충 경로에서 보존한다`() {
            val existing = listOf(sample(10, HeartRateSource.HEALTH_CONNECT))
            val readings = listOf(reading(10, 0), reading(20, -1), reading(30, 1), reading(40, 29), reading(50, 231))
            val retry = WatchSampleMerge.addWatchRetry(existing, readings)
            val health = WatchSampleMerge.addHealthConnect(existing, readings, start, end)

            for (merged in listOf(retry, health)) {
                assertEquals(listOf(130, 1, 29, 231), merged.map { it.bpm })
                assertTrue(merged.first().trusted)
                assertTrue(merged.drop(1).all { !it.trusted })
                assertTrue(merged.all { it.validate() is com.learnrun.core.domain.common.DomainResult.Success })
            }
        }

        @Test
        fun `동기화 병합은 양쪽 표본의 중복 개수를 보존하고 반복해도 늘지 않는다`() {
            val sample = live(0).single()
            val server = listOf(sample, sample.copy(seq = 1))
            val local = live(0, 100)
            val merged = WatchSampleMerge.union(server, local)

            assertEquals(3, merged.size)
            assertTrue(WatchSampleMerge.keepsAll(server, merged))
            assertTrue(WatchSampleMerge.keepsAll(local, merged))
            assertEquals(merged, WatchSampleMerge.union(merged, local))
            assertEquals(merged, WatchSampleMerge.union(local, server))
        }

        @Test
        fun `워치 재전송은 1초 안의 Health Connect 값을 대체하고 워치 값과 겹치면 넣지 않는다`() {
            val existing = listOf(sample(0, HeartRateSource.WATCH_LIVE), sample(50, HeartRateSource.HEALTH_CONNECT))

            val merged = WatchSampleMerge.addWatchRetry(existing, listOf(reading(0), reading(50)))

            assertEquals(listOf(HeartRateSource.WATCH_LIVE, HeartRateSource.WATCH_RETRY), merged.map { it.source })
            assertEquals(150, merged.single { it.at == at(50) }.bpm)
            assertTrue(WatchSampleMerge.keepsAll(existing, merged))
            assertFalse(WatchSampleMerge.sameSamples(existing, merged))
        }

        @Test
        fun `keepsAll은 워치 값으로 바뀐 Health Connect 표본만 빠지는 것을 허용한다`() {
            val health = listOf(sample(50, HeartRateSource.HEALTH_CONNECT))

            assertTrue(WatchSampleMerge.keepsAll(health, listOf(sample(50, HeartRateSource.WATCH_RETRY))))
            assertFalse(WatchSampleMerge.keepsAll(health, listOf(sample(52, HeartRateSource.WATCH_RETRY))))
            assertFalse(WatchSampleMerge.keepsAll(health, listOf(sample(50, HeartRateSource.HEALTH_CONNECT, bpm = 99))))
            val live = listOf(sample(50, HeartRateSource.WATCH_LIVE))
            assertFalse(WatchSampleMerge.keepsAll(live, listOf(sample(50, HeartRateSource.WATCH_RETRY))))
        }

        @Test
        fun `동기화 병합은 워치 값과 1초 안에 겹치는 Health Connect 표본을 뺀다`() {
            val server = listOf(sample(50, HeartRateSource.HEALTH_CONNECT), sample(200, HeartRateSource.HEALTH_CONNECT))
            val local = listOf(sample(50, HeartRateSource.WATCH_RETRY))

            val merged = WatchSampleMerge.union(server, local)

            assertEquals(listOf(HeartRateSource.WATCH_RETRY, HeartRateSource.HEALTH_CONNECT), merged.map { it.source })
            assertTrue(WatchSampleMerge.keepsAll(server, merged))
            assertEquals(merged, WatchSampleMerge.union(local, server))
        }

        @Test
        fun `sameSamples는 seq만 다른 목록을 같게 본다`() {
            val samples = live(0, 100)

            assertTrue(WatchSampleMerge.sameSamples(samples, samples.map { it.copy(seq = it.seq + 5) }))
            assertFalse(WatchSampleMerge.sameSamples(samples, samples.drop(1)))
        }

        @Test
        fun `워치 재전송은 공백을 채우고 이미 있는 시각 근처 값은 넣지 않는다`() {
            val merged = WatchSampleMerge.addWatchRetry(live(0, 5, 100), listOf(reading(5), reading(30), reading(60)))

            assertEquals(listOf(0L, 5L, 30L, 60L, 100L), merged.map { it.at.epochSecond - start.epochSecond })
            assertEquals(HeartRateSource.WATCH_RETRY, merged.single { it.at == at(30) }.source)
            assertEquals(HeartRateSource.WATCH_LIVE, merged.single { it.at == at(5) }.source)
        }

        @Test
        fun `Health Connect는 워치 값이 있는 구간을 건드리지 않고 공백에만 넣는다`() {
            val existing = live(0, 5, 100, 105)
            val merged =
                WatchSampleMerge.addHealthConnect(existing, listOf(reading(3), reading(50), reading(104), reading(300)), start, end)

            val added = merged.filter { it.source == HeartRateSource.HEALTH_CONNECT }
            assertEquals(listOf(at(50), at(300)), added.map { it.at })
        }

        @Test
        fun `기존 표본은 값·출처·신뢰 여부를 그대로 두고 seq만 시각 순으로 다시 매긴다`() {
            val existing = live(0, 100)
            val merged = WatchSampleMerge.addHealthConnect(existing, listOf(reading(50)), start, end)

            assertEquals(listOf(0, 1, 2), merged.map { it.seq })
            assertTrue(WatchSampleMerge.keepsAll(existing, merged))
        }

        @Test
        fun `범위 밖 Health Connect 심박도 지우지 않고 신뢰 못 함으로 넣는다`() {
            val merged = WatchSampleMerge.addHealthConnect(emptyList(), listOf(reading(50, bpm = 250)), start, end)

            assertFalse(merged.single().trusted)
        }

        @Test
        fun `기록 시간 밖 Health Connect 값은 넣지 않는다`() {
            val merged = WatchSampleMerge.addHealthConnect(emptyList(), listOf(reading(-5), reading(700)), start, end)

            assertTrue(merged.isEmpty())
        }

        @Test
        fun `기존 표본을 빼거나 바꾸면 더하기만 한 변경이 아니다`() {
            val existing = live(0, 100)

            assertFalse(WatchSampleMerge.keepsAll(existing, existing.drop(1)))
            assertFalse(WatchSampleMerge.keepsAll(existing, existing.map { it.copy(bpm = 99) }))
        }

        @Test
        fun `케이던스 공백은 다른 출처로 채우지 않는다`() {
            // 보충은 심박만 다룬다. 케이던스 출처는 워치뿐이고 Health Connect·phone 센서로 채우지 않는다(FR-018).
            assertEquals(setOf(HeartRateSource.WATCH_RETRY, HeartRateSource.HEALTH_CONNECT), WatchSampleMerge.BACKFILL_SOURCES)
        }
    }
}
