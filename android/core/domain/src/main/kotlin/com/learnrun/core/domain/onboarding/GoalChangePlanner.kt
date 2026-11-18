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
        val cancelIds: List<Id> = emptyList(),
    ) : GoalChangePlan

    /** [cancelIds] 취소·[patch] 즉시 적용·주간 빈도 [changes] 예약을 한 트랜잭션으로 저장한다. */
    data class Reserve(
        val changes: List<GoalChangeInput>,
        val cancelIds: List<Id>,
        val effectiveOn: LocalDate,
        val patch: ProfilePatch = ProfilePatch(),
    ) : GoalChangePlan {
        val isEmpty: Boolean get() = changes.isEmpty() && cancelIds.isEmpty() && patch == ProfilePatch()
    }

    /** 이전 호출부와의 호환용. 개정된 planner는 목표를 PATCH로 표현하므로 이 계획을 새로 만들지 않는다. */
    data class Rejected(
        val violation: GoalViolation,
    ) : GoalChangePlan
}

/**
 * 목표·주간 빈도 변경을 즉시 적용과 예약으로 나눈다(research R5~R7). 저장하지 않고 계획만 만든다.
 * 같은 항목의 대기 예약은 마지막 것만 남기고, 현재 적용 중인 값으로 되돌리면 대기 예약만 취소한다.
 *
 * FR-018 개정 뒤 축·목표 값은 항상 PATCH로 바꾼다. 목표를 비우는 것도 허용하며,
 * 이전 규칙으로 만들어진 AXIS·GOAL 대기 예약은 함께 취소한다. 스테이지 뒤 주간 빈도만 예약한다.
 */
object GoalChangePlanner {
    fun plan(
        current: UserProfile,
        stage: StageState?,
        pending: List<GoalChangeReservation>,
        edit: GoalEdit,
        clock: Clock,
    ): GoalChangePlan {
        val wanted = GoalProfileMapper.toPatch(edit.axis, edit.goal)
        val patch =
            wanted.copy(
                axis = wanted.axis.changedFrom(current.axis),
                goal = wanted.goal.changedFrom(current.goal),
                targetDistanceMeters = wanted.targetDistanceMeters.changedFrom(current.targetDistanceMeters),
            )
        val waiting = pending.filter { it.status == GoalChangeStatus.PENDING }
        val obsolete = waiting.filter { it.field == GoalChangeField.AXIS || it.field == GoalChangeField.GOAL }.map { it.id }
        if (stage == null) {
            return GoalChangePlan.ImmediatePatch(
                patch.copy(weeklyFrequency = Patch.Set(edit.weeklyFrequency).changedFrom(current.weeklyFrequency)),
                obsolete + waiting.filter { it.field == GoalChangeField.WEEKLY_FREQUENCY }.map { it.id },
            )
        }
        val changes = mutableListOf<GoalChangeInput>()
        val cancelIds = obsolete.toMutableList()

        fun decide(
            field: GoalChangeField,
            applied: GoalChangeValue?,
            wanted: GoalChangeValue?,
        ) {
            val reservation = waiting.firstOrNull { it.field == field }
            when {
                // 적용 중인 주간 빈도로 되돌리면 예약만 취소한다.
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

        decide(
            GoalChangeField.WEEKLY_FREQUENCY,
            current.weeklyFrequency?.let(GoalChangeValue::WeeklyFrequency),
            GoalChangeValue.WeeklyFrequency(edit.weeklyFrequency),
        )
        return GoalChangePlan.Reserve(changes, cancelIds, GoalChangeReservation.effectiveOnFor(clock.now(), clock.zoneId()), patch)
    }

    /**
     * 개정 전 대기 예약 정리용. [id] 예약을 취소할 때 함께 취소할 예약 id. 축 변경과 새 축의 목표 예약은 하나만 남으면 월요일에 새 축과 옛 목표(또는 그 반대)가
     * 섞여 001 검증에 걸리므로 묶어서 취소한다.
     */
    fun cancelGroup(
        current: UserProfile,
        pending: List<GoalChangeReservation>,
        id: Id,
    ): List<Id> {
        val waiting = pending.filter { it.status == GoalChangeStatus.PENDING }
        val target = waiting.firstOrNull { it.id == id } ?: return listOf(id)
        val axisChange = waiting.firstOrNull { it.field == GoalChangeField.AXIS }
        val goalChange = waiting.firstOrNull { it.field == GoalChangeField.GOAL }
        val goalAxis = (goalChange?.newValue as? GoalChangeValue.GoalValue)?.goal?.axis
        val paired = axisChange != null && goalChange != null && goalAxis != current.axis
        return if (paired && target.field != GoalChangeField.WEEKLY_FREQUENCY) listOf(axisChange.id, goalChange.id) else listOf(id)
    }

    /** 스테이지가 있을 때 축을 바꾸거나 있던 목표 값을 비우면서 목표 값을 넣지 않았다. 화면 전용 코드라 서버 GoalValidationCode에는 없다. */
    const val GOAL_REQUIRED_WITH_STAGE = "GOAL_REQUIRED_WITH_STAGE"
}

private fun <T> Patch<T>.changedFrom(current: T): Patch<T> = if (this is Patch.Set && value == current) Patch.Keep else this
