package com.learnrun.app.watch

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.watch.BackfillOutcome
import com.learnrun.core.data.watch.WatchBackfillCoordinator
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.logging.Logger

/**
 * 종료 10분 뒤 한 번 더 심박 공백을 채운다(013 US3-4, T026). 삼성 헬스가 Health Connect로 늦게 넘기는 값을 받기 위해서다.
 * 앱이 앞에 없을 수 있어 Health Connect 백그라운드 읽기 권한이 없으면 건너뛰고 다음 앱 실행 때 다시 본다.
 * Health Connect 조회나 저장이 실패하면 [RETRY_BACKOFF] 뒤 [MAX_ATTEMPTS]번까지 다시 시도한다. 그래도 안 되면 다음 앱 실행 때 본다.
 */
@HiltWorker
class WatchSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val coordinator: WatchBackfillCoordinator,
        private val permissions: HealthConnectPermissionStore,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val runId = inputData.getString(KEY_RUN_ID)?.let { Id(UUID.fromString(it)) } ?: return Result.success()
            val outcome =
                try {
                    if (permissions.refresh().background != GrantState.GRANTED) return Result.success()
                    coordinator.backfill(runId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warning("워치 심박 보충 worker 실패: ${e.javaClass.simpleName}")
                    BackfillOutcome.FAILED
                }
            return if (outcome == BackfillOutcome.FAILED && runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.success()
        }

        companion object {
            private const val KEY_RUN_ID = "runId"
            private val logger = Logger.getLogger(WatchSyncWorker::class.java.name)

            /** 종료 뒤 다시 볼 때까지 기다리는 시간(초안 값). */
            val RETRY_DELAY: Duration = Duration.ofMinutes(10)

            /** 실패 뒤 다시 시도하기까지 기다리는 시간(초안 값). WorkManager가 시도마다 두 배로 늘린다. */
            val RETRY_BACKOFF: Duration = Duration.ofMinutes(5)

            /** 첫 시도를 포함한 최대 시도 횟수(초안 값). */
            const val MAX_ATTEMPTS = 3

            fun enqueue(
                context: Context,
                runId: RunId,
            ) {
                val request =
                    OneTimeWorkRequestBuilder<WatchSyncWorker>()
                        .setInitialDelay(RETRY_DELAY.toMillis(), TimeUnit.MILLISECONDS)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_BACKOFF.toMillis(), TimeUnit.MILLISECONDS)
                        .setInputData(workDataOf(KEY_RUN_ID to runId.toString()))
                        .build()
                WorkManager.getInstance(context).enqueueUniqueWork("watch-backfill-$runId", ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
