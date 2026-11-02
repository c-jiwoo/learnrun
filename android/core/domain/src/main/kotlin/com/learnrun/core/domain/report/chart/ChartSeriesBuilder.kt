package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.RouteTimeline
import com.learnrun.core.domain.report.gap.FinalGapResolver
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 001 기록으로 지표 그래프 데이터를 만든다(FR-022~FR-027, data-model 2절, research 4절).
 *
 * - PACE·GAP: 경로 점마다 직전 `paceSmoothingMs` 동안의 이동 시간 ÷ 거리(GAP은 006 `GapCalculator`의 점 사이 GAP 거리).
 *   일시정지 중인 점은 값이 없고, 끊긴 구간을 넘어 평균하지 않는다.
 * - ELEVATION: DEM 고도 프로필([elevationProfile])만 쓴다. 없으면 고도 그래프는 "없음"이다.
 * - CADENCE: 저장된 케이던스 샘플 그대로.
 * - HEART_RATE: `trusted` 샘플만, 시각은 013이 휴대폰 기준으로 보정해 저장한 값 그대로다. 009는 다시 보정하지 않는다.
 * - 화면 점은 값 없는 구간으로 나눈 조각마다 LTTB로 줄여 지표당 `chartMaxPoints` 이하로 만든다. 커서 값은 원본에서 찾는다.
 * - 띠는 `pauses`·`segments`·[intervals]·[fatigue]의 시각을 그대로 쓴다.
 */
object ChartSeriesBuilder {
    /** 위치·심박·케이던스 샘플 사이가 이보다 길면 값 없는 구간으로 끊는다(research 14절 남은 것 1). */
    const val SAMPLE_GAP_MS = 10_000L

    const val FIRST_KM_METERS = 1_000.0

    fun build(
        run: RunRecord,
        elevationProfile: ElevationProfile? = run.report?.elevationProfile,
        fatigue: List<FatigueSignal> = run.tracking.fatigueSignals,
        intervals: List<Interval>? = run.tracking.intervals,
        rules: ReportRules = ReportRules(),
        trackingConfig: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): ChartData {
        // 인터벌은 구간마다 목표가 달라 전체 목표 페이스 띠를 그리지 않는다.
        val targetPace = if (run.kind == RunKind.INTERVAL) null else run.start.targetPace
        return build(run.tracking, run.startedAt, targetPace, elevationProfile, fatigue, intervals, rules, trackingConfig)
    }

    fun build(
        tracking: Tracking,
        startedAt: Instant,
        targetPace: PaceRange?,
        elevationProfile: ElevationProfile?,
        fatigue: List<FatigueSignal>,
        intervals: List<Interval>?,
        rules: ReportRules = ReportRules(),
        trackingConfig: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): ChartData {
        val validated = ChartRouteValidator.validate(tracking, trackingConfig)
        val timeline = RouteTimeline.of(validated.routePoints, validated.pauses, validated.segments)
        val cadence = tracking.cadenceSamples.sortedBy { it.seq }.map { ChartPoint(it.at, it.spm) }
        val heartRate =
            tracking.heartRateSamples
                ?.sortedBy { it.seq }
                ?.filter { it.trusted }
                ?.map { ChartPoint(it.at, it.bpm.toDouble()) }
        val axis = timeAxis(tracking, startedAt, timeline, cadence, heartRate.orEmpty())

        val positionGaps = positionGaps(validated, timeline, axis.end)
        val series = mutableMapOf<Metric, Series>()

        fun put(
            metric: Metric,
            raw: List<ChartPoint>,
            gaps: List<TimeRange>,
        ) {
            if (raw.isNotEmpty()) series[metric] = Series(metric, downsample(raw, gaps, rules.chartMaxPoints), raw, gaps)
        }

        put(Metric.PACE, smoothedPace(timeline, rules.paceSmoothingMs) { pair -> timeline.distanceMeters(pair) }, positionGaps)

        val pointGap = FinalGapResolver.resolve(validated, elevationProfile, trackingConfig).pointGapDistances
        if (pointGap != null) {
            val gapPace =
                smoothedPace(timeline, rules.paceSmoothingMs) { pair ->
                    val span = timeline.endMs(pair) - timeline.startMs(pair)
                    // 멈춘 구간에 걸친 점 사이는 1분 창처럼 이동 시간 비율만큼만 센다.
                    pointGap[pair]?.let { it * timeline.movingMs(pair) / span } ?: timeline.distanceMeters(pair)
                }
            put(Metric.GAP, gapPace, positionGaps)
        }

        put(Metric.CADENCE, cadence, sampleGaps(cadence))
        if (elevationProfile != null) put(Metric.ELEVATION, elevation(timeline, elevationProfile, positionGaps), positionGaps)
        if (heartRate != null) put(Metric.HEART_RATE, heartRate, sampleGaps(heartRate))

        return ChartData(
            series = Metric.entries.mapNotNull { metric -> series[metric]?.let { metric to it } }.toMap(),
            bands = bands(tracking, timeline, axis, targetPace, fatigue, intervals),
            timeAxis = axis,
        )
    }

