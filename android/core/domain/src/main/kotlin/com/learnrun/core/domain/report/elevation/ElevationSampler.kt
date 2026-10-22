package com.learnrun.core.domain.report.elevation

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.report.RouteTimeline
import kotlin.math.floor

/**
 * DEM 조회 표본 추출(research 6절). 경로를 [RouteTimeline] 누적 거리로 [ElevationRepository.SAMPLE_SPACING_METERS] 간격마다 자른다.
 * `FinalGapResolver`가 같은 누적 거리로 DEM 고도를 경로 점에 붙이므로 둘은 같은 거리 축을 써야 한다.
 * 신호 불량·앱 공백으로 끊긴 점 사이는 거리가 0이라 표본이 생기지 않는다.
 * 경로가 길어 [ElevationRepository.MAX_SAMPLES]를 넘으면 간격을 넓혀 경로 전체를 덮는다.
 */
object ElevationSampler {
    fun sample(
        route: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        spacingMeters: Double = ElevationRepository.SAMPLE_SPACING_METERS,
        maxPoints: Int = ElevationRepository.MAX_SAMPLES,
    ): List<ElevationSample> {
        require(spacingMeters > 0 && maxPoints >= 1) { "spacingMeters > 0, maxPoints ≥ 1이어야 한다" }
        val timeline = RouteTimeline.of(route, pauses, segments)
        val points = timeline.points
        if (points.isEmpty()) return emptyList()
        val distances = timeline.cumulativeDistances()
        val total = distances.last()
        val natural = floor(total / spacingMeters).toInt() + 1
        val count = minOf(natural, maxPoints)
        val spacing = if (natural <= maxPoints || maxPoints == 1) spacingMeters else total / (maxPoints - 1)

        val samples = ArrayList<ElevationSample>(count)
        var pair = 0
        for (k in 0 until count) {
            val target = k * spacing
            // target이 들어가는 거리가 늘어나는 점 사이를 찾는다. 목록은 오름차순이라 앞으로만 간다.
            while (pair < timeline.pairCount - 1 && distances[pair + 1] < target) pair++
            samples += interpolate(points, distances, pair, target)
        }
        return samples
    }

    /** 이미 만든 표본이 [maxPoints]를 넘으면 처음·끝을 남기고 고르게 솎는다. */
    fun limit(
        samples: List<ElevationSample>,
        maxPoints: Int = ElevationRepository.MAX_SAMPLES,
    ): List<ElevationSample> {
        if (samples.size <= maxPoints) return samples
        if (maxPoints == 1) return samples.take(1)
        val step = (samples.size - 1).toDouble() / (maxPoints - 1)
        return List(maxPoints) { samples[Math.round(it * step).toInt()] }
    }

    private fun interpolate(
        points: List<RoutePoint>,
        distances: DoubleArray,
        pair: Int,
        target: Double,
    ): ElevationSample {
        if (points.size == 1) return ElevationSample(0.0, points[0].latitude, points[0].longitude)
        val a = points[pair]
        val b = points[pair + 1]
        val span = distances[pair + 1] - distances[pair]
        val fraction = if (span > 0) ((target - distances[pair]) / span).coerceIn(0.0, 1.0) else 0.0
        return ElevationSample(
            distanceMeters = target,
            latitude = a.latitude + (b.latitude - a.latitude) * fraction,
            longitude = a.longitude + (b.longitude - a.longitude) * fraction,
        )
    }
}
