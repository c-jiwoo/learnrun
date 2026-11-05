package com.learnrun.core.data.repository

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Room 프로필 저장소(T046, data-model 2·3절). 즉시 적용 필드는 바로 바꾸고 PATCH outbox를 남긴다.
 * 스테이지 상태가 생긴 뒤 주간 빈도는 목표 변경 예약으로만 바꾸며 예약은 기반 상태 동기화로 보낸다.
 * 축·목표·목표 거리는 스테이지 유무와 관계없이 바로 바꾼다(002 FR-018 개정).
 */
class ProfileRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
    ) : ProfileRepository {
        override fun observe(): Flow<UserProfile> =
            databases
                .observeAccount { db, userId ->
                    db.userProfileDao().observe(userId.toString()).map { it?.toDomain() ?: UserProfile.initial(userId) }
                }.distinctUntilChanged()

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> =
            databases.write { db, userId ->
                db.transact {
                    val stored = db.userProfileDao().get(userId.toString())
                    val current = stored?.toDomain() ?: UserProfile.initial(userId)
                    // 스테이지가 생긴 뒤 주간 빈도는 다음 주 월요일 예약으로만 바꾼다. 축·목표는 바로 바꾼다(002 FR-018 개정, T153).
                    if (patch.weeklyFrequency != Patch.Keep && db.stageDao().getStage(userId.toString()) != null) {
                        return@transact validationFailure(RESERVATION_REQUIRED, WEEKLY_FREQUENCY)
                    }
                    if (!patch.hasChanges()) return@transact DomainResult.Success(current)
                    current.applyPatch(patch).validate(currentYear()).map { updated ->
                        db.userProfileDao().upsert(updated.toEntity(stored?.revision, stored?.updatedAt))
                        (patch.nickname as? Patch.Set)?.let { nickname ->
                            db.userDao().get(userId.toString())?.let { db.userDao().upsert(it.copy(nickname = nickname.value)) }
                        }
                        outbox.profile(db, userId, patch)
                        updated
                    }
                }
            }

        override suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation> =
            databases.write { db, userId ->
                db.transact {
                    val current = db.userProfileDao().get(userId.toString())?.toDomain() ?: UserProfile.initial(userId)
                    val previous =
                        current.valueOf(input.newValue.field)
                            ?: return@transact validationFailure(ValidationCodes.REQUIRED, input.newValue.field.name)
                    val now = clock.now()
                    GoalChangeReservation
                        .create(idGenerator.newId(), userId, previous, input.newValue, now, clock.zoneId())
                        .validate()
                        .map { created ->
                            // 대기 중인 같은 항목 예약은 취소하고 새 예약을 만든다(data-model 3절).
                            val cancelled =
                                pending(db, userId)
                                    .filter { it.field == created.field }
                                    .mapNotNull { it.cancel(now).getOrNull() }
                            (cancelled + created).forEach { db.goalChangeReservationDao().upsert(it.toEntity()) }
                            outbox.foundation(db, userId, created.id, goalChanges = cancelled + created)
                            created
                        }
                }
            }

        override suspend fun cancelChange(id: Id): DomainResult<Unit> =
            databases.write { db, userId ->
                db.transact {
                    val stored =
                        db.goalChangeReservationDao().get(id.toString())?.takeIf { it.userId == userId.toString() }
                            ?: return@transact DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
                    stored.toDomain().flatMap { it.cancel(clock.now()) }.map { cancelled ->
                        db.goalChangeReservationDao().upsert(cancelled.toEntity())
                        outbox.foundation(db, userId, cancelled.id, goalChanges = listOf(cancelled))
                    }
                }
            }

        /**
         * 적용일(월요일)이 된 대기 예약을 프로필에 반영한다. 002·004가 출발·앱 복귀 때 부른다.
         * 서버는 예약 적용을 받으면 profile도 같이 바꾸므로(openapi syncFoundation) profile PATCH는 보내지 않는다.
         * 같은 날 적용되는 축 전환·목표 예약은 함께 반영한 결과로 검증한다.
         */
        suspend fun applyDueChanges(): DomainResult<List<GoalChangeReservation>> =
            databases.write { db, userId ->
                db.transact {
                    val now = clock.now()
                    val today = RunCalendar.localDateOf(now, clock.zoneId())
                    val due = pending(db, userId).filter { !it.effectiveOn.isAfter(today) }
                    if (due.isEmpty()) return@transact DomainResult.Success(emptyList())
                    val stored = db.userProfileDao().get(userId.toString())
                    val profile = due.fold(stored?.toDomain() ?: UserProfile.initial(userId)) { acc, it -> acc.apply(it.newValue) }
                    profile.validate(currentYear()).flatMap { valid ->
                        val applied = due.mapNotNull { it.apply(now).getOrNull() }
                        db.userProfileDao().upsert(valid.toEntity(stored?.revision, stored?.updatedAt))
                        applied.forEach { db.goalChangeReservationDao().upsert(it.toEntity()) }
                        outbox.foundation(db, userId, applied.first().id, goalChanges = applied)
                        DomainResult.Success(applied)
                    }
                }
            }

        private suspend fun pending(
            db: LearnRunDatabase,
            userId: Id,
        ): List<GoalChangeReservation> =
            db.goalChangeReservationDao().listPending(userId.toString()).mapNotNull { it.toDomain().getOrNull() }

        private fun currentYear(): Int = RunCalendar.localDateOf(clock.now(), clock.zoneId()).year

        companion object {
            const val RESERVATION_REQUIRED = "RESERVATION_REQUIRED"
            const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
            private const val WEEKLY_FREQUENCY = "weeklyFrequency"
        }
    }

