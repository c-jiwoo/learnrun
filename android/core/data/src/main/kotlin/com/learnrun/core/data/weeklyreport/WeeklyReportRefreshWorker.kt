package com.learnrun.core.data.weeklyreport

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * 주간 리포트 알림을 받으면 증분 조회로 Room을 채운다(T074). 알림을 눌렀을 때 상세가 바로 보이고 목록에 "새 리포트"가 붙게 한다. 실패해도
 * 다음 동기화 때 다시 받으므로 재시도하지 않는다.
 */
@HiltWorker
class WeeklyReportRefreshWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val reports: WeeklyReportRepository,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            reports.syncChanges()
            return Result.success()
        }
    }

/** [WeeklyReportPushHandler]가 거는 `syncChanges` 작업. 테스트는 호출만 센다. */
fun interface WeeklyReportRefreshScheduler {
    fun enqueue()
}

/** expedited unique work `weekly-report-refresh`(REPLACE). quota가 없으면 일반 작업으로 돈다. */
class WorkManagerWeeklyReportRefreshScheduler(
    private val context: Context,
) : WeeklyReportRefreshScheduler {
    override fun enqueue() {
        val request =
            OneTimeWorkRequestBuilder<WeeklyReportRefreshWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val WORK_NAME = "weekly-report-refresh"
    }
}
