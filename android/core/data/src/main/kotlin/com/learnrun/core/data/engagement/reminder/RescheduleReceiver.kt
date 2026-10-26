package com.learnrun.core.data.engagement.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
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

/**
 * 부팅·시각 변경·시간대 변경·앱 업데이트·정확한 알람 권한 변경 뒤 다시 예약한다(research R7, T057).
 * 꺼져 있던 동안 지난 알림은 늦게 보내지 않는다. 다음 선택 요일로만 건다(spec Edge Cases).
 * 시각·시간대 변경은 시스템 broadcast라 Hilt Application이 아닌 Robolectric 테스트에도 들어온다. `@AndroidEntryPoint`는 그때 예외를
 * 던지므로 Hilt Application일 때만 EntryPoint로 예약기를 꺼낸다.
 */
class RescheduleReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SchedulerEntryPoint {
        fun scheduler(): ReminderScheduler
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val reason = reasonOf(intent.action) ?: return
        val app = context.applicationContext
        if (app !is GeneratedComponentManager<*>) return
        val scheduler = EntryPointAccessors.fromApplication(app, SchedulerEntryPoint::class.java).scheduler()
        val pending = goAsync()
        scope.launch {
            try {
                scheduler.reschedule(reason)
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
