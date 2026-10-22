package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration
import java.time.Instant

/** 목표 거리에 처음 닿은 시각과 그때까지의 이동 시간. 001 [TargetDistanceMeasurement]로 옮겨 저장한다. */
data class TargetDistanceRecord(
    val targetDistanceMeters: Double,
    val reachedAt: Instant,
    val movingMs: Long,
) {
    fun toMeasurement(
        runId: Id,
        calculatedAt: Instant,
        ruleVersion: String,
    ) = TargetDistanceMeasurement(runId, targetDistanceMeters, movingMs, reachedAt, calculatedAt, ruleVersion)
}

/**
 * 목표 거리 실측 기록(research 7절). 경로 점을 006 [LocationFilter]에 다시 넣어 006과 같은 규칙으로 거리를 쌓고,
 * 누적 거리가 목표를 처음 넘는 두 점 사이를 시간으로 선형 보간해 [TargetDistanceRecord.reachedAt]을 구한다.
 * 이동 시간은 시작부터 그 시각까지에서 일시정지·`STOPPED_EXCLUDED`·`APP_GAP`을 뺀 값이다(신호 불량은 이동 시간에 들어간다).
 * 목표 거리를 못 채우면 null이다. 측정·기록 도전 모두 같은 방식이고, 종료 처리에서 한 번만 부른다.
 *
 * 006 엔진과 맞춘 점:
 * - 정확도가 나쁜 점은 거리에 쓰지 않는다.
 * - 일시정지 안의 점은 기준점만 옮기고 거리는 더하지 않는다.
 * - 멈춤(`STOPPED_EXCLUDED`) 안에서는 제자리 흔들림을 거리 0으로 본다.
 * - 신호 불량·앱 공백이 시작된 뒤 첫 점은 새 기준점이라 공백 사이 거리를 메우지 않는다.
 */
class TargetDistanceMeasurer(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    fun measure(
        startedAt: Instant,
        routePoints: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        targetDistanceMeters: Double,
    ): TargetDistanceRecord? {
        if (targetDistanceMeters <= 0) return null
        val points = routePoints.sortedBy { it.seq }
        val origin = points.firstOrNull()?.at ?: return null
        val pauseSpans = pauses.map { Span(it.startedAt, it.endedAt) }
        val stopped = segments.spansOf(TrackSegmentKind.STOPPED_EXCLUDED)
        val breaks = segments.filter { it.kind in BREAK_KINDS }.map { it.startedAt }
        val filter = LocationFilter(config)
        var distance = 0.0
        var previous: RoutePoint? = null
        var counted: Pair<Instant, Double>? = null

        for (point in points) {
            val prev = previous
            if (prev != null && breaks.any { !it.isBefore(prev.at) && it.isBefore(point.at) }) filter.reset()
            previous = point
            val outcome = filter.accept(point.toFix(origin), stopped = stopped.any { point.at in it })
            if (!outcome.counted) continue
            if (pauseSpans.any { point.at in it }) {
                // 기준점은 옮겨 갔으니 다음 보간도 이 점부터 시작한다.
                counted = point.at to distance
                continue
            }
            val before = counted
            val after = distance + outcome.distanceMeters
            if (before != null && after >= targetDistanceMeters && outcome.distanceMeters > 0) {
                val (fromAt, fromDistance) = before
                val fraction = (targetDistanceMeters - fromDistance) / (after - fromDistance)
                val spanNanos = Duration.between(fromAt, point.at).toNanos()
                val reachedAt = fromAt.plusNanos((spanNanos * fraction).toLong())
                val excluded = pauseSpans + stopped + segments.spansOf(TrackSegmentKind.APP_GAP)
                val movingMs = Duration.between(startedAt, reachedAt).toMillis() - excluded.unionMs(startedAt, reachedAt)
                return TargetDistanceRecord(targetDistanceMeters, reachedAt, movingMs.coerceAtLeast(0))
            }
            distance = after
            counted = point.at to distance
        }
        return null
    }

    private fun RoutePoint.toFix(origin: Instant) =
        LocationFix(Duration.between(origin, at).toNanos(), latitude, longitude, altitudeMeters, accuracyMeters, null)

    /** [start] 이상 [end] 미만. 끝이 없으면 아직 열린 구간이다. */
    private data class Span(
        val start: Instant,
        val end: Instant?,
    ) {
        operator fun contains(at: Instant): Boolean = !at.isBefore(start) && (end == null || at.isBefore(end))
    }

    private fun List<TrackSegment>.spansOf(kind: TrackSegmentKind) = filter { it.kind == kind }.map { Span(it.startedAt, it.endedAt) }

    /** [from]~[to]와 겹치는 구간들의 합집합 길이. 겹치는 일시정지·멈춤을 두 번 빼지 않는다. */
    private fun List<Span>.unionMs(
        from: Instant,
        to: Instant,
    ): Long {
        val clipped =
            mapNotNull { span ->
                val start = maxOf(span.start, from)
                val end = minOf(span.end ?: to, to)
                if (start.isBefore(end)) start to end else null
            }.sortedBy { it.first }
        var total = 0L
        var coveredUntil = from
        for ((start, end) in clipped) {
            val begin = maxOf(start, coveredUntil)
            if (begin.isBefore(end)) total += Duration.between(begin, end).toMillis()
            coveredUntil = maxOf(coveredUntil, end)
        }
        return total
    }

    private companion object {
        val BREAK_KINDS = setOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.APP_GAP)
    }
}
