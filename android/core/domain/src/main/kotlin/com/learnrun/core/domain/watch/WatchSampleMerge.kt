package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import java.time.Duration
import java.time.Instant

/** 보충에 쓰는 심박 한 값. 워치 재전송은 phone 시각으로 보정한 뒤, Health Connect는 기록 시각 그대로 넣는다. */
data class HeartRateReading(
    val at: Instant,
    val bpm: Int,
    val sensorTrusted: Boolean = true,
)

/** 심박이 10초 넘게 비어 있는 구간(013 data-model 9절). */
data class HeartRateGap(
    val from: Instant,
    val to: Instant,
)

/**
 * 종료 기록의 심박 보충 규칙(013 US3, FR-015~020).
 *
 * - 우선순위는 워치(실시간·재전송) > Health Connect다. Health Connect 값은 10초 넘게 빈 구간에만 넣는다.
 * - 이미 있는 값과 1초 안에 겹치는 값은 넣지 않는다. 단, 워치 재전송은 1초 안의 Health Connect 값을 대체한다(FR-020).
 *   기존 표본은 값·출처·신뢰 여부를 바꾸지 않고 seq만 시각 순으로 다시 매긴다.
 *   001 심박 보충 묶음은 기존 표본을 두고 더하기만 하는 변경을 받는다([keepsAll]). 워치 값이 대체한 Health Connect 표본만 빠질 수 있다.
 * - 0 이하 심박은 측정 실패로 제외하고 양수 범위 밖 값은 신뢰 못 함으로 넣는다. 기록 시간 밖 값은 넣지 않는다. 케이던스는 [WatchCadenceMerge]가 따로 보충한다.
 */
object WatchSampleMerge {
    /** 보충으로 넣을 수 있는 출처. 실시간 값(WATCH_LIVE)은 006이 달리는 중에 넣는다. */
    val BACKFILL_SOURCES: Set<HeartRateSource> = setOf(HeartRateSource.WATCH_RETRY, HeartRateSource.HEALTH_CONNECT)

    private val WATCH_SOURCES: Set<HeartRateSource> = setOf(HeartRateSource.WATCH_LIVE, HeartRateSource.WATCH_RETRY)
    private val GAP: Duration = Duration.ofNanos(HeartRatePolicy.SPARSE_GAP_NANOS)
    private val SAME_TIME: Duration = Duration.ofSeconds(1)

    /** 재연결 뒤 받은 packet 중 아직 받지 않은 것만 seq 순으로 남긴다. [runId]가 있으면 다른 run의 packet도 버린다. */
    fun unseenPackets(
        packets: List<WatchLivePacket>,
        received: Set<Long>,
        runId: RunId? = null,
    ): List<WatchLivePacket> {
        val seen = received.toMutableSet()
        return packets
            .filter { runId == null || it.runId == runId }
            .sortedBy { it.seq }
            .filter { seen.add(it.seq) }
    }

    /** 기록 시작부터 끝까지 심박이 10초 넘게 빈 구간. 처음과 끝도 본다. */
    fun gaps(
        samples: List<HeartRateSample>,
        startedAt: Instant,
        endedAt: Instant,
    ): List<HeartRateGap> {
        val points = listOf(startedAt) + samples.map { it.at }.filter { it in startedAt..endedAt }.sorted() + listOf(endedAt)
        return points
            .zipWithNext()
            .filter { (from, to) -> Duration.between(from, to) > GAP }
            .map { (from, to) -> HeartRateGap(from, to) }
    }

    /** 끊긴 동안 워치가 보관했다 보낸 값. 워치 값과 겹치지 않으면 어디든 넣고, 1초 안의 Health Connect 값은 대체한다. */
    fun addWatchRetry(
        existing: List<HeartRateSample>,
        readings: List<HeartRateReading>,
    ): List<HeartRateSample> = add(existing, readings, HeartRateSource.WATCH_RETRY) { true }

    /** Health Connect 값은 기록 시간 안의 공백에만 넣는다. 워치 값이 있는 구간은 건드리지 않는다. */
    fun addHealthConnect(
        existing: List<HeartRateSample>,
        readings: List<HeartRateReading>,
        startedAt: Instant,
        endedAt: Instant,
    ): List<HeartRateSample> {
        val gaps = gaps(existing, startedAt, endedAt)
        return add(existing, readings, HeartRateSource.HEALTH_CONNECT) { at -> gaps.any { at > it.from && at < it.to } }
    }

