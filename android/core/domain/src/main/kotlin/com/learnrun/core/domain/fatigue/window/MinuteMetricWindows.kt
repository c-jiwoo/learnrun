package com.learnrun.core.domain.fatigue.window

import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.HeartRateReading
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.fatigue.MinuteMetric
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.report.MinutePace
import com.learnrun.core.domain.report.MinutePaceSeries
import java.time.Instant

/**
 * 5초 프레임으로 1분 창 지표를 만든다(research 2절). 창 경계와 페이스는 009 [MinutePaceSeries]가 정하고, 008은 그 창에
 * 같은 출처 케이던스 평균과 심박 평균만 붙인다.
 *
 * - 프레임마다 경로 점 하나를 만들어 넘긴다. 점 사이 거리는 프레임의 `routeDeltaMeters`, GAP 거리는 `gapDistanceMeters`다.
 * - PAUSED·STOPPED_EXCLUDED 프레임은 일시정지·멈춤 구간, SIGNAL_LOST 프레임은 끊김 구간으로 넘긴다. 앞 둘은 시계를 멈추고 뒤는 창을 끊는다.
 * - 끝난 창만 한 번씩 내보낸다. `dropped` 프레임이 든 창과 GAP이 없는 프레임이 든 창의 GAP 페이스는 판정에 쓰지 않는다.
 * - 내보낸 창은 최근 [retainMs](이동 시간)만 [recent]에 남긴다.
 * - 프레임은 [PaceSpikeFilter]로 30초 이하 급변을 지운 뒤 창에 넣는다. 그래서 창이 30초 늦게 끝난다.
 */
