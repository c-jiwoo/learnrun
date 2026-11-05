package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `오래된 run이 ACK되지 않아도 뒤 run의 재전송과 ACK가 끝까지 진행된다`() =
        runTest {
            val orphan = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000a23"))
            val count = WearRetrySender.RETRY_BATCH_SIZE * 2
            repeat(count) { store.add(packet(it.toLong()).copy(runId = orphan)) }
            repeat(count) { store.add(packet(it.toLong())) }
            val recovered = mutableListOf<Long>()

            var attempts = 0
            while (attempts++ < count && store.pending().any { it.runId == runId }) {
                outbox.sent.clear()
                sender.flush()
                assertTrue(outbox.sent.size <= WearRetrySender.RETRY_BATCH_SIZE)
                val current = outbox.sent.filterIsInstance<WatchLivePacket>().filter { it.runId == runId }
                recovered += current.map { it.seq }
                current.lastOrNull()?.let { sender.onAck(WatchPacketAck(runId, it.seq)) }
            }

            assertEquals((0L until count.toLong()).toList(), recovered)
            assertEquals(count, store.pending().size)
            assertTrue(store.pending().all { it.runId == orphan })
        }

    @Test
    fun `run이 묶음 크기보다 많으면 다음 flush에서 남은 run에 차례를 준다`() =
        runTest {
            val ids = (0..WearRetrySender.RETRY_BATCH_SIZE).map { Id(UUID(0, it + 1L)) }
            ids.forEach { store.add(packet(0).copy(runId = it)) }

            sender.flush()
            val first = outbox.sent.filterIsInstance<WatchLivePacket>().map { it.runId }
            assertEquals(WearRetrySender.RETRY_BATCH_SIZE, first.size)
            outbox.sent.clear()
            sender.flush()
            val second = outbox.sent.filterIsInstance<WatchLivePacket>().map { it.runId }

            assertEquals(ids.last(), second.first())
            assertEquals(ids.toSet(), (first + second).toSet())
        }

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

            // 0과 3은 이미 phone에 갔다. 달리는 중에는 보내지 못한 1·2만 다시 보낸다.
            assertEquals(listOf(0L, 3L, 1L, 2L), sentSeqs())
        }

    @Test
    fun `측정 중인 run은 이미 phone에 간 packet을 다시 보내지 않고 끝난 뒤에 보낸다`() =
        runTest {
            (0L..3L).forEach { sender.send(packet(it)) }
            outbox.sent.clear()

            sender.flush(streaming = runId)
            sender.onPhoneMessage(WatchClockPing(phoneSentNanos = 1L), streaming = runId)
            assertEquals(emptyList<Long>(), sentSeqs())

            sender.flush()
            assertEquals(listOf(0L, 1L, 2L, 3L), sentSeqs())
        }

    @Test
    fun `측정 중에도 다른 run의 미확인 packet은 다시 보낸다`() =
        runTest {
            val previous = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000a24"))
            store.add(packet(7).copy(runId = previous))
            sender.send(packet(0))
            outbox.sent.clear()

            sender.flush(streaming = runId)

            assertEquals(listOf(previous to 7L), outbox.sent.filterIsInstance<WatchLivePacket>().map { it.runId to it.seq })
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

    private class RecordingTrace : WatchLatencyTrace {
        val events = mutableListOf<String>()

        override fun retryStarted(inLive: Boolean) {
            events += "start inLive=$inLive"
        }

        override fun retryFinished(
            inLive: Boolean,
            sent: Int,
            result: String,
        ) {
            events += "end inLive=$inLive sent=$sent result=$result"
        }
    }

    @Test
    fun `실시간 보내기 줄 안에서 부른 재전송과 주기 재전송을 구분해 묶음 크기와 함께 남긴다`() =
        runTest {
            val trace = RecordingTrace()
            val orphan = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000a24"))
            store.add(packet(0).copy(runId = orphan))
            val traced = WearRetrySender(outbox, store, trace)

            outbox.failing = true
            traced.send(packet(0))
            outbox.failing = false
            traced.send(packet(1))
            traced.flush(sending = setOf(runId))

            // 끊긴 뒤 첫 성공은 측정 중 run의 실패분(seq 0)과 다른 run의 남은 packet까지 보내기 줄 안에서 보낸다.
            assertEquals(
                listOf(
                    "start inLive=true",
                    "end inLive=true sent=2 result=ok",
                    "start inLive=false",
                    "end inLive=false sent=1 result=ok",
                ),
                trace.events,
            )
        }

    @Test
    fun `보낼 packet이 없는 재전송은 남기지 않는다`() =
        runTest {
            val trace = RecordingTrace()
            val traced = WearRetrySender(outbox, store, trace)
            traced.send(packet(0))

            traced.flush(sending = setOf(runId))
            traced.flush()
            store.ack(runId, 0)
            traced.flush()

            assertEquals(listOf("start inLive=false", "end inLive=false sent=1 result=ok"), trace.events)
        }

    @Test
    fun `재전송이 실패·취소·예외로 끝나도 보낸 수와 결과를 끝 줄에 남긴다`() =
        runTest {
            val trace = RecordingTrace()
            (0L..2L).forEach { store.add(packet(it)) }
            var calls = 0
            var failure: Throwable = IllegalStateException("phone not connected")
            val throwing =
                object : WearPhoneOutbox {
                    override suspend fun send(message: WatchMessage) {
                        if (++calls == 2) throw failure
                    }
                }
            val traced = WearRetrySender(throwing, store, trace)

            traced.flush()
            calls = 0
            failure = CancellationException("stopped")
            assertThrows(CancellationException::class.java) { runBlocking { traced.flush() } }
            calls = 0
            failure = AssertionError("broken")
            assertThrows(AssertionError::class.java) { runBlocking { traced.flush() } }

            assertEquals(
                listOf(
                    "start inLive=false",
                    "end inLive=false sent=1 result=failed",
                    "start inLive=false",
                    "end inLive=false sent=1 result=cancelled",
                    "start inLive=false",
                    "end inLive=false sent=1 result=error",
                ),
                trace.events,
            )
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
