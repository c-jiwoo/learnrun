package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 순수 단위 테스트용 [ProfileRepository]. [isActivated]가 true면 축·목표·목표 거리·주간 빈도 patch를
 * RESERVATION_REQUIRED로 거절하고 예약으로만 받는다(openapi 422).
 */
class InMemoryProfileRepository(
    private val owner: UserId,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
    private val isActivated: () -> Boolean = { false },
) : ProfileRepository {
    private val profile = MutableStateFlow(UserProfile.initial(owner))
    private val reservations = MutableStateFlow<List<GoalChangeReservation>>(emptyList())

    var nickname: String? = null
        private set

    val goalChangeReservations: StateFlow<List<GoalChangeReservation>> = reservations.asStateFlow()

    override fun observe(): Flow<UserProfile> = profile.asStateFlow()

    fun putReservations(list: List<GoalChangeReservation>) {
        reservations.value = list
    }

    override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
        if (isActivated()) {
            val locked =
                listOf(
                    "axis" to patch.axis,
                    "goal" to patch.goal,
                    "targetDistanceMeters" to patch.targetDistanceMeters,
                    "weeklyFrequency" to patch.weeklyFrequency,
                ).firstOrNull { it.second is Patch.Set<*> }
            if (locked != null) return validationFailure(RESERVATION_REQUIRED, locked.first)
        }
        val current = profile.value
        val updated =
            current.copy(
                experience = patch.experience.or(current.experience),
                continuousRunAnswerMinutes = patch.continuousRunAnswerMinutes.or(current.continuousRunAnswerMinutes),
                axis = patch.axis.or(current.axis),
                targetDistanceMeters = patch.targetDistanceMeters.or(current.targetDistanceMeters),
                goal = patch.goal.or(current.goal),
                weeklyFrequency = patch.weeklyFrequency.or(current.weeklyFrequency),
                currentWeightKg = patch.currentWeightKg.or(current.currentWeightKg),
                birthYear = patch.birthYear.or(current.birthYear),
                defaultRunMode = patch.defaultRunMode.or(current.defaultRunMode),
                defaultPhonePosition = patch.defaultPhonePosition.or(current.defaultPhonePosition),
                autoPause = patch.autoPause.or(current.autoPause),
                notificationTime = patch.notificationTime.or(current.notificationTime),
                notificationDays = patch.notificationDays.or(current.notificationDays),
                friendNotificationPublic = patch.friendNotificationPublic.or(current.friendNotificationPublic),
                friendNotificationReceive = patch.friendNotificationReceive.or(current.friendNotificationReceive),
                weeklyReportNotificationReceive =
                    patch.weeklyReportNotificationReceive.or(current.weeklyReportNotificationReceive),
                friendSharePromptedAt = (patch.friendSharePromptedAt as? Patch.Set)?.value ?: current.friendSharePromptedAt,
                heightCm = patch.heightCm.or(current.heightCm),
                sex = patch.sex.or(current.sex),
                watchConnected = patch.watchConnected.or(current.watchConnected),
            )
        val result = updated.validate(RunCalendar.localDateOf(clock.now(), clock.zoneId()).year)
        if (result is DomainResult.Success) {
            profile.value = result.value
            (patch.nickname as? Patch.Set)?.let { nickname = it.value }
        }
        return result
    }

    override suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation> {
        val current = profile.value
        val previous: GoalChangeValue =
            when (input.newValue.field) {
                GoalChangeField.AXIS -> current.axis?.let { GoalChangeValue.AxisValue(it) }
                GoalChangeField.GOAL -> current.goal?.let { GoalChangeValue.GoalValue(it) }
                GoalChangeField.WEEKLY_FREQUENCY -> current.weeklyFrequency?.let { GoalChangeValue.WeeklyFrequency(it) }
            } ?: return validationFailure(ValidationCodes.REQUIRED, input.newValue.field.name)
        val now = clock.now()
        val created = GoalChangeReservation.create(idGenerator.newId(), owner, previous, input.newValue, now, clock.zoneId())
        val valid = created.validate()
        if (valid is DomainResult.Failure) return valid
        // 같은 항목의 대기 예약은 취소하고 새 예약을 만든다.
        reservations.value =
            reservations.value.map {
                if (it.field == created.field && it.status == GoalChangeStatus.PENDING) {
                    it.copy(status = GoalChangeStatus.CANCELLED, cancelledAt = now)
                } else {
                    it
                }
            } + created
        return valid
    }

    override suspend fun cancelChange(id: Id): DomainResult<Unit> {
        val target =
            reservations.value.firstOrNull { it.id == id } ?: return DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
        return target.cancel(clock.now()).map { cancelled ->
            reservations.value = reservations.value.map { if (it.id == id) cancelled else it }
        }
    }

    /** 적용일(월요일)이 지난 대기 예약을 프로필에 반영한다. 실제 구현은 002·004가 출발·앱 복귀 때 부른다. */
    fun applyDueChanges() {
        val now = clock.now()
        val today = RunCalendar.localDateOf(now, clock.zoneId())
        reservations.value =
            reservations.value.map { reservation ->
                if (reservation.status != GoalChangeStatus.PENDING || reservation.effectiveOn.isAfter(today)) return@map reservation
                profile.value =
                    when (val value = reservation.newValue) {
                        is GoalChangeValue.AxisValue -> profile.value.copy(axis = value.axis)
                        is GoalChangeValue.GoalValue -> profile.value.copy(goal = value.goal)
                        is GoalChangeValue.WeeklyFrequency -> profile.value.copy(weeklyFrequency = value.count)
                    }
                reservation.copy(status = GoalChangeStatus.APPLIED, appliedAt = now)
            }
    }

    companion object {
        const val RESERVATION_REQUIRED = "RESERVATION_REQUIRED"
        const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
    }
}

private fun <T> Patch<T>.or(current: T): T =
    when (this) {
        Patch.Keep -> current
        is Patch.Set -> value
    }
