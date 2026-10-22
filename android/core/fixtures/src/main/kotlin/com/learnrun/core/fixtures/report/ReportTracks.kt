package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.RouteTimeline
import java.time.Duration
import java.time.Instant
import kotlin.math.PI

/**
 * 009 손계산 표본용 경로 생성 도구. 경도를 고정하고 북쪽으로만 가서 haversine 거리가 위도 차 × [METERS_PER_DEGREE]와 같다.
 * 그래서 점 사이 거리·누적 거리·페이스를 손으로 계산할 수 있다.
 */
object ReportTracks {
    const val START_LATITUDE = 37.5
    const val START_LONGITUDE = 127.0

    // 006 Geo의 지구 반지름 6,371,000m 기준 위도 1도 길이.
    const val METERS_PER_DEGREE = 6_371_000.0 * PI / 180.0

    /**
     * 경로 한 토막. [seconds]초 동안 1초마다 점을 찍고 [paceSecPerKm]로 나아간다. null이면 제자리다.
     * [grade]는 고도 기울기, [emitPoints]가 false면 그 사이 점을 찍지 않는다(위치를 못 받은 구간).
     */
    data class Leg(
        val seconds: Int,
        val paceSecPerKm: Double?,
        val grade: Double = 0.0,
        val emitPoints: Boolean = true,
    )

    /** [legs]를 이어 1Hz 경로를 만든다. 첫 점은 [start]의 0m, 고도는 [baseAltitude]에서 시작한다. */
    fun route(
        start: Instant,
        legs: List<Leg>,
        baseAltitude: Double? = 100.0,
    ): List<RoutePoint> {
        val points = mutableListOf<RoutePoint>()
        var meters = 0.0
        var altitude = baseAltitude ?: 0.0
        var second = 0L
        points += point(points.size, start.plusSeconds(second), meters, baseAltitude?.let { altitude })
        legs.forEach { leg ->
            val metersPerSecond = leg.paceSecPerKm?.let { 1_000.0 / it } ?: 0.0
            repeat(leg.seconds) { step ->
                second += 1
                meters += metersPerSecond
                altitude += metersPerSecond * leg.grade
                val last = step == leg.seconds - 1
                if (leg.emitPoints || last) {
                    points += point(points.size, start.plusSeconds(second), meters, baseAltitude?.let { altitude })
                }
            }
        }
        return points
    }

    fun point(
        seq: Int,
        at: Instant,
        meters: Double,
        altitude: Double?,
    ): RoutePoint =
        RoutePoint(
            seq = seq,
            at = at,
            latitude = START_LATITUDE + meters / METERS_PER_DEGREE,
            longitude = START_LONGITUDE,
            altitudeMeters = altitude,
            accuracyMeters = 5.0,
        )

    fun pause(
        start: Instant,
        fromSecond: Long,
        toSecond: Long,
        kind: PauseKind,
    ): Pause = Pause(start.plusSeconds(fromSecond), start.plusSeconds(toSecond), kind)

    fun segment(
        seq: Int,
        start: Instant,
        kind: TrackSegmentKind,
        fromSecond: Long,
        toSecond: Long,
    ): TrackSegment =
        TrackSegment(
            seq = seq,
            kind = kind,
            startedAt = start.plusSeconds(fromSecond),
            endedAt = start.plusSeconds(toSecond),
            headingDegrees = if (kind == TrackSegmentKind.HEADWIND) 0.0 else null,
            headwindMps = if (kind == TrackSegmentKind.HEADWIND) 4.0 else null,
            announced = false,
        )

    /**
     * 종료한 tracking. 거리·이동 시간 기본값은 [RouteTimeline]으로 다시 만든 값이다
     * (일시정지·`STOPPED_EXCLUDED`·`APP_GAP`은 이동 시간에서 빼고, 신호 불량·앱 공백 사이 거리는 메우지 않는다).
     */
    fun tracking(
        route: List<RoutePoint>,
        pauses: List<Pause> = emptyList(),
        segments: List<TrackSegment> = emptyList(),
        gapSplits: List<Split> = emptyList(),
        movingMs: Long = RouteTimeline.of(route, pauses, segments).cumulativeMovingMs().lastOrNull() ?: 0,
        distanceMeters: Double = RouteTimeline.of(route, pauses, segments).cumulativeDistances().lastOrNull() ?: 0.0,
    ): Tracking {
        val endedAt = route.lastOrNull()?.at ?: Instant.EPOCH
        val elapsedMs = route.lastOrNull()?.let { Duration.between(route.first().at, it.at).toMillis() } ?: 0
        return Tracking.empty().copy(
            endedAt = endedAt,
            elapsedMs = elapsedMs,
            movingMs = movingMs.coerceAtMost(elapsedMs),
            distanceMeters = distanceMeters,
            routePoints = route,
            gapSplits = gapSplits,
            pauses = pauses,
            segments = segments,
        )
    }
}
