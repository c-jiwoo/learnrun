package com.learnrun.wear.storage

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class BufferedWatchSampleStoreTest {
    @TempDir
    lateinit var dir: File

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000922"))
    private val otherRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000923"))

    private fun file() = File(dir, BufferedWatchSampleStore.FILE_NAME)

    private fun packet(
        seq: Long,
        run: RunId = runId,
    ) = WatchLivePacket(run, seq, 1_000_000_000L * seq, 170.0, 140, trusted = true)

    @Test
    fun `ACK받기 전 packet은 프로세스가 다시 떠도 남는다`() {
        BufferedWatchSampleStore(file()).apply {
            add(packet(0))
            add(packet(1))
        }

        assertEquals(listOf(0L, 1L), BufferedWatchSampleStore(file()).pending().map { it.seq })
    }

    @Test
    fun `ACK한 seq까지 그 run의 packet만 지운다`() {
        val store = BufferedWatchSampleStore(file())
        (0L..3L).forEach { store.add(packet(it)) }
        store.add(packet(0, otherRun))

        store.ack(runId, 2)

        assertEquals(listOf(runId to 3L, otherRun to 0L), store.pending().map { it.runId to it.seq })
        assertEquals(
            listOf(runId to 3L, otherRun to 0L),
            BufferedWatchSampleStore(file()).pending().map { it.runId to it.seq },
        )
    }

    @Test
    fun `보관 한도를 넘으면 오래된 packet부터 버린다`() {
        val store = BufferedWatchSampleStore(file(), maxPackets = 3)
        (0L..4L).forEach { store.add(packet(it)) }

        assertEquals(listOf(2L, 3L, 4L), store.pending().map { it.seq })
        assertEquals(listOf(2L, 3L, 4L), BufferedWatchSampleStore(file(), maxPackets = 3).pending().map { it.seq })
    }

    @Test
    fun `깨진 줄은 버리고 나머지를 읽는다`() {
        BufferedWatchSampleStore(file()).add(packet(0))
        file().appendText("{broken\n")
        BufferedWatchSampleStore(file()).add(packet(1))

        assertEquals(listOf(0L, 1L), BufferedWatchSampleStore(file()).pending().map { it.seq })
    }
}