private fun ProfilePatch.hasChanges(): Boolean =
    listOf(
        nickname,
        experience,
        continuousRunAnswerMinutes,
        axis,
        targetDistanceMeters,
        goal,
        weeklyFrequency,
        currentWeightKg,
        birthYear,
        defaultRunMode,
        defaultPhonePosition,
        autoPause,
        notificationTime,
        notificationDays,
        friendNotificationPublic,
        friendNotificationReceive,
        friendSharePromptedAt,
        heightCm,
        sex,
        weeklyReportNotificationReceive,
        watchConnected,
    ).any { it is Patch.Set<*> }

private fun UserProfile.applyPatch(patch: ProfilePatch): UserProfile =
    copy(
        experience = patch.experience.or(experience),
        continuousRunAnswerMinutes = patch.continuousRunAnswerMinutes.or(continuousRunAnswerMinutes),
        axis = patch.axis.or(axis),
        targetDistanceMeters = patch.targetDistanceMeters.or(targetDistanceMeters),
        goal = patch.goal.or(goal),
        weeklyFrequency = patch.weeklyFrequency.or(weeklyFrequency),
        currentWeightKg = patch.currentWeightKg.or(currentWeightKg),
        birthYear = patch.birthYear.or(birthYear),
        defaultRunMode = patch.defaultRunMode.or(defaultRunMode),
        defaultPhonePosition = patch.defaultPhonePosition.or(defaultPhonePosition),
        autoPause = patch.autoPause.or(autoPause),
        notificationTime = patch.notificationTime.or(notificationTime),
        notificationDays = patch.notificationDays.or(notificationDays),
        friendNotificationPublic = patch.friendNotificationPublic.or(friendNotificationPublic),
        friendNotificationReceive = patch.friendNotificationReceive.or(friendNotificationReceive),
        friendSharePromptedAt = (patch.friendSharePromptedAt as? Patch.Set)?.value ?: friendSharePromptedAt,
        heightCm = patch.heightCm.or(heightCm),
        sex = patch.sex.or(sex),
        weeklyReportNotificationReceive = patch.weeklyReportNotificationReceive.or(weeklyReportNotificationReceive),
        watchConnected = patch.watchConnected.or(watchConnected),
    )

private fun <T> Patch<T>.or(current: T): T =
    when (this) {
        Patch.Keep -> current
        is Patch.Set -> value
    }

private fun UserProfile.valueOf(field: GoalChangeField): GoalChangeValue? =
    when (field) {
        GoalChangeField.AXIS -> axis?.let { GoalChangeValue.AxisValue(it) }
        GoalChangeField.GOAL -> goal?.let { GoalChangeValue.GoalValue(it) }
        GoalChangeField.WEEKLY_FREQUENCY -> weeklyFrequency?.let { GoalChangeValue.WeeklyFrequency(it) }
    }

/** 예약 값 반영. 기록 줄이기 목표는 목표 거리도 같이 바꾼다(data-model 2·3절). */
private fun UserProfile.apply(value: GoalChangeValue): UserProfile =
    when (value) {
        is GoalChangeValue.AxisValue -> {
            copy(axis = value.axis)
        }

        is GoalChangeValue.GoalValue -> {
            copy(
                goal = value.goal,
                targetDistanceMeters = if (value.goal.axis == Axis.RECORD) value.goal.distanceMeters else targetDistanceMeters,
            )
        }

        is GoalChangeValue.WeeklyFrequency -> {
            copy(weeklyFrequency = value.count)
        }
    }
