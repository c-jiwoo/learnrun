package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.CompletionEvaluator
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.gap.AltitudeSmoother
import com.learnrun.core.domain.tracking.gap.GapCalculator
import com.learnrun.core.domain.tracking.gap.GapPoint
import java.time.Duration
import java.time.Instant

/**
 * 종료 확정 tracking을 만든다(T039·T044). 달리던 엔진과 다음 실행의 복구가 같은 규칙을 쓴다.
 * 열린 일시정지·구간을 [endedAt]으로 닫고, 잔여 구간·잠정 GAP·완료 여부·종료 사유·규칙 버전을 채운다.
 * 정책 보충값(003 completed=null)은 부르는 쪽이 `RunPolicy.finalize`로 더한다.
 */
object TrackingFinalizer {
    fun finalize(
        base: Tracking,
        context: RunContext,
        endedAt: Instant,
        reason: FinishReason,
        restSplit: Split?,
        gapSplits: List<Split>,
        config: TrackingRuleConfig,
    ): Tracking {
        // 방치 자동 종료는 일시정지 시작을 끝으로 보고 그 일시정지는 남기지 않는다(FR-032).
        val pauses =
            if (reason == FinishReason.PAUSE_TIMEOUT) {
                base.pauses.filter { it.endedAt != null }
            } else {
                base.pauses.map { if (it.endedAt == null) it.copy(endedAt = maxOf(endedAt, it.startedAt)) else it }
            }
        val segments = base.segments.map { if (it.endedAt == null) it.copy(endedAt = maxOf(endedAt, it.startedAt)) else it }
        val elapsedMs =
            Duration
                .between(
                    context.startedAt,
                    endedAt,
                ).toMillis()
                .coerceIn(base.movingMs, base.elapsedMs.coerceAtLeast(base.movingMs))
        return base.copy(
            endedAt = endedAt,
            elapsedMs = elapsedMs,
            averagePaceSecPerKm = if (base.distanceMeters > 0 && base.movingMs > 0) base.movingMs / base.distanceMeters else null,
            splits = base.splits + listOfNotNull(restSplit),
            gapSplits = gapSplits,
            pauses = pauses,
            weather = base.weather.ifEmpty { context.weather },
            trackingEndReason = reason.toEndReason(),
            segments = segments.inStorageOrder(),
            completed =
                CompletionEvaluator.evaluate(
                    context.kind,
                    context.goalSnapshot,
                    context.start.targetDistanceMeters,
                    base.durationGoalAchieved,
                    base.distanceMeters,
                    journeyKind = context.start.journeyKind,
                    maxContinuousDistanceMeters = base.maxContinuousDistanceMeters,
                ),
            trackingRuleVersion = config.version,
        )
    }

    /**
     * 저장된 경로 점으로 GAP 입력을 다시 만든다. 앱이 꺼졌다 이어 가거나 다음 실행에서 확정할 때 쓴다.
     * 위치 필터를 다시 돌려 거리에 쓴 점만 남기고, GNSS 고도는 5점 중앙값으로 평활한다. 고도가 없으면 빈 목록이다.
     */
    fun gapPointsOf(
        points: List<RoutePoint>,
        movingMs: Long,
        config: TrackingRuleConfig,
    ): List<GapPoint> {
        val first = points.firstOrNull() ?: return emptyList()
        val filter = LocationFilter(config)
        val smoother = AltitudeSmoother()
        val totalSeconds = Duration.between(first.at, points.last().at).toMillis().coerceAtLeast(1)
        var distance = 0.0
        return points.mapNotNull { point ->
            val nanos = Duration.between(first.at, point.at).toNanos()
            val outcome =
                filter.accept(
                    LocationFix(nanos, point.latitude, point.longitude, point.altitudeMeters, point.accuracyMeters, null),
                )
            if (!outcome.counted) return@mapNotNull null
            distance += outcome.distanceMeters
            val altitude = point.altitudeMeters ?: return@mapNotNull null
            // 저장된 점에는 이동 시간이 없어 경과 비율로 나눈다. 일시정지가 길면 오차가 있지만 잠정값이라 009가 다시 계산한다.
            GapPoint(distance, smoother.add(altitude), movingMs * (nanos / 1_000_000) / totalSeconds)
        }
    }

    fun gapSplitsOf(
        points: List<GapPoint>,
        config: TrackingRuleConfig,
    ): List<Split> = GapCalculator.splits(points, config = config)
}
