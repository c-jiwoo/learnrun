package com.learnrun.core.data.engagement.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.engagement.ReminderContext
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.engagement.ReminderPhrases
import com.learnrun.core.domain.engagement.ReminderPlanner
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.stage.RunKindOfDay
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Optional
import javax.inject.Inject

/**
 * 알람이 울린 순간의 처리(research R10, T056). 조건을 확인해 알림을 띄우거나 건너뛰고, 울릴 때마다 결과를 한 행 남긴 뒤 다음 알람을 건다.
 * 제목은 004가 정한 그날의 달리기 종류, 본문은 돌아보기가 있을 때만이다. 알림을 누르면 005 시작 화면으로 간다(FR-018).
 * 앱 프로세스가 없을 때 울리면 계정 DB가 닫혀 있으므로 마지막 로그인 계정 DB를 먼저 연다(S15P31E104-431). 로그아웃 상태면 알림도 기록도 없다.
 */
class ReminderAlarmHandler
    @Inject
    constructor(
        private val accounts: Optional<StoredAccountOpener>,
        private val environment: ReminderEnvironment,
        private val notifications: ReminderNotifications,
        private val scheduler: ReminderScheduler,
        private val clock: Clock,
    ) {
        suspend fun handle(
            scheduledFor: Instant,
            exact: Boolean,
        ): ReminderOutcome {
            val firedAt = clock.now()
            accounts.openWithinReceiverLimit()
            val zone = clock.zoneId()
            val settings = environment.settings()
            val deviceId = environment.deviceId()
            val today = firedAt.atZone(zone).toLocalDate()
            val (completed, frequency) = environment.weekProgress()
            val decision =
                ReminderPlanner.decide(
                    ReminderContext(
                        active = settings != null && settings.enabled && settings.notificationDeviceId == deviceId,
                        days = settings?.days.orEmpty(),
                        scheduledFor = scheduledFor,
                        firedAt = firedAt,
                        zone = zone,
                        permissionGranted = environment.notificationsAllowed(),
                        hasStage = environment.hasStage(),
                        lastSentOn = settings?.lastSentOn,
                        ranToday = environment.ranOn(today),
                        weekCompleted = completed,
                        weekFrequency = frequency,
                    ),
                )
            var kind: RunKindOfDay? = null
            var lookbackIncluded = false
            var postedAt: Instant? = null
            if (decision.outcome == ReminderOutcome.SENT) {
                kind = environment.kindOf(today) ?: RunKindOfDay.MAINTENANCE
                val lookback = environment.lookback(today)
                lookbackIncluded = lookback != null
                notifications.show(ReminderPhrases.title(kind), lookback?.text)
                postedAt = clock.now()
            }
            if (settings != null) {
                environment.record(
                    ReminderLog(
                        userId = settings.userId,
                        deviceId = deviceId,
                        localDate = decision.localDate,
                        scheduledFor = scheduledFor,
                        firedAt = firedAt,
                        postedAt = postedAt,
                        outcome = decision.outcome,
                        runKindShown = kind,
                        lookbackIncluded = lookbackIncluded,
                        exact = exact,
                    ),
                )
            }
            scheduler.reschedule(RescheduleReason.ALARM_FIRED)
            return decision.outcome
        }
    }

/** AlarmManager가 부르는 receiver. 처리는 [ReminderAlarmHandler]가 하고 여기서는 goAsync로 끝을 기다린다. */
@AndroidEntryPoint
class ReminderAlarmReceiver : BroadcastReceiver() {
    @Inject
    lateinit var handler: ReminderAlarmHandler

    @Inject
    lateinit var scheduler: AlarmReminderScheduler

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_FIRE) return
        val scheduledFor = Instant.ofEpochMilli(intent.getLongExtra(EXTRA_SCHEDULED_FOR, System.currentTimeMillis()))
        val pending = goAsync()
        scope.launch {
            try {
                handler.handle(scheduledFor, scheduler.canScheduleExact())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reminder failed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.learnrun.engagement.REMINDER_FIRE"
        const val EXTRA_SCHEDULED_FOR = "scheduled_for"
        private const val TAG = "ReminderAlarm"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
