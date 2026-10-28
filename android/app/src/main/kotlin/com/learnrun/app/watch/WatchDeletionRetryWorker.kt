package com.learnrun.app.watch

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.learnrun.core.data.watch.WatchAccountDeletionCoordinator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * 휴대폰 앱 프로세스가 없어도 워치 계정 삭제 요청을 ACK까지 다시 보낸다(013 FR-033, T047).
 *
 * - [WatchAccountDeletionCoordinator]가 tombstone이 생기거나 앱 시작 때 남아 있으면 [schedule], 모두 끝나면 [cancel]을 부른다.
 * - 작업이 돌면 앱 프로세스가 뜨고 LearnRunApplication이 ACK 수신을 다시 건다. 작업은 다시 보낸 뒤 [ACK_WAIT]까지 ACK를 기다린다.
 * - ACK를 못 받아도 실패로 두지 않는다. 다음 주기에 같은 ID로 다시 보낸다.
 */
@HiltWorker
class WatchDeletionRetryWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val coordinator: WatchAccountDeletionCoordinator,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            coordinator.retryInBackground(ACK_WAIT)
            return Result.success()
        }

        companion object {
            private const val WORK_NAME = "watch-account-deletion-retry"

            /** 다시 보내는 간격. WorkManager 주기 작업의 최소값이다. */
            val INTERVAL: Duration = Duration.ofMinutes(15)

            /** 다시 보낸 뒤 ACK를 기다리는 시간(초안 값). */
            val ACK_WAIT: Duration = Duration.ofSeconds(30)

            fun schedule(context: Context) {
                val request = PeriodicWorkRequestBuilder<WatchDeletionRetryWorker>(INTERVAL.toMillis(), TimeUnit.MILLISECONDS).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }

            fun cancel(context: Context) {
                WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            }
        }
    }
