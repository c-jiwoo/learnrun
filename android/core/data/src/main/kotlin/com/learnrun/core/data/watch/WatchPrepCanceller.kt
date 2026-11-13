package com.learnrun.core.data.watch

import android.util.Log
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchPrepCancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * 휴대폰에서 워치 연결 의도가 꺼지면(설정 "연결 해제") 워치에 보관된 "워치만" 준비값을 거두라고 알린다(S15P31E104-598, QA 5차 F62).
 *
 * - 앱을 켤 때의 첫 값은 보내지 않고, 같은 계정에서 켜져 있던 연결이 꺼지는 순간에만 한 번 보낸다.
 * - 계정이 바뀌며 연결 의도가 꺼지는 것은 사용자가 끊은 것이 아니라 보내지 않는다. 다른 계정의 준비값은 워치가 계정 확인으로 따로 지운다.
 * - "워치로 보내기" 뒤 휴대폰에서 홈으로 나가는 것은 워치만 러닝의 정상 흐름이라 보내지 않는다.
 * - 연결 해제는 설정 워치 화면에서 하고, 그 화면이 워치 연결 상태를 구독하고 있어 보낼 워치(node)를 안다.
 *   그래도 보내지 못하면(워치 꺼짐·멀리 있음) 로그만 남기고 다시 시도하지 않는다. 워치는 새 준비를 받으면 이전 준비값을 바꾼다.
 */
class WatchPrepCanceller(
    private val links: WatchLinkStore,
    private val outbox: WatchMessageOutbox,
    private val scope: CoroutineScope,
) {
    fun start() {
        var previous: Pair<String?, Boolean>? = null
        links
            .observe()
            .map { it.owner to it.linked }
            .distinctUntilChanged()
            .onEach { current ->
                val before = previous
                previous = current
                val unlinkedBySameOwner = before != null && before.second && !current.second && before.first == current.first
                if (unlinkedBySameOwner) send()
            }.launchIn(scope)
    }

    private suspend fun send() {
        val result =
            try {
                outbox.send(WatchPrepCancel())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DomainResult.Failure(DomainError.Unavailable())
            }
        if (result is DomainResult.Failure) {
            try {
                Log.w(TAG, "watch prep cancel not sent: ${result.error.javaClass.simpleName}")
            } catch (_: RuntimeException) {
                // 단위 테스트(android.jar 대역)에서는 Log가 없다.
            }
        }
    }

    private companion object {
        const val TAG = "WatchPrepCanceller"
    }
}
