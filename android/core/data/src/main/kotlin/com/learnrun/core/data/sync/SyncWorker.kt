package com.learnrun.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration

/**
 * 네트워크가 있을 때 outbox를 한 번 보내는 작업(research 5절). 재시도 시각은 [SyncCoordinatorImpl]이 정해 다시 예약하므로
 * 늘 success로 끝낸다. 예약한 계정과 지금 열린 계정이 다르면 아무것도 보내지 않는다.
 */
@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val coordinator: SyncCoordinatorImpl,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            inputData
                .getString(KEY_USER_ID)
                ?.let { Id.parse(it).getOrNull() }
                ?.let { coordinator.syncFor(it) }
            return Result.success()
        }

        companion object {
            const val KEY_USER_ID = "userId"
        }
    }

/**
 * WorkManager one-time unique work로 예약한다. 주기 작업은 최소 15분이라 쓰지 않는다.
 * - 바로 보낼 요청은 계정별 이름 하나에 KEEP으로 두어 대기 중인 작업을 중복으로 만들지 않는다.
 * - backoff 재시도는 다른 이름에 REPLACE로 두어 가장 최근에 정한 시각 하나만 남긴다.
 */
class WorkManagerSyncScheduler(
    private val context: Context,
) : SyncScheduler {
    override fun enqueue(
        userId: Id,
        delay: Duration,
    ) {
        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delay)
                .setInputData(workDataOf(SyncWorker.KEY_USER_ID to userId.toString()))
                .build()
        val workManager = WorkManager.getInstance(context)
        if (delay.isZero) {
            workManager.enqueueUniqueWork(immediateName(userId), ExistingWorkPolicy.KEEP, request)
        } else {
            workManager.enqueueUniqueWork(retryName(userId), ExistingWorkPolicy.REPLACE, request)
        }
    }

    override fun cancel(userId: Id) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(immediateName(userId))
        workManager.cancelUniqueWork(retryName(userId))
    }

    private fun immediateName(userId: Id) = "learnrun-sync-$userId"

    private fun retryName(userId: Id) = "learnrun-sync-retry-$userId"
}
