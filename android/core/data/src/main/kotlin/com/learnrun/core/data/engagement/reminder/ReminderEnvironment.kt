package com.learnrun.core.data.engagement.reminder

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.engagement.room.ReminderLogEntity
import com.learnrun.core.domain.engagement.LookbackFinder
import com.learnrun.core.domain.engagement.LookbackItem
import com.learnrun.core.domain.engagement.LookbackRun
import com.learnrun.core.domain.engagement.NotificationSettings
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.NextRunKindReader
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.domain.stage.WeeklyProgressReader
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/**
 * 예약기와 알람 처리가 읽는 값(research R7·R10). 로그인 계정이 없으면 [settings]가 null이다.
 * 004·001 port를 그대로 읽고 012가 다시 계산하지 않는다. 테스트는 이 interface를 fake로 바꾼다.
 */
interface ReminderEnvironment {
    suspend fun settings(): NotificationSettings?

    /** 001 PermissionState의 기기 id. 알림 기기와 비교한다(FR-026). */
    suspend fun deviceId(): Id

    /** 알림 권한과 `run_reminder` 채널이 모두 허용됐는지(FR-017). */
    suspend fun notificationsAllowed(): Boolean

    suspend fun hasStage(): Boolean

    /** 004 이번 주 완료 수와 빈도. 안내가 없으면 빈도는 null이다. */
    suspend fun weekProgress(): Pair<Int, Int?>

    /** 그날 시작한 run이 하나라도 있는지(종류·완료·진행 중 무관, research R10). */
    suspend fun ranOn(date: LocalDate): Boolean

    suspend fun kindOf(date: LocalDate): RunKindOfDay?

    suspend fun lookback(date: LocalDate): LookbackItem?

    /** 발송 기록 한 행을 남기고, SENT면 마지막 발송 날짜를 올린다. */
    suspend fun record(log: ReminderLog)
}

class DefaultReminderEnvironment
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val permissions: PermissionStateProvider,
        private val notifications: ReminderNotifications,
        private val stages: StageRepository,
        private val weekly: WeeklyProgressReader,
        private val nextKind: NextRunKindReader,
        private val runs: RunRepository,
    ) : ReminderEnvironment {
        override suspend fun settings(): NotificationSettings? {
            val opened = databases.current.value ?: return null
            val db = opened.database
            val uid = opened.userId.toString()
            val profile = db.userProfileDao().get(uid)
            val row = db.notificationSettingsDao().get(uid)
            return NotificationSettings(
                userId = opened.userId,
                enabled = row?.enabled ?: false,
                time = profile?.notificationTime,
                days = profile?.notificationDays.orEmpty(),
                notificationDeviceId = row?.notificationDeviceId?.let { Id(UUID.fromString(it)) },
                lastSentOn = row?.lastSentOn,
            )
        }

        override suspend fun deviceId(): Id = permissions.observe().first().deviceId

        override suspend fun notificationsAllowed(): Boolean {
            val state = permissions.refresh()
            val granted = !state.notificationApplicable || state.notification == GrantState.GRANTED
            return granted && notifications.enabled
        }

        override suspend fun hasStage(): Boolean = stages.observe().first() != null

        override suspend fun weekProgress(): Pair<Int, Int?> {
            val progress = weekly.observeThisWeek().first()
            return (progress?.completedRuns ?: 0) to progress?.weeklyFrequency
        }

        override suspend fun ranOn(date: LocalDate): Boolean =
            runs.observePage(RunQuery(fromLocalDate = date, toLocalDate = date, limit = 1)).first().isNotEmpty()

        override suspend fun kindOf(date: LocalDate): RunKindOfDay? = nextKind.nextDefaultKind(date)

        override suspend fun lookback(date: LocalDate): LookbackItem? {
            val base = date.minusMonths(1)
            val sameDay = runs.observePage(RunQuery(fromLocalDate = base, toLocalDate = base, limit = MAX_LOOKBACK_RUNS)).first()
            return LookbackFinder.find(date) { asked ->
                sameDay
                    .filter { it.start.localDate == asked && !it.inProgress }
                    .map { LookbackRun(it.id, it.tracking.distanceMeters, it.tracking.movingMs, it.startedAt) }
            }
        }

        override suspend fun record(log: ReminderLog) {
            val opened = databases.current.value ?: return
            val db = opened.database
            val uid = opened.userId.toString()
            db.reminderDao().insertLog(
                ReminderLogEntity(
                    userId = uid,
                    deviceId = log.deviceId.toString(),
                    localDate = log.localDate,
                    scheduledFor = log.scheduledFor,
                    firedAt = log.firedAt,
                    postedAt = log.postedAt,
                    outcome = log.outcome,
                    runKindShown = log.runKindShown,
                    lookbackIncluded = log.lookbackIncluded,
                    exact = log.exact,
                    synced = false,
                ),
            )
            if (log.postedAt == null) return
            val dao = db.notificationSettingsDao()
            dao.get(uid)?.let { row ->
                val last = row.lastSentOn
                if (last == null || log.localDate.isAfter(last)) dao.upsert(row.copy(lastSentOn = log.localDate))
            }
        }

        private companion object {
            const val MAX_LOOKBACK_RUNS = 10
        }
    }
