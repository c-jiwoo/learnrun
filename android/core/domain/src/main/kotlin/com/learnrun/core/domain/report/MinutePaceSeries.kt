package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import java.time.Instant

/**
 * 이동 시간 1분 창 하나. 창 페이스는 이동 시간 ÷ GAP 거리(없으면 원 거리)다.
 * [gapDistanceMeters]는 점 사이 GAP 거리를 넘겼을 때만 있다.
 */
data class MinutePace(
    val startAt: Instant,
    val endAt: Instant,
    val movingMs: Long,
    val distanceMeters: Double,
    val gapDistanceMeters: Double?,
) {
    /** 초/km. 거리가 0이면 null. */
    val paceSecPerKm: Double?
        get() {
            val meters = gapDistanceMeters ?: distanceMeters
            return if (meters > 0 && movingMs > 0) movingMs / meters else null
        }
}

/**
 * 이동 시간 축 1분 창(research 2절, contracts/gap-elevation.md). 009 범위 안 시간 비율과 008 피로 판정이 같이 쓴다.
 *
 * - 자동·수동 일시정지와 `STOPPED_EXCLUDED`는 빼고 시계를 멈춘다. 창은 끊지 않는다.
 * - `SIGNAL_LOST`·`APP_GAP`에서는 창을 끊고 그 구간을 어느 창에도 넣지 않는다. 위치를 잃은 시간·거리는 빠진다.
 * - `HEADWIND`는 계산에 영향이 없다.
 * - 마지막 창과 끊기기 직전 창은 1분을 못 채워도 실제 길이로 넣는다.
 */
object MinutePaceSeries {
    const val WINDOW_MS = 60_000L

    /**
     * [gapDistances]는 seq 순 경로 점 i와 i+1 사이 GAP 거리(호출하는 쪽이 006 `GapCalculator`로 만든 값)이고 길이는 `route.size - 1`이다.
     * 목록이 null이면 원 거리만 쓰고, 원소가 null인 점 사이는 그 점 사이 원 거리를 쓴다.
     */
    fun build(
        route: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        gapDistances: List<Double?>?,
    ): List<MinutePace> {
        val timeline = RouteTimeline.of(route, pauses, segments)
        if (timeline.pairCount == 0) return emptyList()
        require(gapDistances == null || gapDistances.size == timeline.pairCount) {
            "gapDistances 길이는 경로 점 개수 - 1이어야 한다: ${gapDistances?.size} != ${timeline.pairCount}"
        }
        val windows = mutableListOf<MinutePace>()
        val window = WindowBuilder(useGap = gapDistances != null)

        for (pair in 0 until timeline.pairCount) {
            if (timeline.isCut(pair)) {
                window.emitInto(windows)
                continue
            }
            var moving = timeline.movingMs(pair)
            if (moving <= 0) continue
            val from = timeline.startMs(pair)
            val span = timeline.endMs(pair) - from
            var distance = timeline.distanceMeters(pair)
            // 멈춘 구간에 걸친 점 사이는 원 거리처럼 GAP 거리도 이동 시간 비율만큼만 센다.
            val pairGap = gapDistances?.get(pair)
            var gap = if (pairGap != null) pairGap * moving / span else distance
            // 이 점 사이에서 아직 창에 넣지 않은 몫의 시작 시각(ms).
            var cursorMs = from.toDouble()
            val wallPerMoving = span.toDouble() / moving

            while (moving > 0) {
                val take = minOf(moving, WINDOW_MS - window.movingMs)
                val share = take.toDouble() / moving
                val takeDistance = distance * share
                val takeGap = gap * share
                val endMs = cursorMs + take * wallPerMoving
                window.add(cursorMs, endMs, take, takeDistance, takeGap)
                cursorMs = endMs
                moving -= take
                distance -= takeDistance
                gap -= takeGap
                if (window.movingMs == WINDOW_MS) window.emitInto(windows)
            }
        }
        window.emitInto(windows)
        return windows
    }

    private class WindowBuilder(
        private val useGap: Boolean,
    ) {
        var movingMs = 0L
            private set
        private var startMs = 0.0
        private var endMs = 0.0
        private var distance = 0.0
        private var gap = 0.0

        fun add(
            fromMs: Double,
            toMs: Double,
            moving: Long,
            distanceMeters: Double,
            gapMeters: Double,
        ) {
            if (movingMs == 0L) startMs = fromMs
            endMs = toMs
            movingMs += moving
            distance += distanceMeters
            gap += gapMeters
        }

        fun emitInto(windows: MutableList<MinutePace>) {
            if (movingMs > 0) {
                windows +=
                    MinutePace(
                        startAt = instantOf(startMs),
                        endAt = instantOf(endMs),
                        movingMs = movingMs,
                        distanceMeters = distance,
                        gapDistanceMeters = if (useGap) gap else null,
                    )
            }
            movingMs = 0
            distance = 0.0
            gap = 0.0
        }

        private fun instantOf(ms: Double): Instant = Instant.ofEpochMilli(Math.round(ms))
    }
}