    /**
     * 두 기기의 표본별 최대 개수를 보존한다. 서버에 같은 표본이 여러 개 있어도 삭제하지 않는다.
     * 워치 값과 1초 안에 겹치는 Health Connect 표본만 뺀다(FR-020).
     */
    fun union(
        first: List<HeartRateSample>,
        second: List<HeartRateSample>,
    ): List<HeartRateSample> {
        val remaining = counts(first)
        val added =
            second.filter { sample ->
                val count = remaining[sample.identity()] ?: 0
                if (count > 0) remaining[sample.identity()] = count - 1
                count == 0
            }
        return renumber(dropReplaced(first + added))
    }

    /**
     * [merged]가 [existing]의 표본을 모두 같은 값으로 갖고 있는지. seq는 다시 매길 수 있어 보지 않는다.
     * Health Connect 표본은 [merged]에 1초 안의 워치 값이 있으면 빠져도 된다.
     */
    fun keepsAll(
        existing: List<HeartRateSample>,
        merged: List<HeartRateSample>,
    ): Boolean {
        val remaining = counts(merged)
        val watchTimes = merged.filter { it.source in WATCH_SOURCES }.map { it.at }
        return existing.all { sample ->
            val count = remaining[sample.identity()] ?: 0
            if (count > 0) {
                remaining[sample.identity()] = count - 1
                true
            } else {
                sample.source == HeartRateSource.HEALTH_CONNECT && watchTimes.any { near(it, sample.at) }
            }
        }
    }

    /** [at]와 1초 안에 겹치는 표본이 있는지. 그 시각의 값은 이미 기록에 있어 보충으로 더하지 않는다. */
    fun hasSampleNear(
        samples: List<HeartRateSample>,
        at: Instant,
    ): Boolean = samples.any { near(it.at, at) }

    /** 두 목록이 seq만 빼고 같은 표본을 같은 개수로 갖는지. 저장할 새 표본이 있는지 볼 때 쓴다. */
    fun sameSamples(
        first: List<HeartRateSample>,
        second: List<HeartRateSample>,
    ): Boolean = first.size == second.size && counts(first) == counts(second)

    private fun add(
        existing: List<HeartRateSample>,
        readings: List<HeartRateReading>,
        source: HeartRateSource,
        accept: (Instant) -> Boolean,
    ): List<HeartRateSample> {
        val kept = existing.toMutableList()
        readings.sortedBy { it.at }.forEach { reading ->
            if (reading.bpm <= 0 || !accept(reading.at)) return@forEach
            val overlapping = kept.filter { near(it.at, reading.at) }
            val replaces = source in WATCH_SOURCES && overlapping.all { it.source == HeartRateSource.HEALTH_CONNECT }
            if (overlapping.isEmpty() || replaces) {
                kept.removeAll(overlapping)
                kept +=
                    HeartRateSample(
                        seq = 0,
                        at = reading.at,
                        bpm = reading.bpm,
                        trusted = HeartRatePolicy.isTrusted(reading.bpm, reading.sensorTrusted),
                        source = source,
                    )
            }
        }
        return renumber(kept)
    }

    private fun dropReplaced(samples: List<HeartRateSample>): List<HeartRateSample> {
        val watchTimes = samples.filter { it.source in WATCH_SOURCES }.map { it.at }
        return samples.filterNot { sample ->
            sample.source == HeartRateSource.HEALTH_CONNECT && watchTimes.any { near(it, sample.at) }
        }
    }

    private fun renumber(samples: List<HeartRateSample>): List<HeartRateSample> =
        samples.sortedWith(compareBy({ it.at }, { it.seq })).mapIndexed { index, sample -> sample.copy(seq = index) }

    private fun counts(samples: List<HeartRateSample>): MutableMap<List<Any>, Int> =
        samples.groupingBy { it.identity() }.eachCount().toMutableMap()

    private fun near(
        first: Instant,
        second: Instant,
    ): Boolean = Duration.between(first, second).abs() < SAME_TIME

    private fun HeartRateSample.identity() = listOf(at, bpm, trusted, source)
}
