package com.learnrun.wear.connection

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.util.logging.Logger

/**
 * 끝낸 WATCH 기록을 phone에 보내고 저장 ACK 뒤 지운다(013 US6, T042, contracts/watch-transfer.md 4절).
 *
 * - 미전송 기록이 여러 개면 시작 시각 오름차순으로 보낸다. 보내기에 실패하면 거기서 멈추고 다음 시도 시각을 지수 backoff로 미룬다.
 * - phone의 SAVED ACK를 받은 뒤에만 원본을 지운다. REJECTED는 다시 보내지 않고 기록은 남겨 요약을 계속 보여 준다.
 * - 재연결·주기·종료 때 [flush]를 부른다. 보내는 동안에도 사용자는 워치 요약을 볼 수 있다.
 */
class WearRunTransferSender(
    private val outbox: WearPhoneOutbox,
    private val store: StoredWatchRunStore,
    private val clock: Clock,
    private val firstRetry: Duration = FIRST_RETRY,
    private val maxRetry: Duration = MAX_RETRY,
) {
    private val mutex = Mutex()

    fun hasPending(): Boolean = pending().isNotEmpty()

    /** 보낸 기록 개수를 돌려준다. 다음 시도 시각이 아직 안 된 기록은 건너뛴다. */
    suspend fun flush(force: Boolean = false): Int =
        mutex.withLock {
            var sent = 0
            val now = clock.now()
            for (run in pending()) {
                if (!force && run.nextTransferAt?.isAfter(now) == true) continue
                val record = run.toRecord() ?: continue
                val ok =
                    try {
                        outbox.send(record)
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        store.save(backoff(run, now, e.javaClass.simpleName))
                        false
                    }
                if (!ok) return@withLock sent
                if (run.state == StoredWatchRunState.COMPLETED) store.save(run.copy(state = StoredWatchRunState.TRANSFER_PENDING))
                sent++
            }
            sent
        }

    /** phone 저장 ACK. SAVED면 원본을 지우고, REJECTED면 다시 보내지 않는다. */
    fun onAck(ack: WatchRunRecordAck) {
        val run = store.get(ack.runId) ?: return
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
        now: java.time.Instant,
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
