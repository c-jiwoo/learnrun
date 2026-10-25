package com.learnrun.wear.storage

import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import java.io.File

/**
 * phone ACK를 받기 전까지 보낸 packet을 워치에 보관한다(013 US3, T022).
 *
 * - packet마다 한 줄씩 파일 끝에 붙여 프로세스가 죽어도 남긴다. ACK를 받으면 그 seq까지 지우고 파일을 다시 쓴다.
 * - 미확인 packet은 시간·개수로 지우지 않는다. seq가 빠지면 phone 누적 ACK가 그 앞에서 멈추기 때문이다.
 * - 깨진 줄은 읽을 때 버린다.
 */
class BufferedWatchSampleStore(
    private val file: File,
) {
    private var packets: MutableList<WatchLivePacket>? = null

    @Synchronized
    fun add(packet: WatchLivePacket) {
        val current = loaded()
        append(packet)
        current += packet
    }

    /** [runId]의 [throughSeq]까지 phone이 받았다. 그 packet을 지운다. */
    @Synchronized
    fun ack(
        runId: RunId,
        throughSeq: Long,
    ) {
        val current = loaded()
        if (current.removeAll { it.runId == runId && it.seq <= throughSeq }) rewrite(current)
    }

    /** 아직 ACK받지 못한 packet. 보관한 순서(run별 seq 순)대로 돌려준다. */
    @Synchronized
    fun pending(): List<WatchLivePacket> = loaded().toList()

    @Synchronized
    fun clear() {
        loaded().clear()
        file.delete()
    }

    private fun loaded(): MutableList<WatchLivePacket> = packets ?: read().also { packets = it }

    private fun read(): MutableList<WatchLivePacket> {
        if (!file.exists()) return mutableListOf()
        return file
            .readLines()
            .mapNotNull { line -> WatchMessageCodec.decode(line.toByteArray()) as? WatchLivePacket }
            .toMutableList()
    }

    private fun append(packet: WatchLivePacket) {
        val line = WatchMessageCodec.encode(packet) ?: return
        file.parentFile?.mkdirs()
        file.appendBytes(line + NEW_LINE)
    }

    private fun rewrite(current: List<WatchLivePacket>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.outputStream().use { out ->
            current.forEach { packet -> WatchMessageCodec.encode(packet)?.let { out.write(it + NEW_LINE) } }
        }
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    companion object {
        const val FILE_NAME = "watch_live_buffer.jsonl"

        private val NEW_LINE = "\n".toByteArray()
    }
}
