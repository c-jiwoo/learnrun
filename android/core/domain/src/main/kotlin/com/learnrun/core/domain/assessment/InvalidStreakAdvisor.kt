package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult

/**
 * 무효 결과 화면의 해결 방법(FR-017·021, research R12). 별도 저장 없이 측정 이력에서 계산한다.
 * 마지막 유효 측정 뒤 이어진 무효를 측정 시각 순으로 세고, 3회 이상이면 가장 많이 나온 사유의 해결 방법을 강조한다.
 * 측정 구성은 바꾸지 않고 안내만 한다. 첫 유효 측정 전에도 임시 사다리를 만들지 않는다.
 */
object InvalidStreakAdvisor {
    fun advise(history: List<MeasurementResult>): InvalidAdvice? {
        val ordered = history.sortedWith(compareBy({ it.measuredAt }, { it.id.toString() }))
        val streak = ordered.takeLastWhile { !it.valid }
        if (streak.isEmpty()) return null
        val emphasis = streak.size >= AssessmentRules.INVALID_STREAK_EMPHASIS
        val reasons = streak.map { InvalidReason.parse(it.invalidReason) }
        // 가장 많이 나온 사유. 같으면 최근 사유다.
        val dominant =
            reasons
                .withIndex()
                .groupBy { it.value }
                .maxWithOrNull(compareBy({ it.value.size }, { group -> group.value.maxOf { it.index } }))
                ?.key
        val stoppedShort =
            streak.any {
                it.endReason == MeasurementEndReason.STOP &&
                    InvalidReason.parse(it.invalidReason) in setOf(InvalidReason.SHORT_MOVING_TIME, InvalidReason.SHORT_DISTANCE)
            }
        return InvalidAdvice(
            streak = streak.size,
            dominantReason = dominant,
            emphasis = emphasis,
            tip = tip(dominant, emphasis && stoppedShort),
        )
    }

    /** 이력을 읽지 못했을 때 이번 무효 하나만으로 만든 안내. */
    fun single(reason: InvalidReason?): InvalidAdvice =
        InvalidAdvice(streak = 1, dominantReason = reason, emphasis = false, tip = tip(reason, false))

    private fun tip(
        reason: InvalidReason?,
        walkingHint: Boolean,
    ): InvalidTip =
        when (reason) {
            InvalidReason.PERMISSION_REVOKED -> InvalidTip.ENABLE_PERMISSION
            InvalidReason.POOR_GPS -> InvalidTip.OPEN_SKY
            InvalidReason.SHORT_MOVING_TIME -> if (walkingHint) InvalidTip.WALKING_IS_NOT_STOP else InvalidTip.RUN_LONGER
            InvalidReason.SHORT_DISTANCE -> if (walkingHint) InvalidTip.WALKING_IS_NOT_STOP else InvalidTip.RUN_FARTHER
            null -> InvalidTip.RUN_LONGER
        }
}