class MinuteMetricWindows(
    private val retainMs: Long = DEFAULT_RETAIN_MS,
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) {
    // 아직 끝나지 않은 창의 프레임. 첫 프레임은 앞 창이 끝난 지점(경로 시작점)이다.
    private val pending = mutableListOf<LiveRunFrame>()
    private val windows = ArrayDeque<MinuteMetric>()
    private val spikes = PaceSpikeFilter()
    private val heartRates = sortedMapOf<Instant, HeartRateReading>()

    /** 내보낸 창 중 최근 [retainMs] 안의 것. 이동 시간 순서다. */
    val recent: List<MinuteMetric> get() = windows.toList()

    /** 프레임을 하나 넣는다. 이번에 끝난 창(dropped 창 제외)을 돌려준다. */
    fun add(frame: LiveRunFrame): List<MinuteMetric> {
        // 페이스 필터가 30초 대기하는 동안 들어온 표본을 측정 시각으로 배정한다.
        // 다음 분에 도착해도 원래 측정한 분에 넣으며, 최근 2분만 보관한다.
        frame.heartRate
            .filter { !it.at.isAfter(frame.at) && !it.at.isBefore(frame.at.minusSeconds(30)) }
            .forEach { heartRates.putIfAbsent(it.at, it) }
        heartRates.keys.removeAll { it.isBefore(frame.at.minusSeconds(120)) }
        return spikes.add(frame).flatMap { addFiltered(it) }
    }

    /** 달리기가 끝날 때 남은 프레임과 짧은 창까지 내보낸다. */
    fun flush(): List<MinuteMetric> {
        val windows = spikes.flush().flatMap { addFiltered(it) }
        if (pending.size < 2) return windows
        return windows + emit(build())
    }

    private fun addFiltered(frame: LiveRunFrame): List<MinuteMetric> {
        // 출발 직후 첫 프레임이면 이동 시간 0 지점을 시작점으로 둔다. 창 경계가 이동 시간 1분 단위에 맞는다.
        // 첫 5초에 쉰 초가 있으면 이 시각이 실제 출발보다 늦지만, 그 프레임은 PAUSED라 시작점과의 사이를 009가 통째로 건너뛰므로 결과는 같다.
        if (pending.isEmpty() && frame.movingMs in 1..ORIGIN_MAX_MS) {
            pending +=
                frame.copy(
                    at = frame.at.minusMillis(frame.movingMs),
                    movingMs = 0,
                    routeDeltaMeters = 0.0,
                    cadence = emptyList(),
                    heartRate = emptyList(),
                )
        }
        pending += frame
        if (pending.size < 2) return emptyList()
        val built = build()
        // 마지막 창은 1분을 채웠을 때만 끝난 것으로 본다. 그 앞 창은 끊김으로 이미 끝났다.
        val finished = if (built.lastOrNull()?.movingMs == MinutePaceSeries.WINDOW_MS) built else built.dropLast(1)
        return emit(finished)
    }

    private fun build(): List<MinutePace> {
        // 첫 프레임은 시작점이라 그 거리는 앞 창 몫이다.
        var distance = 0.0
        val route =
            pending.mapIndexed { seq, frame ->
                if (seq > 0) distance += frame.routeDeltaMeters
                RoutePoint(seq, frame.at, BASE_LATITUDE + distance / METERS_PER_DEGREE, BASE_LONGITUDE, null, 0.0)
            }
        val gapDistances = pending.drop(1).map { it.gapDistanceMeters }
        return MinutePaceSeries.build(route, pausesOf(), segmentsOf(), gapDistances)
    }

    private fun emit(finished: List<MinutePace>): List<MinuteMetric> {
        if (finished.isEmpty()) return emptyList()
        val metrics = finished.mapNotNull { metricOf(it) }
        // 끝난 마지막 창의 끝 프레임부터 다음 창을 센다.
        val end = finished.last().endAt
        val keepFrom = pending.indexOfLast { !it.at.isAfter(end) }.coerceAtLeast(0)
        repeat(keepFrom) { pending.removeAt(0) }
        windows.addAll(metrics)
        val latest = windows.lastOrNull()?.endMovingMs ?: 0
        while (windows.isNotEmpty() && windows.first().endMovingMs < latest - retainMs) windows.removeFirst()
        return metrics
    }

    private fun metricOf(window: MinutePace): MinuteMetric? {
        val inside = pending.filter { it.at.isAfter(window.startAt) && !it.at.isAfter(window.endAt) }
        if (inside.isEmpty() || inside.any { it.dropped }) return null
        val first = pending.lastOrNull { !it.at.isAfter(window.startAt) } ?: inside.first()
        val cadence = inside.flatMap { it.cadence }
        val heartRate =
            heartRates.values.filter { reading ->
                reading.at.isAfter(window.startAt) && !reading.at.isAfter(window.endAt) &&
                    pending.zipWithNext().any { (previous, frame) ->
                        frame.state == FrameState.RUNNING && reading.at.isAfter(previous.at) && !reading.at.isAfter(frame.at)
                    }
            }
        val trusted = heartRate.filter { it.trusted }
        val boundaries = listOf(window.startAt) + trusted.map { it.at } + window.endAt
        val gapMs = boundaries.zipWithNext { a, b -> b.toEpochMilli() - a.toEpochMilli() }.maxOrNull() ?: 0L
        // 1Hz 입력도 5초 간격으로 비교한다. 중간 샘플을 중복해서 급변으로 세지 않는다.
        val fiveSecond = trusted.groupBy { it.at.epochSecond / 5 }.values.map { it.last() }
        val jumps =
            fiveSecond.zipWithNext().count { (a, b) ->
                b.at.epochSecond - a.at.epochSecond == 5L && kotlin.math.abs(b.bpm - a.bpm) >= rules.hrIrregularJumpBpm
            }
        val rawBoundaries = listOf(window.startAt) + heartRate.map { it.at } + window.endAt
        val rawGapMs = rawBoundaries.zipWithNext { a, b -> b.toEpochMilli() - a.toEpochMilli() }.maxOrNull() ?: 0L
        val poorQuality = heartRate.isNotEmpty() && heartRate.count { !it.trusted }.toDouble() / heartRate.size >= rules.hrUntrustedShare
        val safetyTrigger = jumps >= rules.hrIrregularJumpCount || poorQuality
        val irregular = heartRate.size >= rules.hrMinSamplesPerMinute && rawGapMs < rules.hrGapMs && safetyTrigger
        val rawPace = if (window.distanceMeters > 0) window.movingMs / window.distanceMeters else null
        val gapComplete = inside.filter { it.state == FrameState.RUNNING }.all { it.gapDistanceMeters != null }
        return MinuteMetric(
            startMovingMs = first.movingMs,
            endMovingMs = inside.last().movingMs,
            startedAt = window.startAt,
            endedAt = window.endAt,
            paceSecPerKm = rawPace,
            gapPaceSecPerKm = if (gapComplete) window.paceSecPerKm else null,
            cadenceSpm = cadence.takeIf { it.isNotEmpty() }?.map { it.spm }?.average(),
            heartRateBpm = trusted.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average(),
            heartRateSampleCount = trusted.size,
            heartRateGapMs = gapMs,
            heartRateIrregular = irregular,
        )
    }

    // 프레임 하나는 (앞 프레임 시각, 이 프레임 시각]을 나타낸다. 같은 상태가 이어지면 한 구간으로 합친다.
    private fun rangesOf(state: FrameState): List<Pair<Instant, Instant>> {
        val ranges = mutableListOf<Pair<Instant, Instant>>()
        for (i in 1 until pending.size) {
            if (pending[i].state != state) continue
            val from = pending[i - 1].at
            val to = pending[i].at
            val last = ranges.lastOrNull()
            if (last != null && last.second == from) ranges[ranges.lastIndex] = last.first to to else ranges += from to to
        }
        return ranges
    }

    private fun pausesOf(): List<Pause> = rangesOf(FrameState.PAUSED).map { (from, to) -> Pause(from, to, PauseKind.MANUAL) }

    private fun segmentsOf(): List<TrackSegment> {
        val stopped = rangesOf(FrameState.STOPPED_EXCLUDED).map { TrackSegmentKind.STOPPED_EXCLUDED to it }
        val lost = rangesOf(FrameState.SIGNAL_LOST).map { TrackSegmentKind.SIGNAL_LOST to it }
        return (stopped + lost)
            .sortedBy { it.second.first }
            .mapIndexed { seq, (kind, range) -> TrackSegment(seq, kind, range.first, range.second, null, null, announced = false) }
    }

    companion object {
        const val DEFAULT_RETAIN_MS = 10 * 60_000L

        // 첫 프레임 이동 시간이 이보다 길면(복구 뒤 재생 등) 시작점을 만들지 않는다.
        private const val ORIGIN_MAX_MS = 10_000L

        // 프레임 거리를 위경도로 옮길 때 쓰는 북쪽 직선. 거리 계산(Geo, 지구 반지름 6,371km)과 같은 1도 길이다.
        private const val BASE_LATITUDE = 0.0
        private const val BASE_LONGITUDE = 0.0
        private const val METERS_PER_DEGREE = 6_371_000.0 * Math.PI / 180
    }
}
