package com.learnrun.wear.connection

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchRecordChunks
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.util.logging.Logger

/**
 * 끝낸 WATCH 기록을 phone에 보내고 저장 ACK 뒤 지운다(013 US6, T042, contracts/watch-transfer.md 4절).
 *
 * - 미전송 기록이 여러 개면 시작 시각 오름차순으로 보낸다. 큰 기록은 [WatchRecordChunks]로 나눠 보낸다.
 *   조각 하나라도 실패하면 거기서 멈추고 다음 시도 시각을 지수 backoff로 미룬다.
 *   앞 기록이 다음 시도 시각을 기다리는 동안에는 뒤 기록도 보내지 않는다. 달린 순서를 지키기 위해서다.
 * - phone의 SAVED ACK를 받은 뒤에만 원본을 지운다. REJECTED는 다시 보내지 않고 기록은 남겨 요약을 계속 보여 준다.
 * - 보내기와 ACK 처리는 같은 mutex 안에서 해 지운 기록을 다시 쓰지 않는다.
 * - 재연결·주기·종료 때 [flush]를 부른다. 보내는 동안에도 사용자는 워치 요약을 볼 수 있다.
 */
class WearRunTransferSender(
    private val outbox: WearPhoneOutbox,
    private val store: StoredWatchRunStore,
    private val clock: Clock,
    private val firstRetry: Duration = FIRST_RETRY,
    private val maxRetry: Duration = MAX_RETRY,
    private val maxMessageBytes: Int = WatchRecordChunks.MAX_BYTES,
) {
    private val mutex = Mutex()

    fun hasPending(): Boolean = pending().isNotEmpty()

    /** 보낸 기록 개수를 돌려준다. 다음 시도 시각이 아직 안 된 기록을 만나면 거기서 멈춘다. */
    suspend fun flush(force: Boolean = false): Int =
        mutex.withLock {
            var sent = 0
            val now = clock.now()
            for (run in pending()) {
                if (!force && run.nextTransferAt?.isAfter(now) == true) return@withLock sent
                // 공용 Tracking DTO가 maxContinuousDistanceMeters까지 전달한다. 결과 판정 자료를 여기서 다시 계산하지 않는다.
                val record = run.toRecord() ?: continue
                val ok =
                    try {
                        WatchRecordChunks.split(record, maxMessageBytes).forEach { outbox.send(it) }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        store.get(run.runId)?.let { store.save(backoff(it, now, e.javaClass.simpleName)) }
                        false
                    }
                if (!ok) return@withLock sent
                // 보내는 사이 ACK로 지워졌으면 다시 쓰지 않는다.
                store.get(run.runId)?.takeIf { it.state == StoredWatchRunState.COMPLETED }?.let {
                    store.save(it.copy(state = StoredWatchRunState.TRANSFER_PENDING))
                }
                sent++
            }
            sent
        }

    /** phone 저장 ACK. SAVED면 원본을 지우고, REJECTED면 다시 보내지 않는다. */
    suspend fun onAck(ack: WatchRunRecordAck) =
        mutex.withLock {
            val run = store.get(ack.runId) ?: return@withLock
            when (ack.result) {
                WatchRecordAckResult.SAVED -> {
                    store.delete(ack.runId)
                }

                WatchRecordAckResult.REJECTED -> {
                    logger.warning("phone이 워치 기록을 거절했다: ${ack.runId}")
                    store.save(run.copy(rejected = true, lastTransferError = "REJECTED"))
                }
            }
        }

    private fun pending(): List<StoredWatchRun> =
        store
            .list()
            .filter { it.state == StoredWatchRunState.COMPLETED || it.state == StoredWatchRunState.TRANSFER_PENDING }
            .filterNot { it.rejected }
            .sortedBy { it.startedAt }

    private fun backoff(
        run: StoredWatchRun,
        now: Instant,
        error: String,
    ): StoredWatchRun {
        val attempts = run.transferAttempts + 1
        val delay = minOf(firstRetry.multipliedBy(1L shl (attempts - 1).coerceAtMost(10)), maxRetry)
        return run.copy(
            state = StoredWatchRunState.TRANSFER_PENDING,
            transferAttempts = attempts,
            nextTransferAt = now.plus(delay),
            lastTransferError = error,
        )
    }

    companion object {
        /** 전송 실패 뒤 첫 재시도까지의 간격(초안 값). 실패마다 두 배로 늘려 [MAX_RETRY]까지 간다. */
        val FIRST_RETRY: Duration = Duration.ofSeconds(30)
        val MAX_RETRY: Duration = Duration.ofMinutes(10)
        private val logger = Logger.getLogger(WearRunTransferSender::class.java.name)
    }
}
