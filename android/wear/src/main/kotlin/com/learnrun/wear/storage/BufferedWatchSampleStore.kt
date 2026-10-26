package com.learnrun.wear.storage

import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchPacketAck
import java.io.File
import java.io.IOException
import java.util.logging.Logger

/**
 * phone ACK를 받기 전까지 보낸 packet을 워치에 보관한다(013 US3, T022).
 *
 * - packet마다 한 줄씩 파일 끝에 붙여 프로세스가 죽어도 남긴다. ACK를 받으면 그 seq까지 지우고 파일을 다시 쓴다.
 * - run별 마지막 ACK도 같은 파일에 남긴다. 프로세스가 다시 떠서 같은 run을 이어 보내도 [nextSeq]가 ACK한 seq를
 *   다시 쓰지 않는다. phone은 ACK한 seq 이하를 중복으로 보고 저장하지 않기 때문이다. 최근 [MAX_ACKED_RUNS]개 run만 둔다.
 * - 미확인 packet은 시간·개수로 지우지 않는다. seq가 빠지면 phone 누적 ACK가 그 앞에서 멈추기 때문이다.
 * - 깨진 줄은 읽을 때 버린다. 쓰다 죽어 마지막 줄이 끊겼으면 처음 읽을 때 파일을 다시 써서 다음 packet이 그 줄에 붙지 않게 한다.
 * - 파일 I/O가 실패해도 예외를 밖으로 내지 않는다. 메모리 목록은 유지하므로 프로세스가 살아 있는 동안은 재전송할 수 있다.
 */
class BufferedWatchSampleStore(
    private val file: File,
) {
    private var packets: MutableList<WatchLivePacket>? = null
    private val acked = LinkedHashMap<RunId, Long>()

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
        val removed = current.removeAll { it.runId == runId && it.seq <= throughSeq }
        if (remember(runId, throughSeq) || removed) rewrite(current)
    }

    /** [runId]가 다음에 쓸 seq. 보관 중이거나 ACK한 seq 다음이다. */
    @Synchronized
    fun nextSeq(runId: RunId): Long {
        val pending = loaded().filter { it.runId == runId }.maxOfOrNull { it.seq } ?: -1L
        return maxOf(pending, acked[runId] ?: -1L) + 1
    }

    /** 아직 ACK받지 못한 packet. 보관한 순서(run별 seq 순)대로 돌려준다. */
    @Synchronized
    fun pending(): List<WatchLivePacket> = loaded().toList()

    /** 복사 없이 미확인 packet이 있는지만 본다. phone 메시지마다 부른다. */
    @Synchronized
    fun hasPending(): Boolean = loaded().isNotEmpty()

    /** 버퍼를 비우고 파일을 지운다. 파일이 남아 있으면 false다. */
    @Synchronized
    fun clear(): Boolean {
        loaded().clear()
        acked.clear()
        file.delete()
        return !file.exists()
    }

    /** 더 큰 ACK면 남기고 true. 최근에 쓴 run이 뒤에 오도록 다시 넣는다. */
    private fun remember(
        runId: RunId,
        throughSeq: Long,
    ): Boolean {
        if ((acked[runId] ?: -1L) >= throughSeq) return false
        acked.remove(runId)
        acked[runId] = throughSeq
        while (acked.size > MAX_ACKED_RUNS) acked.remove(acked.keys.first())
        return true
    }

    private fun loaded(): MutableList<WatchLivePacket> = packets ?: read().also { packets = it }

    private fun read(): MutableList<WatchLivePacket> {
        if (!file.exists()) return mutableListOf()
        val bytes =
            try {
                file.readBytes()
            } catch (e: IOException) {
                logger.warning("워치 packet 버퍼 읽기 실패: ${e.javaClass.simpleName}")
                return mutableListOf()
            }
        val current = mutableListOf<WatchLivePacket>()
        String(bytes, Charsets.UTF_8).lines().forEach { line ->
            when (val message = WatchMessageCodec.decode(line.toByteArray())) {
                is WatchLivePacket -> current += message
                is WatchPacketAck -> remember(message.runId, message.throughSeq)
                else -> Unit
            }
        }
        if (bytes.isNotEmpty() && bytes.last() != NEW_LINE.single()) rewrite(current)
        return current
    }

    private fun append(packet: WatchLivePacket) {
        val line = WatchMessageCodec.encode(packet) ?: return
        try {
            file.parentFile?.mkdirs()
            file.appendBytes(line + NEW_LINE)
        } catch (e: IOException) {
            logger.warning("워치 packet 보관 실패: ${e.javaClass.simpleName}")
        }
    }

    private fun rewrite(current: List<WatchLivePacket>) {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.outputStream().use { out ->
                acked.forEach { (runId, seq) -> WatchMessageCodec.encode(WatchPacketAck(runId, seq))?.let { out.write(it + NEW_LINE) } }
                current.forEach { packet -> WatchMessageCodec.encode(packet)?.let { out.write(it + NEW_LINE) } }
            }
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (e: IOException) {
            logger.warning("워치 packet 버퍼 다시 쓰기 실패: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        const val FILE_NAME = "watch_live_buffer.jsonl"

        /** 마지막 ACK를 남겨 두는 run 개수(초안 값). phone의 WatchClockStore와 같다. */
        const val MAX_ACKED_RUNS = 20

        private val logger = Logger.getLogger(BufferedWatchSampleStore::class.java.name)
        private val NEW_LINE = "\n".toByteArray()
    }
}
