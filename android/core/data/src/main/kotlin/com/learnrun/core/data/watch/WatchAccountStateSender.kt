package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchAccountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.logging.Logger

/**
 * phone에 로그인한 계정을 워치에 알린다(S15P31E104-415). 워치는 다른 계정이 보낸 준비값을 지운다.
 * 계정이 바뀔 때와 워치가 다시 연결될 때 보낸다. 연결된 채 보내기에 실패하면 간격을 늘려 몇 번 다시 보내고, 끝내 못 보내면 다음 연결 때 보낸다.
 * [accounts]는 토큰 기준 계정을 쓴다. 앱을 켤 때 계정 DB가 열리기 전 잠깐의 null로 같은 계정 준비값을 지우지 않게 한다.
 */
class WatchAccountStateSender(
    private val outbox: WatchMessageOutbox,
    private val accounts: Flow<Id?>,
    private val connected: Flow<Boolean>,
    // 정말 로그아웃했는지 다시 확인한다. 토큰 저장소는 Keystore 일시 오류(부팅 직후 등)에도 잠깐 null을 낸다.
    private val signedOut: () -> Boolean = { true },
) {
    fun install(scope: CoroutineScope) {
        scope.launch {
            combine(accounts.distinctUntilChanged(), connected.distinctUntilChanged()) { owner, online -> owner to online }
                .collectLatest { (owner, online) ->
                    // 로그아웃(null)을 보내면 워치가 준비값을 지운다. 일시적인 null이면 보내지 않고 토큰을 다시 읽은 값을 기다린다.
                    if (online && (owner != null || signedOut())) sendWithRetry(owner)
                }
        }
    }

    // 계정이나 연결이 바뀌면 collectLatest가 이 재시도를 취소하고 새 값으로 다시 시작한다.
    private suspend fun sendWithRetry(owner: Id?) {
        RETRY_DELAYS_MS.forEach { wait ->
            if (send(owner)) return
            delay(wait)
        }
        send(owner)
    }

    private suspend fun send(owner: Id?): Boolean {
        val result =
            try {
                outbox.send(WatchAccountState(owner))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DomainResult.Failure(com.learnrun.core.domain.common.DomainError.Offline)
            }
        if (result is DomainResult.Failure) logger.info("워치에 계정 상태를 보내지 못했다: ${result.error}")
        return result is DomainResult.Success
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchAccountStateSender::class.java.name)

        // 처음 실패 뒤 다시 보내기 전 대기(초안 값). 모두 실패하면 다음 연결·계정 변경 때 보낸다.
        val RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 15_000L)
    }
}
