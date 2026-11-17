package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.Geo
import java.time.Duration
import java.time.Instant

/**
 * 목표를 채운 뒤에도 더 달린 기록에서 코칭 값(구간 페이스 변동·다음에 고칠 점·추천)이 볼 구간을 목표 시점까지로 자른다(009 FR-003, 2026-11-17 S15P31E104-690).
 * 006 설정으로 자동 종료를 끈 러닝이 대상이다. 정리 달리기·걷기가 코칭을 바꾸지 않게 하려는 것이고, 통과 판정은 [judgedRoute]가 따로 자른다.
 *
 * 적용 조건: `goalCompletedAt`이 있고, 종료 사유가 `GOAL`이 아니며, 종료가 완료보다 [MIN_AFTER_GOAL_MS] 넘게 뒤다.
 * 자동 종료한 러닝과 끝내기 직전에 목표가 확정된 러닝은 지금 결과 그대로다.
 *
 * 1km 구간에는 시각이 없어서, 경로 거리에서 목표 시점까지의 비율로 완료 지점을 구하고 그 안에서 끝난 구간만 남긴다([TOLERANCE_METERS] 여유).
 * 서버 AI 입력 요약(`FeedbackInputAssembler`)도 같은 규칙을 쓴다.
 */
class GoalCut private constructor(
    val goalCompletedAt: Instant,
    // 목표 시점까지 경로 거리 / 전체 경로 거리. 0~1.
    val routeShare: Double,
) {
    /** 누적 거리가 완료 지점(+여유) 안에서 끝난 구간만 남긴다. GAP 구간도 자기 누적 거리에 같은 비율을 쓴다. */
    fun splits(splits: List<Split>): List<Split> {
        if (splits.isEmpty()) return splits
        val until = splits.sumOf { it.distanceMeters } * routeShare + TOLERANCE_METERS
        var cumulative = 0.0
        return splits.takeWhile { split ->
            cumulative += split.distanceMeters
            cumulative <= until
        }
    }

    /** 목표 시점 전에 시작한 피로 신호만 남긴다. */
    fun signals(signals: List<FatigueSignal>): List<FatigueSignal> = signals.filter { !it.startedAt.isAfter(goalCompletedAt) }

    /** 고칠 점 힌트처럼 기록 전체를 받는 곳에 넘길 잘린 기록. 거리·시간 합계와 경로는 그대로 둔다. */
    fun tracking(tracking: Tracking): Tracking =
        tracking.copy(
            splits = splits(tracking.splits),
            gapSplits = splits(tracking.gapSplits),
            fatigueSignals = signals(tracking.fatigueSignals),
            cadenceSamples = tracking.cadenceSamples.filter { !it.at.isAfter(goalCompletedAt) },
            heartRateSamples = tracking.heartRateSamples?.filter { !it.at.isAfter(goalCompletedAt) },
        )

    companion object {
        /** 종료가 완료보다 이만큼 넘게 뒤일 때만 자른다. 자동 종료·종료 직전 완료의 몇 초 차이는 자르지 않는다. */
        const val MIN_AFTER_GOAL_MS = 30_000L

        /** 완료 지점 거리 계산 오차를 받아 주는 여유. 목표가 km 배수일 때 마지막 구간이 빠지지 않게 한다. */
        const val TOLERANCE_METERS = 50.0

        /** 자를 기록이면 [GoalCut], 아니면 null. */
        fun of(tracking: Tracking): GoalCut? {
            val goalAt = tracking.goalCompletedAt ?: return null
            val endedAt = tracking.endedAt ?: return null
            if (tracking.trackingEndReason == TrackingEndReason.GOAL) return null
            if (Duration.between(goalAt, endedAt).toMillis() <= MIN_AFTER_GOAL_MS) return null
            return GoalCut(goalAt, routeShare(tracking.routePoints, goalAt))
        }

        /** 잘라야 하면 잘린 기록, 아니면 그대로. */
        fun apply(tracking: Tracking): Tracking = of(tracking)?.tracking(tracking) ?: tracking

        private fun routeShare(
            points: List<RoutePoint>,
            until: Instant,
        ): Double {
            var total = 0.0
            var before = 0.0
            points.zipWithNext { a, b ->
                val d = Geo.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
                total += d
                if (!b.at.isAfter(until)) before += d
            }
            return if (total <= 0.0) 1.0 else (before / total).coerceIn(0.0, 1.0)
        }
    }
}
