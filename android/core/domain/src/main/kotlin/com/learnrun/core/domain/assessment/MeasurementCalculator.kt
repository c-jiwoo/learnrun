package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.SegmentKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 측정이 끝난 run에서 버틴 시간·거리·편한 페이스·유효성·예상 기록을 계산한다(FR-008~010, research R4~R7).
 * 001 [RunRecord]만 입력으로 받는 결정적 함수라 같은 run이면 항상 같은 값이다.
 *
 * - 멈춤은 `STOPPED_EXCLUDED` 구간과 일시정지(Pause)를 함께 본다(FR-006).
 * - 20초 이상 멈춤이 있으면 그 멈춤이 시작된 시각, 20초를 넘는 `APP_GAP`이 있으면 공백이 시작된 시각에서 측정을 자른다.
 * - 20초 미만 멈춤과 20초 이하 `APP_GAP`은 측정을 끊지 않고 그 시간만 버틴 시간에서 뺀다.
 * - 편한 페이스는 1초/km, 자른 지점의 거리는 0.1m 단위로 맞춘다.
 */
object MeasurementCalculator {
    /** 006 실시간 목표 판정도 종료 결과와 같은 제외 구간을 쓴다. 서로 겹치는 멈춤·공백을 두 번 빼지 않는다. */
    fun movingMs(
        startedAt: Instant,
        at: Instant,
        segments: List<TrackSegment>,
        pauses: List<Pause>,
    ): Long = movingSpans(startedAt, Duration.between(startedAt, at).toMillis().coerceAtLeast(0), segments, pauses).sumOf { it.length }

