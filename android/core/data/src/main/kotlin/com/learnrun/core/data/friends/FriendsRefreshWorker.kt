package com.learnrun.core.data.friends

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
import com.learnrun.core.domain.friends.FriendRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * 친구 요청 알림을 받으면 `GET /me/friends`로 Room을 갱신한다(T051, fcm-messages.md "앱 수신 처리" 6). 실패해도 다음에 친구 탭을 열 때
 * 다시 받으므로 재시도하지 않는다.
 */
@HiltWorker
class FriendsRefreshWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val friends: FriendRepository,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            friends.refresh()
            return Result.success()
        }
    }

/** [FriendPushHandler]가 거는 친구 목록 갱신 작업. 테스트는 호출만 센다. */
fun interface FriendsRefreshScheduler {
    fun enqueue()
}

/** expedited unique work `friends-refresh`(REPLACE). quota가 없으면 일반 작업으로 돈다. */
class WorkManagerFriendsRefreshScheduler(
    private val context: Context,
) : FriendsRefreshScheduler {
    override fun enqueue() {
        val request =
            OneTimeWorkRequestBuilder<FriendsRefreshWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val WORK_NAME = "friends-refresh"
    }
}
