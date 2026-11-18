package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class WearLiveSenderTest {
    @TempDir
    lateinit var dir: File

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000b17"))
    private val outbox = FakeOutbox()

    private fun sample(second: Long) = WearSensorSample(second * 1_000_000_000L, 140, 170.0, trusted = true)

    private fun sentSeqs() = outbox.sent.filterIsInstance<WatchLivePacket>().map { it.seq }

    @Test
    fun `프로세스가 다시 떠서 같은 run을 이어 보내면 ACK한 seq 다음부터 센다`() =
        runTest {
            val first = WearRetrySender(outbox, BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)))
            WearLiveSender(first).stream(runId, flowOf(sample(0), sample(1)))
            first.onAck(WatchPacketAck(runId, 1))

            val restarted = WearRetrySender(outbox, BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)))
            WearLiveSender(restarted).stream(runId, flowOf(sample(2), sample(3)))

            assertEquals(listOf(0L, 1L, 2L, 3L), sentSeqs())
        }

    @Test
    fun `보낸 packet마다 지연 측정 기록에 seq와 워치 표본 시각을 남긴다`() =
        runTest {
            val sent = mutableListOf<Pair<Long, Long>>()
            val trace =
                object : WatchLatencyTrace {
                    override fun sent(
                        runId: RunId,
                        seq: Long,
                        sampleNanos: Long,
                    ) {
                        sent += seq to sampleNanos
                    }
                }
            val retry = WearRetrySender(outbox, BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)))

            WearLiveSender(retry, trace).stream(runId, flowOf(sample(4), sample(5)))

            assertEquals(listOf(0L to 4_000_000_000L, 1L to 5_000_000_000L), sent)
        }

    @Test
    fun `표본에 seq를 붙인 때를 보내기 전에 종류와 함께 남긴다`() =
        runTest {
            val events = mutableListOf<String>()
            val trace =
                object : WatchLatencyTrace {
                    override fun collected(
                        runId: RunId,
                        seq: Long,
                        sampleNanos: Long,
                        heartRate: Boolean,
                    ) {
                        events += "collect $seq ${if (heartRate) "hr" else "cadence"} $sampleNanos"
                    }

                    override fun sent(
                        runId: RunId,
                        seq: Long,
                        sampleNanos: Long,
                    ) {
                        events += "send $seq"
                    }
                }
            val retry = WearRetrySender(outbox, BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)))
            val cadence = WearSensorSample(7_000_000_000L, null, 168.0, trusted = true)

            WearLiveSender(retry, trace).stream(runId, flowOf(sample(6), cadence))

            assertEquals(listOf("collect 0 hr 6000000000", "collect 1 cadence 7000000000"), events.filter { it.startsWith("collect") })
            assertTrue(events.indexOf("collect 0 hr 6000000000") < events.indexOf("send 0"))
            assertEquals(listOf("send 0", "send 1"), events.filter { it.startsWith("send") })
        }

    private class FakeOutbox : WearPhoneOutbox {
        val sent = mutableListOf<WatchMessage>()

        override suspend fun send(message: WatchMessage) {
            sent += message
        }
    }
}
