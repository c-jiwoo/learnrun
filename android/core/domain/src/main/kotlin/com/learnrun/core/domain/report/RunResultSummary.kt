package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import java.time.Duration

/** 결과·기록 상세의 공통 표시 근거. 저장된 완료 여부를 읽으며 통과 판정이나 원본 시간을 다시 계산하지 않는다. */
data class RunResultSummary(
    val elapsedMs: Long,
    /** 기록 구간 안의 멈춤·일시정지 합집합. 근거 구간이 없으면 null이며 앱 공백을 휴식으로 추정하지 않는다. */
    val restMs: Long?,
    val goal: RunGoalProgress?,
    val endReason: TrackingEndReason?,
) {
    companion object {
        fun from(record: RunRecord): RunResultSummary =
            RunResultSummary(record.tracking.elapsedMs, restMs(record), goal(record), record.tracking.trackingEndReason)

        private fun goal(record: RunRecord): RunGoalProgress? {
            if (!record.kind.isStageRun) return null
            val goal = record.goalSnapshot.goal ?: return null
            val tracking = record.tracking
            val duration = goal.axis == Axis.DURATION
            val actual =
                if (duration) {
                    // 새 규칙의 누적 시간과 이전 규칙의 연속 시간 모두 당시 저장된 인정값을 쓴다.
                    tracking.maxContinuousMovingMs?.toDouble()
                } else {
                    if (record.start.journeyKind == JourneyKind.HOLD) tracking.maxContinuousDistanceMeters else tracking.distanceMeters
                }
            val target = if (duration) goal.durationMs?.toDouble() else goal.distanceMeters
            return target?.let {
                RunGoalProgress(duration, it, actual, tracking.completed ?: tracking.durationGoalAchieved.takeIf { duration })
            }
        }

        private fun restMs(record: RunRecord): Long? {
            val end = record.endedAt ?: return null
            if (record.tracking.pauses.any { it.endedAt == null } ||
                record.tracking.segments.any { it.kind == TrackSegmentKind.STOPPED_EXCLUDED && it.endedAt == null }
            ) {
                return null
            }
            val ranges =
                (
                    record.tracking.pauses.map { it.startedAt to it.endedAt } +
                        record.tracking.segments
                            .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
                            .map { it.startedAt to it.endedAt }
                ).mapNotNull { (from, to) ->
                    // 열린 구간은 길이를 추측하지 않는다. 종료 시각을 넘어선 구간도 기록 범위까지만 센다.
                    if (to == null) return@mapNotNull null
                    val start = maxOf(from, record.startedAt)
                    val finish = minOf(to, end)
                    if (finish > start) start to finish else null
                }.sortedBy { it.first }
            if (ranges.isEmpty()) return null
            var start = ranges.first().first
            var finish = ranges.first().second
            var total = 0L
            for ((nextStart, nextEnd) in ranges.drop(1)) {
                if (nextStart <= finish) {
                    finish = maxOf(finish, nextEnd)
                } else {
                    total += Duration.between(start, finish).toMillis()
                    start = nextStart
                    finish = nextEnd
                }
            }
            return (total + Duration.between(start, finish).toMillis()).coerceAtMost(record.tracking.elapsedMs)
        }
    }
}

/** 시간은 ms, 거리는 m다. 옛 기록의 미확인 값을 0으로 채우지 않고, 완료와 스테이지 통과를 구분해 표시한다. */
data class RunGoalProgress(
    val isDuration: Boolean,
    val target: Double,
    val actual: Double?,
    val achieved: Boolean?,
)
