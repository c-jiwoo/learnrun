package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import java.time.LocalDate

/** 설정 "목표·주간 빈도"에서 저장하려는 값 전체. 체중은 011 addManual로 따로 저장한다. */
data class GoalEdit(
    val axis: Axis,
    val goal: GoalInput,
    val weeklyFrequency: Int,
)

sealed interface GoalChangePlan {
    /** 스테이지 전이라 프로필을 바로 바꾼다(research R5). */
    data class ImmediatePatch(
        val patch: ProfilePatch,
    ) : GoalChangePlan

    /** [cancelIds]를 먼저 취소하고 [changes]를 예약한다. 모두 [effectiveOn](다음 주 월요일)에 적용된다. */
    data class Reserve(
        val changes: List<GoalChangeInput>,
        val cancelIds: List<Id>,
        val effectiveOn: LocalDate,
    ) : GoalChangePlan
}

/**
 * 목표·주간 빈도 변경을 즉시 적용과 예약으로 나눈다(research R5~R7). 저장하지 않고 계획만 만든다.
 * 같은 항목의 대기 예약은 마지막 것만 남기고, 현재 적용 중인 값으로 되돌리면 대기 예약만 취소한다.
 */
object GoalChangePlanner {
    fun plan(
        current: UserProfile,
        stage: StageState?,
        pending: List<GoalChangeReservation>,
        edit: GoalEdit,
        clock: Clock,
    ): GoalChangePlan {
        val patch = GoalProfileMapper.toPatch(edit.axis, edit.goal)
        if (stage == null) {
            return GoalChangePlan.ImmediatePatch(patch.copy(weeklyFrequency = Patch.Set(edit.weeklyFrequency)))
        }

        val newGoal = (patch.goal as Patch.Set).value
        val waiting = pending.filter { it.status == GoalChangeStatus.PENDING }.associateBy { it.field }
        val changes = mutableListOf<GoalChangeInput>()
        val cancelIds = mutableListOf<Id>()

        fun decide(
            field: GoalChangeField,
            applied: GoalChangeValue?,
            wanted: GoalChangeValue?,
        ) {
            val reservation = waiting[field]
            when {
                // 값을 비운 목표는 예약으로 표현할 수 없어 대기 예약만 정리한다.
                wanted == null || wanted == applied -> {
                    reservation?.let { cancelIds += it.id }
                }

                wanted == reservation?.newValue -> {
                    Unit
                }

                else -> {
                    reservation?.let { cancelIds += it.id }
                    changes += GoalChangeInput(wanted)
                }
            }
        }

        decide(GoalChangeField.AXIS, current.axis?.let(GoalChangeValue::AxisValue), GoalChangeValue.AxisValue(edit.axis))
        decide(GoalChangeField.GOAL, current.goal?.let(GoalChangeValue::GoalValue), newGoal?.let(GoalChangeValue::GoalValue))
        decide(
            GoalChangeField.WEEKLY_FREQUENCY,
            current.weeklyFrequency?.let(GoalChangeValue::WeeklyFrequency),
            GoalChangeValue.WeeklyFrequency(edit.weeklyFrequency),
        )
        return GoalChangePlan.Reserve(changes, cancelIds, GoalChangeReservation.effectiveOnFor(clock.now(), clock.zoneId()))
    }
}
