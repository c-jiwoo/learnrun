package com.learnrun.core.data.engagement

import android.util.Log
import com.learnrun.core.domain.engagement.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 이 기기에서 세션이 끝나면 012 알림을 정리한다(T073). 로그아웃, 이 기기 계정 삭제 확정, 다른 기기에서 삭제돼 refresh가 401·403으로
 * 거절된 경우 모두 001이 토큰을 지우므로 [signedIn]이 false로 바뀌는 순간 한 번 처리한다.
 * 이 기기 예약을 취소하고 표시 중인 `run_reminder` 알림을 내린다. 서버 설정은 건드리지 않아 로그아웃해도 다른 기기 알림은 그대로다.
 */
class EngagementSessionCleanup(
    private val signedIn: Flow<Boolean>,
    private val scheduler: ReminderScheduler,
    private val cancelShown: () -> Unit,
    private val scope: CoroutineScope,
) {
    fun install() {
        scope.launch {
            var wasSignedIn = false
            signedIn.distinctUntilChanged().collect { now ->
                if (wasSignedIn && !now) clean()
                wasSignedIn = now
            }
        }
    }

    private suspend fun clean() {
        try {
            scheduler.cancelAll()
            cancelShown()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "reminder cleanup failed: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "EngagementCleanup"
    }
}