    // 출발 ~ 종료. 워치만 기록처럼 샘플이 출발 시각보다 앞서면 그 시각부터다.
    private fun timeAxis(
        tracking: Tracking,
        startedAt: Instant,
        timeline: RouteTimeline,
        cadence: List<ChartPoint>,
        heartRate: List<ChartPoint>,
    ): TimeRange {
        val firsts = listOfNotNull(timeline.points.firstOrNull()?.at, cadence.firstOrNull()?.at, heartRate.firstOrNull()?.at)
        val lasts = listOfNotNull(timeline.points.lastOrNull()?.at, cadence.lastOrNull()?.at, heartRate.lastOrNull()?.at)
        val start = (firsts + startedAt).min()
        val end = tracking.endedAt ?: lasts.maxOrNull() ?: start
        return TimeRange(start, maxOf(start, end))
    }

    // 위치 기반 지표(PACE·GAP·ELEVATION)의 값 없는 구간: 일시정지, SIGNAL_LOST·APP_GAP·STOPPED_EXCLUDED, 위치를 오래 못 받은 점 사이.
    private fun positionGaps(
        tracking: Tracking,
        timeline: RouteTimeline,
        openEnd: Instant,
    ): List<TimeRange> {
        val pauses = tracking.pauses.map { TimeRange(it.startedAt, it.endedAt ?: openEnd) }
        val segments =
            tracking.segments
                .filter { it.kind in POSITION_GAP_SEGMENTS }
                .map { TimeRange(it.startedAt, it.endedAt ?: openEnd) }
        val unobserved =
            (0 until timeline.pairCount)
                .filter { isLongUnobserved(timeline, it) }
                .map { TimeRange(timeline.points[it].at, timeline.points[it + 1].at) }
        return merge(pauses + segments + unobserved)
    }

