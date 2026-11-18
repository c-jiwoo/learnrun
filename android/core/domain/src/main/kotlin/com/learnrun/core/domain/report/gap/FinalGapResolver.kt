package com.learnrun.core.domain.report.gap

import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.FinalGap
import com.learnrun.core.domain.report.RouteTimeline
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.gap.AltitudeSmoother
import com.learnrun.core.domain.tracking.gap.GapCalculator
import com.learnrun.core.domain.tracking.gap.GapPoint

/**
 * 종료 처리에서 확정 `gapSplits`와 고도 출처를 정한다(contracts/gap-elevation.md). GAP 계산은 006 [GapCalculator]만 부른다.
 *
 * 1. DEM 고도가 있으면 경로 누적 거리에 DEM 고도를 붙여 1km `gapSplits`와 점 사이 GAP 거리를 다시 만든다 → `DEM`.
 * 2. 없으면 006이 기기 고도로 쓴 `gapSplits`를 그대로 두고, 기기 고도로 점 사이 GAP 거리만 만든다 → `DEVICE`.
 * 3. 006 `gapSplits`도 비어 있으면 `NONE`, 빈 목록, 점 사이 GAP 거리 null.
 */
object FinalGapResolver {
    fun resolve(
        run: RunRecord,
        elevation: ElevationProfile?,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): FinalGap = resolve(run.tracking, elevation, config)

    fun resolve(
        tracking: Tracking,
        elevation: ElevationProfile?,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): FinalGap {
        val timeline = RouteTimeline.of(tracking.routePoints, tracking.pauses, tracking.segments)
        val distances = timeline.cumulativeDistances()
        val moving = timeline.cumulativeMovingMs()

        if (elevation != null) {
            val altitudes = distances.map { demAltitudeAt(elevation, it) }
            val points = gapPoints(distances, altitudes, moving)
            val splits = GapCalculator.splits(points.map { it.second }, config = config)
            if (splits.isNotEmpty()) {
                return FinalGap(splits, GapSource.DEM, pointGapDistances(timeline.pairCount, points, config))
            }
        }

        if (tracking.gapSplits.isEmpty()) return FinalGap(emptyList(), GapSource.NONE, null)
        // 006 gapPointsOf처럼 기기 고도는 5점 중앙값으로 평활한다.
        val smoother = AltitudeSmoother()
        val deviceAltitudes = timeline.points.map { point -> point.altitudeMeters?.let(smoother::add) }
        val devicePoints = gapPoints(distances, deviceAltitudes, moving)
        return FinalGap(tracking.gapSplits, GapSource.DEVICE, pointGapDistances(timeline.pairCount, devicePoints, config))
    }

    fun restore(
        run: RunRecord,
        storedSource: GapSource?,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): FinalGap = restore(run.tracking, storedSource, config)

    /**
     * 앞선 종료 처리가 GAP 묶음을 쓴 뒤 멈춘 기록을 이어 갈 때 쓴다. DEM을 다시 조회하지 않고, 확정된 `tracking.gapSplits`와
     * 저장된 출처를 그대로 둔다(contracts/gap-elevation.md: 확정 `gapSplits`는 한 번만 쓰고 바꾸지 않는다).
     *
     * - `DEVICE`·출처 없음: DEM이 없을 때의 [resolve]와 같다. 저장된 `gapSplits`가 비어 있으면 `NONE`이다.
     * - `DEM`: 저장된 DEM `gapSplits`와 `DEM`을 쓴다. DEM 고도는 저장돼 있지 않아 점 사이 GAP 거리는 기기 고도로 만들고, 기기 고도도 없으면 null이다.
     * - `NONE`: 빈 `gapSplits`와 null.
     */
    fun restore(
        tracking: Tracking,
        storedSource: GapSource?,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): FinalGap {
        val device = resolve(tracking, elevation = null, config = config)
        return when (storedSource) {
            GapSource.DEM -> FinalGap(tracking.gapSplits, GapSource.DEM, device.pointGapDistances)
            GapSource.NONE -> FinalGap(tracking.gapSplits, GapSource.NONE, null)
            GapSource.DEVICE, null -> device
        }
    }

    // 고도가 있는 점만 (경로 점 번호, GapPoint)로 남긴다.
    private fun gapPoints(
        distances: DoubleArray,
        altitudes: List<Double?>,
        moving: LongArray,
    ): List<Pair<Int, GapPoint>> =
        altitudes.mapIndexedNotNull { index, altitude ->
            altitude?.let { index to GapPoint(distances[index], it, moving[index]) }
        }

    // GapCalculator의 점 사이 GAP 거리를 경로 점 사이 자리로 옮긴다. 고도가 빠져 이웃이 아닌 자리는 null이다.
    private fun pointGapDistances(
        pairCount: Int,
        points: List<Pair<Int, GapPoint>>,
        config: TrackingRuleConfig,
    ): List<Double?>? {
        val segments = GapCalculator.segmentGapDistances(points.map { it.second }, config) ?: return null
        val result = arrayOfNulls<Double>(pairCount)
        for (k in 1 until points.size) {
            val from = points[k - 1].first
            if (points[k].first == from + 1) result[from] = segments[k - 1]
        }
        return if (result.all { it == null }) null else result.toList()
    }

    // 누적 거리 [meters]의 DEM 고도. 이웃 두 점 사이를 선형 보간하고 범위 밖은 끝 값을 쓴다. 이웃 고도가 없으면(바다) null.
    // 009 고도 그래프(ChartSeriesBuilder)도 같은 보간을 쓴다.
    internal fun demAltitudeAt(
        profile: ElevationProfile,
        meters: Double,
    ): Double? {
        val points = profile.points
        if (points.isEmpty()) return null
        if (meters <= points.first().distanceMeters) return points.first().elevationMeters
        if (meters >= points.last().distanceMeters) return points.last().elevationMeters
        var low = 0
        var high = points.lastIndex
        while (high - low > 1) {
            val mid = (low + high) ushr 1
            if (points[mid].distanceMeters <= meters) low = mid else high = mid
        }
        val a = points[low]
        val b = points[high]
        val from = a.elevationMeters ?: return null
        val to = b.elevationMeters ?: return null
        val span = b.distanceMeters - a.distanceMeters
        if (span <= 0) return from
        return from + (to - from) * (meters - a.distanceMeters) / span
    }
}
