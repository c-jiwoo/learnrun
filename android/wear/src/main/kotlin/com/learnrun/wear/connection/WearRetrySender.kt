package com.learnrun.wear.connection

import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * packet을 버퍼에 남긴 뒤 phone에 보내고, ACK받지 못한 packet을 다시 보낸다(013 US3, T022, SC-005).
 *
 * - [send]는 보관을 먼저 한다. 보내기가 실패해도 측정은 멈추지 않는다.
 * - 끊긴 뒤 처음 보내기에 성공하면 연결이 돌아온 것으로 보고 남은 packet을 seq 순으로 다시 보낸다. 새 packet을 먼저 보내므로
 *   phone은 앞 seq보다 늦게 온 packet을 재전송으로 알아본다.
 * - [flush]는 phone 메시지를 받았을 때, 달리는 중 주기적으로, 측정을 끝낼 때도 부른다. 다시 보내다 실패하면 거기서 멈춘다.
 *   run별 seq 순서를 유지하면서 한 packet씩 번갈아 보낸다. ACK되지 않는 run이 다른 run의 복구를 막지 않게 한다.
 * - phone 누적 ACK([onAck])를 받으면 그 seq까지 버퍼에서 지운다. 이미 받은 packet을 다시 보내도 phone이 seq로 거른다.
 */
class WearRetrySender(
    private val outbox: WearPhoneOutbox,
    private val store: BufferedWatchSampleStore,
) {
    private val mutex = Mutex()
    private var nextRunIndex = 0

    @Volatile
    private var disconnected = false

    suspend fun send(packet: WatchLivePacket) {
        store.add(packet)
        if (!trySend(packet)) {
            disconnected = true
            return
        }
        if (disconnected) flush()
    }

    suspend fun flush() {
        mutex.withLock {
            disconnected = false
            val runs =
                store
                    .pending()
                    .groupBy { it.runId }
                    .values
                    .toList()
            if (runs.isEmpty()) return
            val queue = ArrayDeque<Pair<Int, Iterator<WatchLivePacket>>>()
            val start = nextRunIndex % runs.size
            runs.indices.forEach { offset ->
                val index = (start + offset) % runs.size
                queue.addLast(index to runs[index].iterator())
            }
            var sent = 0
            while (sent < RETRY_BATCH_SIZE && queue.isNotEmpty()) {
                val (index, packets) = queue.removeFirst()
                if (!trySend(packets.next())) {
                    disconnected = true
                    return
                }
                // run 개수가 묶음 크기보다 많아도 다음 flush는 아직 차례가 오지 않은 run부터 시작한다.
                nextRunIndex = (index + 1) % runs.size
                sent++
                if (packets.hasNext()) queue.addLast(index to packets)
            }
        }
    }

    fun hasPending(): Boolean = store.pending().isNotEmpty()

    fun onAck(ack: WatchPacketAck) {
        store.ack(ack.runId, ack.throughSeq)
    }

    /** ACK는 삭제만 하고 재전송을 유발하지 않는다. 나머지 phone 메시지는 재연결 신호로 쓴다. */
    suspend fun onPhoneMessage(message: WatchMessage) {
        if (message !is WatchPacketAck && hasPending()) flush()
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

    companion object {
        /** 한 번의 재전송이 Data Layer를 오래 점유하지 않게 나눈 초안 값이다. 실기기에서 조정한다. */
        const val RETRY_BATCH_SIZE = 100
    }
}
