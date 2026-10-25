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
    fun `ACK로 비운 뒤 프로세스가 다시 떠도 같은 run의 seq를 이어 발급한다`() {
        val store = BufferedWatchSampleStore(file())
        (0L..2L).forEach { store.add(packet(it)) }
        store.ack(runId, 2)
        assertEquals(emptyList<WatchLivePacket>(), store.pending())

        val restored = BufferedWatchSampleStore(file())
        assertEquals(3L, restored.nextSeq(runId))
        assertEquals(0L, restored.nextSeq(otherRun))
        restored.add(packet(3))
        assertEquals(4L, BufferedWatchSampleStore(file()).nextSeq(runId))
    }

    @Test
    fun `3시간을 넘어도 미확인 seq를 버리지 않아 재시작 뒤 누적 ACK를 완료할 수 있다`() {
        val store = BufferedWatchSampleStore(file())
        (0L..10_800L).forEach { store.add(packet(it)) }

        val restored = BufferedWatchSampleStore(file())
        assertEquals((0L..10_800L).toList(), restored.pending().map { it.seq })
        restored.ack(runId, 10_800)
        assertEquals(emptyList<WatchLivePacket>(), restored.pending())
    }

    @Test
    fun `쓰다 끊긴 마지막 줄 뒤에 더한 packet은 그 줄에 붙지 않는다`() {
        BufferedWatchSampleStore(file()).add(packet(0))
        file().appendText("{\"truncated")

        BufferedWatchSampleStore(file()).add(packet(1))

        assertEquals(listOf(0L, 1L), BufferedWatchSampleStore(file()).pending().map { it.seq })
    }

    @Test
    fun `파일에 쓰지 못해도 예외 없이 메모리에 보관한다`() {
        check(file().mkdirs())
        val store = BufferedWatchSampleStore(file())

        store.add(packet(0))

        assertEquals(listOf(0L), store.pending().map { it.seq })
    }

    @Test
    fun `깨진 줄은 버리고 나머지를 읽는다`() {
        BufferedWatchSampleStore(file()).add(packet(0))
        file().appendText("{broken\n")
        BufferedWatchSampleStore(file()).add(packet(1))

        assertEquals(listOf(0L, 1L), BufferedWatchSampleStore(file()).pending().map { it.seq })
    }
}
