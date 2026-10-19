package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class GoalChangeField {
    AXIS,
    GOAL,
    WEEKLY_FREQUENCY,
}

enum class GoalChangeStatus {
    PENDING,
    APPLIED,
    CANCELLED,
}

/** 예약 값. field에 맞는 Axis/Goal/Int 중 하나다. */
sealed interface GoalChangeValue {
    val field: GoalChangeField

    fun validate(): DomainResult<GoalChangeValue>

    data class AxisValue(
        val axis: Axis,
    ) : GoalChangeValue {
        override val field get() = GoalChangeField.AXIS

        override fun validate(): DomainResult<GoalChangeValue> = DomainResult.Success(this)
    }

    data class GoalValue(
        val goal: Goal,
    ) : GoalChangeValue {
        override val field get() = GoalChangeField.GOAL

        override fun validate(): DomainResult<GoalChangeValue> = validated { nested("goal", goal.validate()) }
    }

    data class WeeklyFrequency(
        val count: Int,
    ) : GoalChangeValue {
        override val field get() = GoalChangeField.WEEKLY_FREQUENCY

        override fun validate(): DomainResult<GoalChangeValue> = validated { inRange(count, UserProfile.WEEKLY_FREQUENCY, "count") }
    }
}

/** 목표 변경 예약(data-model 3절). PENDING → APPLIED/CANCELLED. */
data class GoalChangeReservation(
    val id: Id,
    val userId: Id,
    val field: GoalChangeField,
    val previousValue: GoalChangeValue,
    val newValue: GoalChangeValue,
    val changedAt: Instant,
    val effectiveOn: LocalDate,
    val zoneId: ZoneId,
    val status: GoalChangeStatus,
    val appliedAt: Instant?,
    val cancelledAt: Instant?,
) {
    fun validate(): DomainResult<GoalChangeReservation> =
        validated {
            check(previousValue.field == field, "previousValue", ValidationCodes.MISMATCH)
            check(newValue.field == field, "newValue", ValidationCodes.MISMATCH)
            nested("previousValue", previousValue.validate())
            nested("newValue", newValue.validate())
            check(effectiveOn == effectiveOnFor(changedAt, zoneId), "effectiveOn", ValidationCodes.MISMATCH)
            when (status) {
                GoalChangeStatus.PENDING -> {
                    absent(appliedAt, "appliedAt")
                    absent(cancelledAt, "cancelledAt")
                }

                GoalChangeStatus.APPLIED -> {
                    required(appliedAt, "appliedAt")
                    absent(cancelledAt, "cancelledAt")
                }

                GoalChangeStatus.CANCELLED -> {
                    required(cancelledAt, "cancelledAt")
                    absent(appliedAt, "appliedAt")
                }
            }
        }

    fun apply(at: Instant): DomainResult<GoalChangeReservation> =
        if (status == GoalChangeStatus.PENDING) {
            DomainResult.Success(copy(status = GoalChangeStatus.APPLIED, appliedAt = at))
        } else {
            validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }

    fun cancel(at: Instant): DomainResult<GoalChangeReservation> =
        if (status == GoalChangeStatus.PENDING) {
            DomainResult.Success(copy(status = GoalChangeStatus.CANCELLED, cancelledAt = at))
        } else {
            validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }

    companion object {
        /** 변경 당시 시간대의 다음 주 월요일. 오늘이 월요일이어도 다음 월요일이다. */
        fun effectiveOnFor(
            changedAt: Instant,
            zoneId: ZoneId,
        ): LocalDate = RunCalendar.localDateOf(changedAt, zoneId).with(TemporalAdjusters.next(DayOfWeek.MONDAY))

        fun create(
            id: Id,
            userId: Id,
            previousValue: GoalChangeValue,
            newValue: GoalChangeValue,
            changedAt: Instant,
            zoneId: ZoneId,
        ): GoalChangeReservation =
            GoalChangeReservation(
                id = id,
                userId = userId,
                field = newValue.field,
                previousValue = previousValue,
                newValue = newValue,
                changedAt = changedAt,
                effectiveOn = effectiveOnFor(changedAt, zoneId),
                zoneId = zoneId,
                status = GoalChangeStatus.PENDING,
                appliedAt = null,
                cancelledAt = null,
            )
    }
}
