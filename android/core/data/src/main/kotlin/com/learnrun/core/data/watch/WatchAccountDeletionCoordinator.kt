package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.PendingWatchDeletion
import com.learnrun.core.domain.watch.WatchDeletionState
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.util.logging.Logger

/** 특정 node로 메시지를 보낸다. 삭제 요청은 지금 활성인 워치가 아니라 tombstone이 가리키는 node로 보낸다. */
fun interface WatchNodeOutbox {
    suspend fun sendTo(
        nodeId: String,
        message: WatchMessage,
    ): DomainResult<Unit>
}

/**
 * 계정 삭제 뒤 워치 보관값 삭제 요청을 ACK까지 재전송한다(013 T047, FR-033, contracts/watch-transfer.md 6절).
 *
 * - 001 계정 삭제가 확정되면 [onAccountDeleted]가 마지막으로 연결을 확인한 워치 node로 tombstone을 남긴다. 첫 전송은 [scope]에서 따로 보내
 *   계정 삭제 완료(토큰·자격 증명 정리)가 워치 응답을 기다리지 않는다.
 *   워치를 한 번도 연결한 적이 없으면 아무것도 남기지 않는다.
 * - 워치가 꺼져 있거나 보내지 못하면 tombstone을 `PENDING`으로 두고 재연결마다, 그리고 30초부터 두 배씩 10분까지 늦춰 같은 ID로 다시 보낸다.
 * - 워치가 같은 ID로 ACK하면 그때만 tombstone을 지운다. 다른 ID의 ACK는 무시한다.
 * - tombstone이 있는 동안만 연결 상태를 구독한다. 없을 때는 폴링을 켜지 않는다.
 * - 앱 프로세스가 없어도 재시도하도록 tombstone 유무를 [onPendingChanged]로 알린다. app이 이 값으로 주기 작업을 예약·취소하고,
 *   작업은 [retryInBackground]를 부른다. 프로세스가 없어 ACK를 놓쳐도 워치는 같은 ID에 같은 결과로 다시 ACK한다.
 */
class WatchAccountDeletionCoordinator(
    private val store: PendingWatchDeletionStore,
    private val outbox: WatchNodeOutbox,
    private val inbox: WatchMessageInbox,
    // 삭제 요청을 보낼 워치 node. 삭제 시점에 꺼져 있어도 마지막으로 연결한 node를 준다.
    private val targetNode: () -> String?,
    // 워치가 다시 연결될 때마다 한 번 낸다.
    private val reconnects: Flow<Unit>,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val onPendingChanged: (Boolean) -> Unit = {},
    private val ids: IdGenerator = RandomIdGenerator,
    private val firstRetry: Duration = FIRST_RETRY,
    private val maxRetry: Duration = MAX_RETRY,
) {
    private val mutex = Mutex()

    // 프로세스 안의 재시도 횟수. tombstone에는 넣지 않으므로 다시 뜨면 30초부터 센다.
    private val attempts = mutableMapOf<Id, Int>()
    private val pendingState = MutableStateFlow(hasPending())

    fun hasPending(): Boolean = store.all().any { it.state == WatchDeletionState.PENDING }

    /** 앱 프로세스 밖에서 깨운 주기 작업이 부른다. 다시 보내고 [ackWait]까지 ACK를 기다린다. 남은 tombstone이 없으면 true다. */
    suspend fun retryInBackground(ackWait: Duration): Boolean {
        if (!hasPending()) return true
        guarded { flush(force = true) }
        withTimeoutOrNull(ackWait.toMillis()) { pendingState.first { !it } }
        return !hasPending()
    }

    /** 001 계정 삭제가 확정되고 기기 기록을 지운 뒤 부른다. */
    suspend fun onAccountDeleted() {
        val node = targetNode()
        if (node == null) {
            logger.info("연결한 워치가 없어 삭제 요청을 남기지 않는다")
            return
        }
        mutex.withLock {
            if (store.all().any { it.targetNodeId == node && it.state == WatchDeletionState.PENDING }) return@withLock
            when (val created = PendingWatchDeletion.create(ids.newId(), node, clock.now())) {
                is DomainResult.Success -> {
                    store.save(created.value)
                    pendingState.value = true
                }

                is DomainResult.Failure -> {
                    logger.warning("삭제 요청을 만들지 못했다: ${created.error}")
                }
            }
        }
        scope.launch { guarded { flush(force = true) } }
    }

    /** 보낼 때가 된 tombstone을 보낸다. [force]면 다음 시도 시각을 무시한다(재연결). 보낸 개수를 돌려준다. */
    suspend fun flush(force: Boolean = false): Int =
        mutex.withLock {
            val now = clock.now()
            var sent = 0
            for (pending in store.all()) {
                if (pending.state != WatchDeletionState.PENDING) continue
                if (!force && pending.nextAttemptAt.isAfter(now)) continue
                val result = outbox.sendTo(pending.targetNodeId, pending.command())
                if (result is DomainResult.Success) sent++ else logger.info("워치 삭제 요청 전송 실패: $result")
                val attempt = (attempts[pending.deletionRequestId] ?: 0) + 1
                attempts[pending.deletionRequestId] = attempt
                val wait = minOf(firstRetry.multipliedBy(1L shl (attempt - 1).coerceAtMost(10)), maxRetry)
                pending.reschedule(now.plus(wait)).let { if (it is DomainResult.Success) store.save(it.value) }
            }
            sent
        }

    /** 워치가 보낸 삭제 ACK. 같은 ID의 tombstone만 끝낸다. */
    suspend fun onAck(ack: AccountDeletionAck) =
        mutex.withLock {
            store.all().filter { it.deletionRequestId == ack.deletionRequestId }.forEach { pending ->
                if (pending.acknowledge(ack) is DomainResult.Success) {
                    store.remove(pending.deletionRequestId)
                    attempts.remove(pending.deletionRequestId)
                }
            }
            pendingState.value = hasPending()
        }

    /** 앱 시작 때 한 번 부른다. ACK 수신, 재연결 재전송, 주기 재시도를 건다. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun install() {
        inbox
            .messages()
            .retryWhen { cause, attempt ->
                logger.warning("워치 삭제 ACK 수신 실패: ${cause.javaClass.simpleName}")
                delay(minOf(RESUBSCRIBE_DELAY_MS shl attempt.toInt().coerceAtMost(5), RESUBSCRIBE_MAX_MS))
                true
            }.filterIsInstance<AccountDeletionAck>()
            .onEach { ack -> guarded { onAck(ack) } }
            .launchIn(scope)
        pendingState
            .onEach { pending -> guarded { onPendingChanged(pending) } }
            .launchIn(scope)
        pendingState
            .flatMapLatest { pending -> if (pending) reconnects else emptyFlow() }
            .onEach { guarded { flush(force = true) } }
            .launchIn(scope)
        scope.launch {
            while (isActive) {
                delay(firstRetry.toMillis())
                if (hasPending()) guarded { flush() }
            }
        }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 삭제 요청 처리 실패: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        val FIRST_RETRY: Duration = Duration.ofSeconds(30)
        val MAX_RETRY: Duration = Duration.ofMinutes(10)
        private const val RESUBSCRIBE_DELAY_MS = 1_000L
        private const val RESUBSCRIBE_MAX_MS = 30_000L
        private val logger = Logger.getLogger(WatchAccountDeletionCoordinator::class.java.name)
    }
}
