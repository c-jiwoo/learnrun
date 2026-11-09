package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration
import java.time.Instant

/** 이동 시간이 고정 시간에 처음 닿을 때의 실측 거리. 총 거리나 평균 페이스로 대체하지 않는다. */
data class FixedTimeDistanceRecord(
    val fixedDurationMs: Long,
    val distanceMeters: Double,
    val reachedAt: Instant,
) {
    fun toMeasurement(
        runId: Id,
        calculatedAt: Instant,
        ruleVersion: String,
    ) = FixedTimeDistanceMeasurement(runId, fixedDurationMs, distanceMeters, reachedAt, calculatedAt, ruleVersion)
}

/**
 * 006 위치 필터의 누적 거리를 사용하고, 점 사이 시간·거리는 선형 보간한다(FR-042).
 * 시간 규칙은 [TargetDistanceMeasurer]와 같다.
 * - 이동 시간은 일시정지·`STOPPED_EXCLUDED`·`APP_GAP`을 뺀 시간이다. 신호 불량(`SIGNAL_LOST`)은 이동 시간에 들어간다.
 * - 신호 불량·앱 공백 뒤에는 필터를 다시 시작한다. 공백 뒤 첫 채택 점은 거리 0인 새 기준점이라 공백 사이 거리를 메우지 않는다.
 * - 채택하지 않은 점은 건너뛰고, 앞뒤 채택 점 사이 거리를 시간 비율로 나눈다. 거부가 10초를 넘으면 필터가 신호 불량으로 본다.
 * 경로별 동작은 FixedTimeDistanceMeasurerTest가 두 측정기 결과를 대조해 고정한다.
 */
class FixedTimeDistanceMeasurer(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    fun measure(
        startedAt: Instant,
        routePoints: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        fixedDurationMs: Long,
    ): FixedTimeDistanceRecord? {
        if (fixedDurationMs <= 0) return null
        val points = routePoints.sortedBy { it.seq }
        if (points.isEmpty()) return null
        // 경로가 수만 점이어도 점마다 경계를 다시 만들지 않게, 제외 구간은 한 번 정렬·병합하고 끊김 시각도 정렬해 둔다.
        // from·previousAt은 줄어들지 않으므로 두 목록 모두 앞으로만 가는 포인터로 훑는다.
        val excluded =
            merge(
                pauses.map { Span(it.startedAt, it.endedAt) } +
                    segments.filter { it.kind in EXCLUDED }.map { Span(it.startedAt, it.endedAt) },
            )
        val breaks = segments.filter { it.kind in BREAKS }.map { it.startedAt }.sorted()
        var breakIndex = 0
        var excludedIndex = 0
        val filter = LocationFilter(config)
        var previousAt = startedAt
        var countedAt: Instant? = null
        var movingMs = 0L
        var distance = 0.0
        for (point in points) {
            if (point.at.isBefore(startedAt)) continue
            while (breakIndex < breaks.size && breaks[breakIndex].isBefore(previousAt)) breakIndex++
            if (breakIndex < breaks.size && breaks[breakIndex].isBefore(point.at)) {
                filter.reset()
                countedAt = null
            }
            val outcome =
                filter.accept(
                    LocationFix(
                        Duration.between(startedAt, point.at).toNanos(),
                        point.latitude,
                        point.longitude,
                        point.altitudeMeters,
                        point.accuracyMeters,
                        null,
                    ),
                )
            // 채택하지 않은 점으로 거리를 보간하지 않는다. 다음 유효 점까지의 시간은 그대로 센다.
            if (!outcome.counted) continue
            val from = countedAt ?: previousAt
            val to = point.at
            val totalMs = Duration.between(from, to).toMillis()
            if (totalMs < 0) continue
            while (excludedIndex < excluded.size && excluded[excludedIndex].end?.isAfter(from) == false) excludedIndex++
            // from~to에서 제외 구간을 뺀 조각을 시간 순서대로 센다. 거리는 이동 시간 비율로 나눈다.
            var a = from
            var index = excludedIndex
            while (a.isBefore(to)) {
                val span = excluded.getOrNull(index)
                if (span != null && !a.isBefore(span.start)) {
                    // 끝이 없는 제외 구간(아직 열린 일시정지 등) 뒤로는 이동 시간이 없다.
                    val spanEnd = span.end ?: return null
                    if (spanEnd.isAfter(to)) {
                        a = to
                    } else {
                        a = spanEnd
                        index++
                    }
                    continue
                }
                val b = if (span != null && span.start.isBefore(to)) span.start else to
                val ms = Duration.between(a, b).toMillis()
                val delta = if (totalMs > 0) outcome.distanceMeters * ms / totalMs else 0.0
                if (movingMs + ms >= fixedDurationMs) {
                    val remaining = fixedDurationMs - movingMs
                    val meters = distance + if (ms > 0) delta * remaining / ms else 0.0
                    return FixedTimeDistanceRecord(fixedDurationMs, meters, a.plusMillis(remaining))
                }
                movingMs += ms
                distance += delta
                a = b
            }
            countedAt = to
            previousAt = to
        }
        return null
    }

    /** [start] 이상 [end] 미만. 끝이 없으면 아직 열린 구간이다. */
    private data class Span(
        val start: Instant,
        val end: Instant?,
    )

    /** 시작 순으로 정렬하고 겹치거나 맞닿은 구간을 합친다. 끝이 없는 구간은 뒤를 모두 덮는다. */
    private fun merge(spans: List<Span>): List<Span> {
        val merged = mutableListOf<Span>()
        for (span in spans.sortedBy { it.start }) {
            val last = merged.lastOrNull()
            val lastEnd = last?.end
            when {
                last == null -> {
                    merged += span
                }

                lastEnd == null -> {
                    Unit
                }

                !span.start.isAfter(lastEnd) -> {
                    merged[merged.lastIndex] =
                        last.copy(end = span.end?.let { maxOf(it, lastEnd) })
                }

                else -> {
                    merged += span
                }
            }
        }
        return merged
    }

    private companion object {
        val EXCLUDED = setOf(TrackSegmentKind.STOPPED_EXCLUDED, TrackSegmentKind.APP_GAP)
        val BREAKS = setOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.APP_GAP)
    }
}
