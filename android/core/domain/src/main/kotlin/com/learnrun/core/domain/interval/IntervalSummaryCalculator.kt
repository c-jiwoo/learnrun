package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalSummary
import java.time.Instant

/**
 * 종료 때 구간 결과로 001 [IntervalSummary]를 만든다(FR-012·015·016·018, research 7절).
 *
 * - 끝난 구간은 상태가 DONE·CUT인 빠른·회복 구간이다. 완료 분모는 계획된 빠른·회복 구간 전체 수다.
 * - 빠른·회복 평균은 제외가 아닌 끝난 구간의 [Interval.inRangeTimeRatio] 단순 평균이다.
 * - 판정 가능은 끝난 빠른 구간 중 제외가 [IntervalRuleConfig.excludedLimitRatio] 미만이고 판정한 빠른 구간이 1개 이상일 때다.
 *   PLANNED·UNFINISHED 구간은 세지 않는다.
 * - 통과는 완료이고 판정 가능할 때만 낸다. 그 밖에는 null이다.
 */
object IntervalSummaryCalculator {
    fun summarize(
        plan: IntervalPlan,
        intervals: List<Interval>,
        statuses: List<SegmentStatus>,
        adjustments: List<IntervalAdjustment> = emptyList(),
        finishSuggestedAt: Instant? = null,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): IntervalSummary {
        require(intervals.size == statuses.size) { "intervals와 statuses 길이가 다르다" }
        val planned = plan.segments.count { it.kind.isWork() }
        val finished =
            intervals
                .zip(statuses)
                .filter { (interval, status) -> interval.kind.isWork() && (status == SegmentStatus.DONE || status == SegmentStatus.CUT) }
                .map { it.first }
        val finishedFast = finished.filter { it.kind == SegmentKind.FAST }
        val fastAverage = finishedFast.averageRatio()
        val recoveryAverage = finished.filter { it.kind == SegmentKind.RECOVERY }.averageRatio()

        val completed = finished.size >= planned * config.completionRatio
        val excludedFast = finishedFast.count { it.excluded }
        val judgeable = fastAverage != null && excludedFast < finishedFast.size * config.excludedLimitRatio
        val passed = if (completed && judgeable && fastAverage != null) fastAverage >= config.passRatio - EPSILON else null
        return IntervalSummary(
            variant = plan.variant,
            source = plan.source,
            stageTargetPace = plan.stageTargetPace,
            maxHeartRate = plan.heartRateBasis?.maxHeartRate,
            maxHeartRateEstimated = plan.heartRateBasis?.estimated,
            plannedWorkSegments = planned,
            finishedWorkSegments = finished.size,
            completed = completed,
            fastAverageRatio = fastAverage,
            recoveryAverageRatio = recoveryAverage,
            judgeable = judgeable,
            passed = passed,
            adjustmentCount = adjustments.size,
            adjustments = adjustments.sortedBy { it.at },
            finishSuggestedAt = finishSuggestedAt,
            ruleVersion = plan.ruleVersion,
        )
    }

    private fun SegmentKind.isWork(): Boolean = this == SegmentKind.FAST || this == SegmentKind.RECOVERY

    private fun List<Interval>.averageRatio(): Double? =
        filter { !it.excluded }.mapNotNull { it.inRangeTimeRatio }.takeIf { it.isNotEmpty() }?.average()

    // 0.7처럼 이진수로 딱 떨어지지 않는 평균이 기준값 바로 아래로 떨어져 통과가 뒤집히지 않게 한다.
    private const val EPSILON = 1e-9
}
