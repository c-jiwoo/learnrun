package com.learnrun.app.watch

import android.os.SystemClock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import java.time.Duration

/**
 * 화면 잠금·짧은 앱 전환으로 같은 Health Connect 읽기가 반복되지 않도록 3분 간격을 둔다.
 * 체중·심박은 각각 인스턴스를 쓴다. 계정이나 해당 읽기 권한이 바뀌면 바로 다시 읽는다.
 * 단조 시계를 쓰며, 실패한 시도에도 간격을 적용한다. 호출은 각 Startup의 수집 코루틴에서 직렬로 한다.
 */
class AppOpenSyncGate(
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val readPermission: suspend () -> GrantState,
) {
    private var lastAccount: Id? = null
    private var lastPermission: GrantState? = null
    private var lastAttemptMillis: Long? = null

    suspend fun shouldSync(account: Id): Boolean {
        val permission = readPermission()
        val now = elapsedRealtime()
        val last = lastAttemptMillis
        if (account == lastAccount && permission == lastPermission && last != null && now - last < MIN_INTERVAL_MILLIS) {
            return false
        }
        lastAccount = account
        lastPermission = permission
        lastAttemptMillis = now
        return permission == GrantState.GRANTED
    }

    companion object {
        val MIN_INTERVAL_MILLIS: Long = Duration.ofMinutes(3).toMillis()
    }
}
