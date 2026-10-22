package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 스테이지 달리기 종류. 측정은 주간 안내와 완료 수에 포함하지 않는다. */
enum class RunSlotKind {
    MAINTENANCE,
    CHALLENGE,
    INTERVAL,
}

/**
 * 004 data-model §2의 주간 안내. 빈도·축·기본 배치는 그 주 첫 평가 값으로 고정한다.
 * [recognizedRunIds]에는 같은 소속 주의 인정 기록만 추가하며 삭제하지 않는다.
 * 인터벌 자동 배치와 다음 회차 계산은 WeeklyPlanner가 맡는다.
 */
data class WeeklyRunGuide(
    val userId: Id,
    val weekStart: LocalDate,
    val zoneId: ZoneId,
    val weeklyFrequency: Int,
    val axis: Axis,
    val slotKinds: List<RunSlotKind>,
    val recognizedRunIds: Set<Id>,
    val lowerStageSuggestedAt: Instant?,
    val createdAt: Instant,
    val revision: Long,
    val updatedAt: Instant,
) {
    /** 주간 빈도를 넘어도 실제 완료 수를 그대로 쓴다(FR-016). */
    val completedRuns: Int get() = recognizedRunIds.size

    fun validate(): DomainResult<WeeklyRunGuide> =
        validated {
            check(weekStart.dayOfWeek == DayOfWeek.MONDAY, "weekStart", ValidationCodes.MISMATCH)
            inRange(weeklyFrequency, UserProfile.WEEKLY_FREQUENCY, "weeklyFrequency")
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
            check(slotKinds.size == weeklyFrequency, "slotKinds", ValidationCodes.MISMATCH)
            atLeast(revision, 0, "revision")
        }
}