    private fun movingSpans(
        startedAt: Instant,
        endMs: Long,
        segments: List<TrackSegment>,
        pauses: List<Pause>,
    ): List<Span> {
        fun span(
            from: Instant,
            to: Instant?,
        ) = Span(relative(startedAt, from, endMs), relative(startedAt, to ?: startedAt.plusMillis(endMs), endMs))
        val excluded =
            segments
                .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED || it.kind == TrackSegmentKind.APP_GAP }
                .map { span(it.startedAt, it.endedAt) } + pauses.map { span(it.startedAt, it.endedAt) }
        return listOf(Span(0, endMs)).without(excluded)
    }

    fun compute(
        run: RunRecord,
        plan: AssessmentPlan,
    ): MeasurementComputation {
        val tracking = run.tracking
        val endMs = run.endedAt?.let { relative(run.startedAt, it, Long.MAX_VALUE) } ?: tracking.elapsedMs

        fun span(
            from: Instant,
            to: Instant?,
        ) = Span(relative(run.startedAt, from, endMs), relative(run.startedAt, to ?: run.startedAt.plusMillis(endMs), endMs))

        val stops =
            (
                tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }.map { span(it.startedAt, it.endedAt) } +
                    tracking.pauses.map { span(it.startedAt, it.endedAt) }
            ).filter { it.length > 0 }
                .sortedBy { it.from }
        val gaps = tracking.segments.filter { it.kind == TrackSegmentKind.APP_GAP }.map { span(it.startedAt, it.endedAt) }
        val signalLost = tracking.segments.filter { it.kind == TrackSegmentKind.SIGNAL_LOST }.map { span(it.startedAt, it.endedAt) }

        val (cutoffMs, endReason) = cutoff(stops, gaps, endMs, endReasonOf(tracking.trackingEndReason))
        val moving = movingSpans(run.startedAt, cutoffMs, tracking.segments, tracking.pauses)
        val sustainedMs = moving.sumOf { it.length }

        val profile = DistanceProfile(run.startedAt, endMs, tracking.routePoints, tracking.distanceMeters, moving)
        val distance = if (cutoffMs >= endMs) tracking.distanceMeters else round1(profile.at(cutoffMs))
        val pace =
            when (plan.configuration) {
                AssessmentConfiguration.COMFORTABLE -> pace(sustainedMs, distance)
                AssessmentConfiguration.WALK_RUN -> runSegmentPace(plan, moving, profile)
            }

        val longestRun =
            when (plan.configuration) {
                AssessmentConfiguration.COMFORTABLE -> null
                AssessmentConfiguration.WALK_RUN -> longestRunPiece(plan, moving)
            }

        val poorGps = sustainedMs > 0 && poorSignalMs(run, endMs, signalLost, moving) >= sustainedMs * AssessmentRules.POOR_GPS_RATIO
        val invalidReason =
            listOfNotNull(
                InvalidReason.PERMISSION_REVOKED.takeIf { endReason == MeasurementEndReason.PERMISSION_REVOKED },
                InvalidReason.POOR_GPS.takeIf { poorGps },
                InvalidReason.SHORT_MOVING_TIME.takeIf { sustainedMs < AssessmentRules.MIN_MOVING_MS },
                InvalidReason.SHORT_DISTANCE.takeIf { distance < AssessmentRules.MIN_DISTANCE_METERS },
            ).firstOrNull()
        val valid = invalidReason == null
        val target = plan.targetDistanceMeters
        val estimated =
            if (valid && plan.axis == Axis.RECORD && target != null && distance < target && pace != null) {
                ExpectedRecord.of(distance, sustainedMs, target)
            } else {
                null
            }
        return MeasurementComputation(
            sustainedMs = sustainedMs,
            distanceMeters = distance,
            comfortablePaceSecPerKm = pace,
            endReason = endReason,
            valid = valid,
            invalidReason = invalidReason,
            estimatedTargetTimeMs = estimated,
            longestRunMs = longestRun?.length,
            longestRunMeters = longestRun?.let { round1(profile.at(it.to) - profile.at(it.from)) },
        )
    }

    // 먼저 온 20초 이상 멈춤·20초 초과 앱 공백에서 자른다. 기록이 STOP으로 끝났는데 멈춤이 끝에 붙어 있으면 그 멈춤 시작에서 자른다.
    private fun cutoff(
        stops: List<Span>,
        gaps: List<Span>,
        endMs: Long,
        recorded: MeasurementEndReason,
    ): Pair<Long, MeasurementEndReason> {
        val longStop = stops.firstOrNull { it.length >= AssessmentRules.STOP_END_MS }?.let { it.from to MeasurementEndReason.STOP }
        val longGap =
            gaps
                .filter { it.length > AssessmentRules.APP_GAP_CONTINUE_MS }
                .minByOrNull { it.from }
                ?.let { it.from to MeasurementEndReason.APP_EXIT }
        listOfNotNull(longStop, longGap).minByOrNull { it.first }?.let { return it }
        if (recorded == MeasurementEndReason.STOP) {
            stops.lastOrNull { it.to >= endMs }?.let { return it.from to MeasurementEndReason.STOP }
        }
        return endMs to recorded
    }

    private fun endReasonOf(reason: TrackingEndReason?): MeasurementEndReason =
        when (reason) {
            // 일시정지를 오래 두어 끝난 것도 사용자가 멈춘 것으로 본다. 1.2.0 전에는 USER로 저장됐다.
            TrackingEndReason.USER, TrackingEndReason.PAUSE_TIMEOUT, null -> MeasurementEndReason.USER

            TrackingEndReason.GOAL -> MeasurementEndReason.GOAL

            TrackingEndReason.SAFETY_LIMIT -> MeasurementEndReason.SAFETY_LIMIT

            TrackingEndReason.STOP -> MeasurementEndReason.STOP

            TrackingEndReason.APP_EXIT, TrackingEndReason.START_FAILED -> MeasurementEndReason.APP_EXIT

            // 위치 서비스를 끈 것도 위치를 더 받을 수 없어 권한 회수와 같이 본다.
            TrackingEndReason.PERMISSION_REVOKED, TrackingEndReason.LOCATION_OFF -> MeasurementEndReason.PERMISSION_REVOKED
        }

    // 처음 달려요는 달리기 구간에 속한 이동 시간과 거리만 쓴다(research R7).
    private fun runSegmentPace(
        plan: AssessmentPlan,
        moving: List<Span>,
        profile: DistanceProfile,
    ): Double? {
        val runSpans = plan.segments.filter { it.kind == SegmentKind.RUN }.map { Span(it.startMs, it.endMs) }
        val pieces = moving.overlapWith(runSpans)
        val runMs = pieces.sumOf { it.length }
        val runMeters = pieces.sumOf { profile.at(it.to) - profile.at(it.from) }
        return pace(runMs, runMeters)
    }

    // 처음 달려요의 가장 긴 연속 달리기는 달리기 구간 안에서 멈춤·앱 공백 없이 이어진 조각이다. 같으면 먼저 달린 조각이다(FR-013).
    private fun longestRunPiece(
        plan: AssessmentPlan,
        moving: List<Span>,
    ): Span? {
        val runSpans = plan.segments.filter { it.kind == SegmentKind.RUN }.map { Span(it.startMs, it.endMs) }
        return moving.overlapWith(runSpans).maxWithOrNull(compareBy<Span> { it.length }.thenByDescending { it.from })
    }

    private fun pace(
        movingMs: Long,
        distanceMeters: Double,
    ): Double? = if (distanceMeters > 0 && movingMs > 0) (movingMs / distanceMeters).roundToLong().toDouble() else null

    // 신호 끊김 구간과, 정확도가 기준보다 나쁜 점까지의 구간을 이동 시간 안에서 더한다(research R6).
    private fun poorSignalMs(
        run: RunRecord,
        endMs: Long,
        signalLost: List<Span>,
        moving: List<Span>,
    ): Long {
        val points = run.tracking.routePoints.sortedBy { it.seq }
        val poorAccuracy =
            points.zipWithNext().mapNotNull { (a, b) ->
                if (b.accuracyMeters > AssessmentRules.POOR_GPS_ACCURACY_METERS) {
                    Span(relative(run.startedAt, a.at, endMs), relative(run.startedAt, b.at, endMs))
                } else {
                    null
                }
            }
        return moving.overlapWith(merge(signalLost + poorAccuracy)).sumOf { it.length }
    }

    private fun relative(
        start: Instant,
        at: Instant,
        endMs: Long,
    ): Long = Duration.between(start, at).toMillis().coerceIn(0, endMs)

    private fun round1(value: Double): Double = Math.round(value * 10) / 10.0
}

