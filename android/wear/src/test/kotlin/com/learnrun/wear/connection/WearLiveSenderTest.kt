package com.learnrun.wear.connection

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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

    private class FakeOutbox : WearPhoneOutbox {
        val sent = mutableListOf<WatchMessage>()

        override suspend fun send(message: WatchMessage) {
            sent += message
        }
    }
}
