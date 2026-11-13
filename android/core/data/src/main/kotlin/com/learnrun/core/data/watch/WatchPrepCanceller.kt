package com.learnrun.core.data.watch

import com.learnrun.core.domain.watch.WatchPrepCancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * 휴대폰에서 워치 연결 의도가 꺼지면(설정 "연결 해제") 워치에 보관된 "워치만" 준비값을 거두라고 알린다(S15P31E104-598, QA 5차 F62).
 *
 * - 앱을 켤 때의 첫 값은 보내지 않고, 켜져 있던 연결이 꺼지는 순간에만 한 번 보낸다.
 * - "워치로 보내기" 뒤 휴대폰에서 홈으로 나가는 것은 워치만 러닝의 정상 흐름이라 보내지 않는다.
 * - 보내지 못해도(워치 꺼짐·멀리 있음) 다시 시도하지 않는다. 워치는 계정이 바뀌거나 새 준비를 받으면 이전 준비값을 바꾼다.
 */
class WatchPrepCanceller(
    private val links: WatchLinkStore,
    private val outbox: WatchMessageOutbox,
    private val scope: CoroutineScope,
) {
    fun start() {
        links
            .observe()
            .map { it.linked }
            .distinctUntilChanged()
            .drop(1)
            .filter { linked -> !linked }
            .onEach {
                try {
                    outbox.send(WatchPrepCancel())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Unit
                }
            }.launchIn(scope)
    }
}