/** 출발부터의 경과 ms 구간 [from, to). */
private data class Span(
    val from: Long,
    val to: Long,
) {
    val length: Long get() = (to - from).coerceAtLeast(0)
}

private fun merge(spans: List<Span>): List<Span> =
    spans
        .filter { it.length > 0 }
        .sortedBy { it.from }
        .fold(mutableListOf()) { acc, span ->
            val last = acc.lastOrNull()
            if (last != null && span.from <= last.to) acc[acc.lastIndex] = Span(last.from, maxOf(last.to, span.to)) else acc += span
            acc
        }

private fun List<Span>.without(removed: List<Span>): List<Span> =
    merge(removed).fold(this) { remaining, cut ->
        remaining.flatMap { span ->
            if (cut.to <= span.from || cut.from >= span.to) {
                listOf(span)
            } else {
                listOfNotNull(Span(span.from, cut.from).takeIf { it.length > 0 }, Span(cut.to, span.to).takeIf { it.length > 0 })
            }
        }
    }

private fun List<Span>.overlapWith(other: List<Span>): List<Span> =
    flatMap { a ->
        other.mapNotNull { b -> Span(maxOf(a.from, b.from), minOf(a.to, b.to)).takeIf { it.length > 0 } }
    }

/**
 * 경과 시간 → 누적 거리. 경로 점 사이 거리를 시간으로 보간하고 전체를 기록 거리에 맞춘다.
 * 경로 점이 없으면 이동 시간 비율로 나눈다.
 */
private class DistanceProfile(
    private val startedAt: Instant,
    private val endMs: Long,
    points: List<RoutePoint>,
    private val totalMeters: Double,
    private val moving: List<Span>,
) {
    private val times: LongArray
    private val cumulative: DoubleArray

    init {
        val sorted = points.sortedBy { it.seq }
        times = LongArray(sorted.size) { Duration.between(startedAt, sorted[it].at).toMillis().coerceIn(0, endMs) }
        val raw = DoubleArray(sorted.size)
        for (i in 1 until sorted.size) raw[i] = raw[i - 1] + haversine(sorted[i - 1], sorted[i])
        val scale = if (raw.isNotEmpty() && raw.last() > 0) totalMeters / raw.last() else 0.0
        cumulative = DoubleArray(raw.size) { raw[it] * scale }
    }

    fun at(ms: Long): Double {
        if (cumulative.isEmpty() || cumulative.last() <= 0) {
            val total = moving.sumOf { it.length }
            if (total == 0L) return 0.0
            return totalMeters * moving.overlapWith(listOf(Span(0, ms))).sumOf { it.length } / total
        }
        if (ms <= times.first()) return 0.0
        if (ms >= times.last()) return cumulative.last()
        val i = times.indexOfLast { it <= ms }
        val span = times[i + 1] - times[i]
        if (span <= 0) return cumulative[i]
        return cumulative[i] + (cumulative[i + 1] - cumulative[i]) * (ms - times[i]) / span
    }

    private fun haversine(
        a: RoutePoint,
        b: RoutePoint,
    ): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(h))
    }

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_000.0
    }
}
