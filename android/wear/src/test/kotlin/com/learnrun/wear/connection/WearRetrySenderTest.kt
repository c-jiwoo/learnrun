package com.learnrun.wear.connection

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class WearRetrySenderTest {
    @TempDir
    lateinit var dir: File

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000a22"))
    private val outbox = FakeOutbox()
    private val store by lazy { BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)) }
    private val sender by lazy { WearRetrySender(outbox, store) }

    private fun packet(seq: Long) = WatchLivePacket(runId, seq, 1_000_000_000L * seq, 170.0, 140, trusted = true)

    private fun sentSeqs() = outbox.sent.filterIsInstance<WatchLivePacket>().map { it.seq }

    @Test
    fun `packet ACK 수신은 남은 packet 재전송을 유발하지 않는다`() =
        runTest {
            (0L..3L).forEach { sender.send(packet(it)) }
            outbox.sent.clear()

            val ack = WatchPacketAck(runId, 1)
            sender.onAck(ack)
            sender.onPhoneMessage(ack)

            assertEquals(emptyList<Long>(), sentSeqs())
            assertEquals(listOf(2L, 3L), store.pending().map { it.seq })
        }

    @Test
    fun `큰 미전송 묶음은 한 번에 제한된 개수만 보내고 ACK 뒤 다음 묶음을 보낸다`() =
        runTest {
            val batch = WearRetrySender.RETRY_BATCH_SIZE
            (0L..batch.toLong()).forEach { store.add(packet(it)) }

            sender.flush()
            assertEquals(batch, sentSeqs().size)
            sender.onAck(WatchPacketAck(runId, batch - 1L))
            outbox.sent.clear()
            sender.flush()

            assertEquals(listOf(batch.toLong()), sentSeqs())
        }

    @Test
    fun `끊긴 동안 보관한 packet을 연결이 돌아오면 새 packet 다음에 seq 순으로 보낸다`() =
        runTest {
            sender.send(packet(0))
            outbox.failing = true
            sender.send(packet(1))
            sender.send(packet(2))
            outbox.failing = false

            sender.send(packet(3))

            assertEquals(listOf(0L, 3L, 0L, 1L, 2L, 3L), sentSeqs())
        }

    @Test
    fun `ACK받은 seq까지 버퍼에서 지우고 남은 것만 다시 보낸다`() =
        runTest {
            (0L..3L).forEach { sender.send(packet(it)) }

            sender.onAck(WatchPacketAck(runId, 2))
            outbox.sent.clear()
            sender.flush()

            assertEquals(listOf(3L), sentSeqs())
        }

    @Test
    fun `다시 보내다 실패하면 거기서 멈추고 버퍼는 그대로 둔다`() =
        runTest {
            outbox.failing = true
            sender.send(packet(0))
            sender.send(packet(1))

            sender.flush()

            assertEquals(emptyList<Long>(), sentSeqs())
            assertEquals(listOf(0L, 1L), store.pending().map { it.seq })
        }

    @Test
    fun `모두 ACK받으면 남은 packet이 없다`() =
        runTest {
            sender.send(packet(0))
            sender.onAck(WatchPacketAck(runId, 0))

            assertFalse(sender.hasPending())
        }

    private class FakeOutbox : WearPhoneOutbox {
        val sent = mutableListOf<WatchMessage>()
        var failing = false

        override suspend fun send(message: WatchMessage) {
            if (failing) error("phone not connected")
            sent += message
        }
    }
}
