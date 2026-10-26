package com.learnrun.core.data.engagement

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.engagement.reminder.AlarmReminderScheduler
import com.learnrun.core.data.engagement.reminder.ReminderEnvironment
import com.learnrun.core.data.engagement.room.NotificationSettingsEntity
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.EngagementValidationCodes
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.ReminderPlan
import com.learnrun.core.domain.engagement.ReminderPreviewBuilder
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import java.io.IOException
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * 012 알림 설정(FR-020·FR-021·FR-026, research R12, T067). 시간·요일은 001 `user_profiles`, 켜짐·알림 기기는 `notification_settings`에
 * 한 트랜잭션으로 쓰고, 서버에는 [NotificationSettingsSyncPart]가 012 API로 보낸다. 001 ProfileRepository.patch는 쓰지 않는다.
 * 저장한 기기가 알림 기기다. 서버 설정은 동기화(앱 시작·foreground 복귀 포함)마다 다시 받는다.
 */
@Singleton
class DefaultNotificationSettingsRepository(
    private val databases: UserDatabaseProvider,
    private val api: EngagementApi,
    private val scheduler: ReminderScheduler,
    private val environment: ReminderEnvironment,
    private val sync: SyncCoordinator,
    private val exactAlarms: () -> Boolean,
) : NotificationSettingsRepository {
    @Inject
    constructor(
        databases: UserDatabaseProvider,
        api: EngagementApi,
        scheduler: AlarmReminderScheduler,
        environment: ReminderEnvironment,
        // SyncCoordinator가 012 동기화 단계를 거쳐 이 저장소를 다시 받으므로 늦게 꺼낸다.
        sync: Provider<SyncCoordinator>,
    ) : this(databases, api, scheduler, environment, DeferredSync(sync), scheduler::canScheduleExact)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(): Flow<NotificationSettingsView> =
        databases
            .observeAccount(flowOf(OFF)) { db, userId ->
                val uid = userId.toString()
                combine(
                    db.userProfileDao().observe(uid),
                    db.notificationSettingsDao().observe(uid),
                    db.reminderDao().observeSchedule(uid),
                ) { profile, row, schedule -> Triple(profile, row, schedule) }
                    .mapLatest { (profile, row, schedule) ->
                        val zone = schedule?.zoneId
                        val nextAt = zone?.let { z -> schedule.nextDisplayAt?.atZone(z) }
                        val plan = ReminderPlan(nextAt, schedule?.blockedReason)
                        val date = nextAt?.toLocalDate()
                        val kind = date?.let { environment.kindOf(it) }
                        val lookback = date?.let { environment.lookback(it) }
                        NotificationSettingsView(
                            enabled = row?.enabled ?: false,
                            time = profile?.notificationTime,
                            days = profile?.notificationDays.orEmpty(),
                            isThisDeviceNotificationDevice = row?.notificationDeviceId == environment.deviceId().toString(),
                            nextAt = nextAt,
                            blockedReason = schedule?.blockedReason,
                            exactAlarmAllowed = exactAlarms(),
                            preview = ReminderPreviewBuilder.build(plan, { kind }, { lookback }),
                        )
                    }
            }.distinctUntilChanged()

    override suspend fun save(
        enabled: Boolean,
        time: LocalTime?,
        days: Set<Int>,
    ): DomainResult<Unit> {
        if (enabled && time == null) return validation(EngagementValidationCodes.TIME_REQUIRED, "time")
        if (enabled && days.isEmpty()) return validation(EngagementValidationCodes.DAYS_REQUIRED, "days")
        val device = environment.deviceId().toString()
        val result =
            databases.write { db, userId ->
                val uid = userId.toString()
                db.transact {
                    db.userProfileDao().get(uid)?.let { profile ->
                        // 001 profile 규칙: 요일이 없으면 시간도 두지 않는다. revision은 001 동기화 값 그대로 둔다.
                        db.userProfileDao().upsert(
                            profile.copy(notificationTime = if (days.isEmpty()) null else time, notificationDays = days),
                        )
                    }
                    val current = db.notificationSettingsDao().get(uid)
                    db.notificationSettingsDao().upsert(
                        NotificationSettingsEntity(
                            userId = uid,
                            enabled = enabled,
                            notificationDeviceId = device,
                            lastSentOn = current?.lastSentOn,
                            revision = current?.revision ?: 0,
                            updatedAt = current?.updatedAt,
                            pendingMutationId = UUID.randomUUID().toString(),
                        ),
                    )
                    DomainResult.Success(Unit)
                }
            }
        if (result is DomainResult.Success) {
            scheduler.reschedule(RescheduleReason.SETTINGS_SAVED)
            sync.requestSync(SyncReason.LOCAL_CHANGE)
        }
        return result
    }

    override suspend fun refreshFromServer(): DomainResult<Unit> {
        val result = databases.write { db, userId -> pull(db, userId) }
        if (result is DomainResult.Success) scheduler.reschedule(RescheduleReason.SETTINGS_REFRESHED)
        return result
    }

    /** 저장 안 한 설정을 보낸다. 보내는 동안 다시 저장했으면 그 값은 다음 동기화에 보낸다. */
    internal suspend fun push(
        db: LearnRunDatabase,
        userId: Id,
    ) {
        val uid = userId.toString()
        val row = db.notificationSettingsDao().get(uid) ?: return
        val mutationId = row.pendingMutationId ?: return
        val profile = db.userProfileDao().get(uid)
        val response =
            api.putNotificationSettings(
                NotificationSettingsPutDto(
                    mutationId = UUID.fromString(mutationId),
                    enabled = row.enabled,
                    notificationTime = profile?.notificationTime,
                    notificationDays = profile?.notificationDays.orEmpty().sorted(),
                    notificationDeviceId = row.notificationDeviceId?.let(UUID::fromString),
                ),
            )
        val body = response.body()
        if (!response.isSuccessful || body == null) {
            Log.w(TAG, "notification-settings:put ${response.code()}")
            // 422는 다시 보내도 같은 결과다. 서버 값을 받도록 대기만 푼다.
            if (response.code() == UNPROCESSABLE) clearPending(db, uid, mutationId)
            return
        }
        db.withTransaction {
            if (db.notificationSettingsDao().get(uid)?.pendingMutationId == mutationId) apply(db, uid, body)
        }
    }

    /** 서버 설정을 받는다. 보낼 값이 남아 있으면 로컬 값을 둔다. */
    internal suspend fun pull(
        db: LearnRunDatabase,
        userId: Id,
    ): DomainResult<Unit> {
        val uid = userId.toString()
        val response =
            try {
                api.getNotificationSettings()
            } catch (_: IOException) {
                return DomainResult.Failure(DomainError.Offline)
            }
        val body = response.body()
        if (!response.isSuccessful || body == null) {
            Log.w(TAG, "notification-settings ${response.code()}")
            return DomainResult.Failure(DomainError.Unavailable())
        }
        db.withTransaction {
            if (db.notificationSettingsDao().get(uid)?.pendingMutationId == null) apply(db, uid, body)
        }
        return DomainResult.Success(Unit)
    }

    private suspend fun apply(
        db: LearnRunDatabase,
        uid: String,
        server: NotificationSettingsDto,
    ) {
        val current = db.notificationSettingsDao().get(uid)
        val lastSent = listOfNotNull(current?.lastSentOn, server.lastSentOn).maxOrNull()
        db.notificationSettingsDao().upsert(
            NotificationSettingsEntity(
                userId = uid,
                enabled = server.enabled,
                notificationDeviceId = server.notificationDeviceId?.toString(),
                lastSentOn = lastSent,
                revision = server.revision,
                updatedAt = server.updatedAt,
                pendingMutationId = null,
            ),
        )
        db.userProfileDao().get(uid)?.let {
            db.userProfileDao().upsert(
                it.copy(notificationTime = server.notificationTime, notificationDays = server.notificationDays.toSet()),
            )
        }
    }

    private suspend fun clearPending(
        db: LearnRunDatabase,
        uid: String,
        mutationId: String,
    ) {
        db.notificationSettingsDao().get(uid)?.takeIf { it.pendingMutationId == mutationId }?.let {
            db.notificationSettingsDao().upsert(it.copy(pendingMutationId = null))
        }
    }

    private fun validation(
        code: String,
        field: String,
    ): DomainResult<Unit> = DomainResult.Failure(DomainError.Validation(code, field))

    private companion object {
        const val TAG = "NotificationSettings"
        const val UNPROCESSABLE = 422
        val OFF = NotificationSettingsView(false, null, emptySet(), false, null, null, false, null)
    }
}

private class DeferredSync(
    private val sync: Provider<SyncCoordinator>,
) : SyncCoordinator {
    override fun requestSync(reason: SyncReason) = sync.get().requestSync(reason)

    override fun observeStatus(): Flow<SyncStatus> = sync.get().observeStatus()
}

/**
 * 알림 설정 올리기·받기(FR-026, T067). 012 동기화 세 번째 단계다. 받은 뒤 다시 예약해 다른 기기가 알림 기기면 이 기기 예약을 지운다.
 */
class NotificationSettingsSyncPart
    @Inject
    constructor(
        private val api: EngagementApi,
        private val repository: DefaultNotificationSettingsRepository,
    ) : EngagementSyncPart {
        override val order = EngagementSyncOrder.NOTIFICATION_SETTINGS

        override suspend fun sync(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            repository.push(db, userId)
            repository.refreshFromServer()
        }
    }
