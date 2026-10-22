package com.learnrun.core.domain.report.slot

import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord

/**
 * 007이 저장한 인터벌 값(`tracking.intervals`·`tracking.intervalSummary`)을 `INTERVAL` 자리 모델로 옮긴다.
 * 다시 계산하지 않는다. 인터벌 기록이 아니거나 요약이 없으면 null이라 자리를 그리지 않는다.
 */
object IntervalSectionMapper {
    fun map(record: RunRecord): IntervalSectionModel? {
        if (record.kind != RunKind.INTERVAL) return null
        val summary = record.tracking.intervalSummary ?: return null
        val intervals =
            record.tracking.intervals
                .orEmpty()
                .sortedBy { it.index }
        return IntervalSectionModel(
            segments =
                intervals
                    .filter { it.kind == IntervalKind.FAST || it.kind == IntervalKind.RECOVERY }
                    .map { IntervalBar(index = it.index, kind = it.kind, achievement = it.inRangeTimeRatio, excluded = it.excluded) },
            fastAverageAchievement = summary.fastAverageRatio,
            recoveryAverageAchievement = summary.recoveryAverageRatio,
            passed = summary.passed,
            adjustments = summary.adjustments.map { it.reason.name },
            intervals = intervals,
            summary = summary,
        )
    }
}
