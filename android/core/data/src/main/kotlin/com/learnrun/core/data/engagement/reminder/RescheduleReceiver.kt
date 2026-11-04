package com.learnrun.core.data.engagement.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dagger.hilt.internal.GeneratedComponentManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Optional
import javax.inject.Inject

/**
 * 시스템 broadcast로 다시 예약한다. 부팅 직후처럼 화면 없이 receiver만 뜬 프로세스는 계정 DB가 닫혀 있으므로
 * 마지막 로그인 계정 DB를 먼저 연다(S15P31E104-431). 로그아웃·계정 삭제 상태면 열지 않고, 예약기는 남은 알람만 지운다.
 */
class SystemEventRescheduler
    @Inject
    constructor(
        private val accounts: Optional<StoredAccountOpener>,
        private val scheduler: ReminderScheduler,
    ) {
        suspend fun reschedule(reason: RescheduleReason) {
            accounts.openWithinReceiverLimit()
            scheduler.reschedule(reason)
        }
    }

/**
 * receiver의 goAsync 안에서 계정 DB를 연다. 로그인·로그아웃이 같은 잠금을 오래 잡고 있으면 [ACCOUNT_OPEN_TIMEOUT_MS] 뒤 기다리지 않고 진행한다.
 * 그때는 잠금을 잡은 로그인·로그아웃이 예약을 다시 맞춘다.
 */
internal suspend fun Optional<StoredAccountOpener>.openWithinReceiverLimit(): Boolean {
    // 계정 저장소가 없는 그래프(wear)는 열지 않는다.
    val opener = orElse(null) ?: return false
    return withTimeoutOrNull(ACCOUNT_OPEN_TIMEOUT_MS) { opener.openStoredAccount() } ?: false
}

// BroadcastReceiver는 10초 안에 끝내야 한다. DB 열기에 쓰는 시간은 그 절반으로 둔다.
internal const val ACCOUNT_OPEN_TIMEOUT_MS = 5_000L

/**
 * 부팅·시각 변경·시간대 변경·앱 업데이트·정확한 알람 권한 변경 뒤 다시 예약한다(research R7, T057).
 * 꺼져 있던 동안 지난 알림은 늦게 보내지 않는다. 다음 선택 요일로만 건다(spec Edge Cases).
 * 시각·시간대 변경은 시스템 broadcast라 Hilt Application이 아닌 Robolectric 테스트에도 들어온다. `@AndroidEntryPoint`는 그때 예외를
 * 던지므로 Hilt Application일 때만 EntryPoint로 [SystemEventRescheduler]를 꺼낸다.
 */
class RescheduleReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SchedulerEntryPoint {
        fun rescheduler(): SystemEventRescheduler
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val reason = reasonOf(intent.action) ?: return
        val app = context.applicationContext
        if (app !is GeneratedComponentManager<*>) return
        val rescheduler = EntryPointAccessors.fromApplication(app, SchedulerEntryPoint::class.java).rescheduler()
        val pending = goAsync()
        scope.launch {
            try {
                rescheduler.reschedule(reason)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reschedule failed: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderReschedule"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun reasonOf(action: String?): RescheduleReason? =
            when (action) {
                Intent.ACTION_BOOT_COMPLETED -> RescheduleReason.BOOT
                Intent.ACTION_TIME_CHANGED -> RescheduleReason.TIME_CHANGED
                Intent.ACTION_TIMEZONE_CHANGED -> RescheduleReason.ZONE_CHANGED
                Intent.ACTION_MY_PACKAGE_REPLACED -> RescheduleReason.PACKAGE_REPLACED
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> RescheduleReason.EXACT_ALARM_PERMISSION_CHANGED
                else -> null
            }
    }
}
