package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import java.time.Instant

enum class IntervalVariant {
    DEFAULT,
    WALK_RUN,
}

enum class IntervalSource {
    PLACEMENT,
    USER_SELECTED,
}

enum class IntervalAdjustmentReason {
    FATIGUE,
    OVERLOAD,
}

/** 1.1.0 인터벌 조정 내역(007 FR-027). */
data class IntervalAdjustment(
    val at: Instant,
    val reason: IntervalAdjustmentReason,
    val signalId: Id,
    val segmentIndex: Int,
    val fromPace: PaceRange?,
    val toPace: PaceRange?,
) {
    fun validate(): DomainResult<IntervalAdjustment> =
        validated {
            atLeast(segmentIndex, 0, "segmentIndex")
            fromPace?.let { nested("fromPace", it.validate()) }
            toPace?.let { nested("toPace", it.validate()) }
        }
}

/** 1.1.0 인터벌 요약(data-model 17절). 007이 쓰고 completed는 tracking.completed와 같다. */
data class IntervalSummary(
    val variant: IntervalVariant,
    val source: IntervalSource,
    val stageTargetPace: PaceRange,
    val maxHeartRate: Int?,
    val maxHeartRateEstimated: Boolean?,
    val plannedWorkSegments: Int,
    val finishedWorkSegments: Int,
    val completed: Boolean?,
    val fastAverageRatio: Double?,
    val recoveryAverageRatio: Double?,
    val judgeable: Boolean?,
    val passed: Boolean?,
    val adjustmentCount: Int,
    val adjustments: List<IntervalAdjustment>,
    val finishSuggestedAt: Instant?,
    val ruleVersion: String,
) {
    fun validate(): DomainResult<IntervalSummary> =
        validated {
            nested("stageTargetPace", stageTargetPace.validate())
            atLeast(maxHeartRate, 1, "maxHeartRate")
            atLeast(plannedWorkSegments, 1, "plannedWorkSegments")
            atLeast(finishedWorkSegments, 0, "finishedWorkSegments")
            number(fastAverageRatio, "fastAverageRatio", range = 0.0..1.0)
            number(recoveryAverageRatio, "recoveryAverageRatio", range = 0.0..1.0)
            atLeast(adjustmentCount, 0, "adjustmentCount")
            nestedEach("adjustments", adjustments) { it.validate() }
            adjustments.zipWithNext().forEach { (prev, next) ->
                check(!next.at.isBefore(prev.at), "adjustments", ValidationCodes.ORDER)
            }
        }
}