    private val POSITION_GAP_SEGMENTS =
        setOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.APP_GAP, TrackSegmentKind.STOPPED_EXCLUDED)

    private fun isLongUnobserved(
        timeline: RouteTimeline,
        pair: Int,
    ): Boolean = !timeline.isCut(pair) && timeline.movingMs(pair) > SAMPLE_GAP_MS

    private fun sampleGaps(points: List<ChartPoint>): List<TimeRange> =
        points
            .zipWithNext()
            .filter { (a, b) ->
                b.at.toEpochMilli() - a.at.toEpochMilli() > SAMPLE_GAP_MS
            }.map { (a, b) -> TimeRange(a.at, b.at) }

    private fun merge(ranges: List<TimeRange>): List<TimeRange> {
        val merged = mutableListOf<TimeRange>()
        ranges.filter { it.end > it.start }.sortedBy { it.start }.forEach { range ->
            val last = merged.lastOrNull()
            if (last != null && range.start < last.end) {
                merged[merged.lastIndex] = TimeRange(last.start, maxOf(last.end, range.end))
            } else {
                merged += range
            }
        }
        return merged
    }

    /**
     * 점 사이 i가 끝나는 점(i+1) 시각에 직전 [windowMs] 안에서 끝난 점 사이들의 이동 시간 ÷ [distanceOf] 거리(초/km).
     * 끊긴 점 사이와 위치를 오래 못 받은 점 사이에서 창을 새로 시작하고, 이동 시간이 0인 점 사이(일시정지)에는 값을 만들지 않는다.
     */
    private fun smoothedPace(
        timeline: RouteTimeline,
        windowMs: Long,
        distanceOf: (Int) -> Double,
    ): List<ChartPoint> {
        val result = mutableListOf<ChartPoint>()
        var first = 0
        for (pair in 0 until timeline.pairCount) {
            if (timeline.isCut(pair) || isLongUnobserved(timeline, pair)) {
                first = pair + 1
                continue
            }
            if (timeline.movingMs(pair) <= 0) continue
            val end = timeline.endMs(pair)
            while (first < pair && timeline.endMs(first) <= end - windowMs) first += 1
            var moving = 0L
            var distance = 0.0
            for (i in first..pair) {
                val ms = timeline.movingMs(i)
                if (ms <= 0) continue
                moving += ms
                distance += distanceOf(i)
            }
            if (distance > 0) result += ChartPoint(timeline.points[pair + 1].at, moving / distance)
        }
        return result
    }

    // 경로 점마다 누적 거리의 DEM 고도. 값 없는 구간 안의 점과 바다(null)는 뺀다.
    private fun elevation(
        timeline: RouteTimeline,
        profile: ElevationProfile,
        gaps: List<TimeRange>,
    ): List<ChartPoint> {
        val distances = timeline.cumulativeDistances()
        return timeline.points.indices.mapNotNull { index ->
            val at = timeline.points[index].at
            if (gaps.covers(at)) return@mapNotNull null
            FinalGapResolver.demAltitudeAt(profile, distances[index])?.let { ChartPoint(at, it) }
        }
    }

    private fun bands(
        tracking: Tracking,
        timeline: RouteTimeline,
        axis: TimeRange,
        targetPace: PaceRange?,
        fatigue: List<FatigueSignal>,
        intervals: List<Interval>?,
    ): List<Band> {
        val bands = mutableListOf<Band>()
        targetPace?.let { bands += Band(BandKind.TARGET_RANGE, axis.start, axis.end, ValueRange(it.fastSecPerKm, it.slowSecPerKm)) }
        firstKmAt(timeline)?.let { bands += Band(BandKind.FIRST_KM, axis.start, it) }
        fatigue
            .filter { it.kind == FatigueSignalKind.FATIGUE }
            .minByOrNull { it.startedAt }
            ?.let { bands += Band(BandKind.AFTER_FATIGUE, it.startedAt, axis.end) }
        tracking.segments.filter { it.kind == TrackSegmentKind.HEADWIND }.forEach {
            bands += Band(BandKind.HEADWIND, it.startedAt, it.endedAt ?: axis.end)
        }
        tracking.pauses.forEach { bands += Band(BandKind.PAUSE, it.startedAt, it.endedAt ?: axis.end) }
        tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }.forEach {
            bands += Band(BandKind.PAUSE, it.startedAt, it.endedAt ?: axis.end)
        }
        intervals.orEmpty().forEach { interval ->
            val kind =
                when (interval.kind) {
                    IntervalKind.FAST -> BandKind.FAST
                    IntervalKind.RECOVERY -> BandKind.RECOVERY
                    else -> null
                }
            val start = interval.startedAt
            if (kind != null && start != null) bands += Band(kind, start, interval.endedAt ?: axis.end)
        }
        return bands.sortedBy { it.start }
    }

    // 누적 거리가 1km에 닿은 시각. 그 점 사이 안에서는 시각에 비례해 나눈다. 1km를 못 채우면 null.
    private fun firstKmAt(timeline: RouteTimeline): Instant? {
        val distances = timeline.cumulativeDistances()
        val index = distances.indexOfFirst { it >= FIRST_KM_METERS }
        if (index <= 0) return null
        val from = distances[index - 1]
        val ratio = (FIRST_KM_METERS - from) / (distances[index] - from)
        val startMs = timeline.startMs(index - 1)
        return Instant.ofEpochMilli(startMs + ((timeline.endMs(index - 1) - startMs) * ratio).roundToLong())
    }

    /** 값 없는 구간으로 나눈 조각마다 점 수에 비례해 LTTB로 줄인다. 합계는 [maxPoints] 이하다. */
    internal fun downsample(
        raw: List<ChartPoint>,
        gaps: List<TimeRange>,
        maxPoints: Int,
    ): List<ChartPoint> {
        if (raw.size <= maxPoints) return raw
        val chunks = mutableListOf<MutableList<ChartPoint>>(mutableListOf(raw.first()))
        raw.zipWithNext().forEach { (a, b) ->
            if (gaps.any { it.start < b.at && it.end > a.at }) chunks += mutableListOf<ChartPoint>()
            chunks.last() += b
        }
        if (chunks.size * 2 > maxPoints) return Lttb.reduce(raw, maxPoints)
        val spare = maxPoints - chunks.size * 2
        return chunks.flatMap { chunk ->
            val budget = minOf(chunk.size, 2 + (spare.toLong() * chunk.size / raw.size).toInt())
            Lttb.reduce(chunk, budget)
        }
    }
}

/** Largest-Triangle-Three-Buckets. 양 끝 점을 남기고 원본 점 중에서만 고른다. */
internal object Lttb {
    fun reduce(
        points: List<ChartPoint>,
        threshold: Int,
    ): List<ChartPoint> {
        if (threshold >= points.size) return points
        if (threshold < 3) return listOf(points.first(), points.last()).take(threshold.coerceAtLeast(0))
        val result = ArrayList<ChartPoint>(threshold)
        val bucketSize = (points.size - 2).toDouble() / (threshold - 2)
        var selected = 0
        result += points[0]
        for (bucket in 0 until threshold - 2) {
            val rangeStart = (bucket * bucketSize).toInt() + 1
            val rangeEnd = ((bucket + 1) * bucketSize).toInt() + 1
            // 다음 버킷 평균.
            val nextStart = rangeEnd
            val nextEnd = minOf(((bucket + 2) * bucketSize).toInt() + 1, points.size)
            var avgX = 0.0
            var avgY = 0.0
            for (i in nextStart until nextEnd) {
                avgX += points[i].at.toEpochMilli()
                avgY += points[i].value
            }
            val count = (nextEnd - nextStart).coerceAtLeast(1)
            avgX /= count
            avgY /= count

            val ax = points[selected].at.toEpochMilli().toDouble()
            val ay = points[selected].value
            var maxArea = -1.0
            var maxIndex = rangeStart
            for (i in rangeStart until rangeEnd) {
                val area = abs((ax - avgX) * (points[i].value - ay) - (ax - points[i].at.toEpochMilli()) * (avgY - ay))
                if (area > maxArea) {
                    maxArea = area
                    maxIndex = i
                }
            }
            result += points[maxIndex]
            selected = maxIndex
        }
        result += points.last()
        return result
    }
}
