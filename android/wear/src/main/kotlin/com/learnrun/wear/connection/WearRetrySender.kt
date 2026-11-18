package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * packet을 버퍼에 남긴 뒤 phone에 보내고, ACK받지 못한 packet을 다시 보낸다(013 US3, T022, SC-005).
 *
 * - [send]는 보관을 먼저 한다. 보내기가 실패해도 측정은 멈추지 않는다.
 * - 끊긴 뒤 처음 보내기에 성공하면 연결이 돌아온 것으로 보고 남은 packet을 seq 순으로 다시 보낸다. 새 packet을 먼저 보내므로
 *   phone은 앞 seq보다 늦게 온 packet을 재전송으로 알아본다.
 * - [flush]는 phone 메시지를 받았을 때, 주기적으로, 측정을 끝낼 때도 부른다. 다시 보내다 실패하면 거기서 멈춘다.
 *   run별 seq 순서를 유지하면서 한 packet씩 번갈아 보낸다. ACK되지 않는 run이 다른 run의 복구를 막지 않게 한다.
 * - phone은 종료 기록에 저장한 뒤에야 ACK하므로 달리는 동안 보낸 packet은 모두 미확인이다. 측정 중인 run([streaming])은
 *   보내기에 실패한 packet만 다시 보내고, 이미 phone에 간 packet은 측정이 끝난 뒤에만 다시 보낸다.
 * - phone 누적 ACK([onAck])를 받으면 그 seq까지 버퍼에서 지운다. 이미 받은 packet을 다시 보내도 phone이 seq로 거른다.
 * - 재전송 묶음의 시작·끝을 [trace]에 남긴다. 실시간 보내기 줄 안에서 부른 재전송이 live packet을 얼마나 붙잡는지 본다.
 */
class WearRetrySender(
    private val outbox: WearPhoneOutbox,
    private val store: BufferedWatchSampleStore,
    private val trace: WatchLatencyTrace = WatchLatencyTrace.None,
) {
    private val mutex = Mutex()
    private val unsent = ConcurrentHashMap.newKeySet<Pair<RunId, Long>>()
    private var nextRunIndex = 0

    @Volatile
    private var disconnected = false

    suspend fun send(packet: WatchLivePacket) {
        store(packet)
        transmit(packet)
    }

    /** 보내기 전에 버퍼에 남긴다. 이후 보내기가 취소·실패해도 측정이 끝난 뒤 재전송이 보낸다. */
    fun store(packet: WatchLivePacket) {
        store.add(packet)
    }

    /** [store]로 남긴 packet을 보낸다. 실패하면 끊긴 것으로 보고 다시 보낼 목록에 넣는다. */
    suspend fun transmit(packet: WatchLivePacket) {
        if (!trySend(packet)) {
            unsent += packet.key()
            disconnected = true
            return
        }
        if (disconnected) flush(setOf(packet.runId), inLive = true)
    }

    /** 남은 packet을 다시 보낸다. [streaming] run은 보내기에 실패했던 packet만 보낸다. 보낸 개수를 돌려준다. */
    suspend fun flush(streaming: RunId? = null): Int = flush(setOfNotNull(streaming))

    /** [sending] run(측정 중이거나 끝난 뒤 남은 샘플을 아직 보내는 run)은 보내기에 실패했던 packet만 다시 보낸다. */
    suspend fun flush(sending: Set<RunId>): Int = flush(sending, inLive = false)

    private suspend fun flush(
        sending: Set<RunId>,
        inLive: Boolean,
    ): Int = mutex.withLock { flushLocked(sending, inLive) }

    private suspend fun flushLocked(
        sending: Set<RunId>,
        inLive: Boolean,
    ): Int {
        disconnected = false
        val runs =
            store
                .pending()
                .filter { it.runId !in sending || it.key() in unsent }
                .groupBy { it.runId }
                .values
                .toList()
        if (runs.isEmpty()) return 0
        // 보낼 packet이 있을 때만 남긴다. 취소·예외로 끝나도 끝 줄을 남겨 묶음이 live packet을 붙잡은 시간을 잴 수 있게 한다.
        trace.retryStarted(inLive)
        var sent = 0
        var result = "error"
        try {
            result = sendBatch(runs) { sent++ }
        } catch (cancelled: CancellationException) {
            result = "cancelled"
            throw cancelled
        } finally {
            trace.retryFinished(inLive, sent, result)
        }
        return sent
    }

    // 묶음을 보내고 결과를 돌려준다. packet 하나를 보낼 때마다 [onSent]를 부른다. 보내기에 실패하면 거기서 멈추고 failed다.
    private suspend fun sendBatch(
        runs: List<List<WatchLivePacket>>,
        onSent: () -> Unit,
    ): String {
        val queue = ArrayDeque<Pair<Int, Iterator<WatchLivePacket>>>()
        val start = nextRunIndex % runs.size
        runs.indices.forEach { offset ->
            val index = (start + offset) % runs.size
            queue.addLast(index to runs[index].iterator())
        }
        var sent = 0
        while (sent < RETRY_BATCH_SIZE && queue.isNotEmpty()) {
            val (index, packets) = queue.removeFirst()
            val packet = packets.next()
            if (!trySend(packet)) {
                disconnected = true
                return "failed"
            }
            unsent -= packet.key()
            // run 개수가 묶음 크기보다 많아도 다음 flush는 아직 차례가 오지 않은 run부터 시작한다.
            nextRunIndex = (index + 1) % runs.size
            sent++
            onSent()
            if (packets.hasNext()) queue.addLast(index to packets)
        }
        return "ok"
    }

    fun hasPending(): Boolean = store.hasPending()

    /** [runId]가 다음에 쓸 seq. 프로세스가 다시 떠서 같은 run을 이어 보내도 보낸 seq를 다시 쓰지 않는다. */
    fun nextSeq(runId: RunId): Long = store.nextSeq(runId)

    fun onAck(ack: WatchPacketAck) {
        store.ack(ack.runId, ack.throughSeq)
        unsent.removeAll { (runId, seq) -> runId == ack.runId && seq <= ack.throughSeq }
    }

    /** ACK는 삭제만 하고 재전송을 유발하지 않는다. 나머지 phone 메시지는 재연결 신호로 쓴다. */
    suspend fun onPhoneMessage(
        message: WatchMessage,
        streaming: RunId? = null,
    ) = onPhoneMessage(message, setOfNotNull(streaming))

    suspend fun onPhoneMessage(
        message: WatchMessage,
        sending: Set<RunId>,
    ) {
        if (message !is WatchPacketAck && hasPending()) flush(sending)
    }

    private suspend fun trySend(packet: WatchLivePacket): Boolean =
        try {
            outbox.send(packet)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    private fun WatchLivePacket.key() = runId to seq

    companion object {
        /** 한 번의 재전송이 Data Layer를 오래 점유하지 않게 나눈 초안 값이다. 실기기에서 조정한다. */
        const val RETRY_BATCH_SIZE = 100
    }
}
