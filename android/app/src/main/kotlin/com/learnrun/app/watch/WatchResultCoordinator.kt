package com.learnrun.app.watch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.app.MainActivity
import com.learnrun.app.R
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.logging.Logger

/**
 * 워치에서 넘어온 기록의 후처리와 결과 화면 연결(013 US6, T043, contracts/watch-transfer.md 5절).
 *
 * - 저장 뒤 009 [PendingReportFinalizer]로 DEM GAP·008 피로·판정·004 요청을 한 번에 돌린다. 소속 주는 001에 저장된 snapshot 값이다.
 * - 결과 알림을 띄우고(FR-026) 아직 보지 않은 결과를 남겨 둔다. 달리는 중이거나 이어 달리기 질문, 측정 후 선택이 있으면 그것을 먼저
 *   보여 주고, 앱이 앞에 올 때 006 "화면 밖에서 끝난 run" 경로로 결과 화면을 연다.
 */
class WatchResultCoordinator(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val finalizer: PendingReportFinalizer,
    private val holder: ActiveRunSessionHolder,
    private val controller: RunSessionController,
    private val assessment: AssessmentRepository?,
) {
    private val mutex = Mutex()

    suspend fun onImported(runId: RunId) {
        // 종료 처리 중에 프로세스가 죽어도 결과를 보여 줄 수 있게 먼저 남긴다(FR-026).
        mutex.withLock { prefs.edit().putStringSet(KEY_PENDING, pending() + runId.toString()).apply() }
        try {
            finalizer.finalize(runId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 기록 종료 처리 실패: ${e.javaClass.simpleName}")
        }
        notify(runId)
        showIfIdle()
    }

    /** 앱이 앞에 올 때 부른다. 보여 줄 결과가 있고 다른 화면이 먼저가 아니면 결과로 보낸다. */
    suspend fun showIfIdle() =
        mutex.withLock {
            val next = pending().firstOrNull() ?: return@withLock
            if (holder.snapshot.value != null || holder.finishedRun.value != null) return@withLock
            if (controller.observeRecovery().first() != null) return@withLock
            if (assessment?.observePending()?.first() != null) return@withLock
            val runId = Id(UUID.fromString(next))
            prefs.edit().putStringSet(KEY_PENDING, pending() - next).apply()
            holder.markFinished(runId)
        }

    private fun pending(): Set<String> = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty()

    private fun notify(runId: RunId) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.watch_result_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val open =
            PendingIntent.getActivity(
                context,
                runId.hashCode(),
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(context.getString(R.string.watch_result_title))
                .setContentText(context.getString(R.string.watch_result_body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            Unit
        }
    }

    companion object {
        const val PREFS_NAME = "watch_results"
        private const val KEY_PENDING = "pending"
        private const val CHANNEL_ID = "learnrun_watch_result"
        private const val NOTIFICATION_ID = 1306
        private val logger = Logger.getLogger(WatchResultCoordinator::class.java.name)
    }
}
