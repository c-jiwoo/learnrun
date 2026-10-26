package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordPart
import java.util.Base64

/**
 * 종료 기록을 Data Layer 메시지 크기에 맞게 나누고 다시 합친다(013 US6, contracts/watch-transfer.md 4절).
 * 직렬화한 바이트가 [maxBytes] 이하면 기록 그대로, 넘으면 [WatchRunRecordPart] 조각으로 보낸다.
 */
object WatchRecordChunks {
    /** 메시지 한 건의 본문 상한(초안 값). MessageClient 한도(약 100KB)에서 Base64·헤더 여유를 뺐다. */
    const val MAX_BYTES = 60_000

    fun split(
        record: WatchRunRecord,
        maxBytes: Int = MAX_BYTES,
    ): List<WatchMessage> {
        val bytes = requireNotNull(WatchMessageCodec.encode(record)) { "기록을 직렬화할 수 없다" }
        if (bytes.size <= maxBytes) return listOf(record)
        // Base64는 4/3배로 늘어나므로 원본 조각은 그만큼 작게 자른다.
        val chunk = maxBytes / 4 * 3
        val chunks = bytes.toList().chunked(chunk)
        return chunks.mapIndexed { index, part ->
            WatchRunRecordPart(record.runId, index, chunks.size, Base64.getEncoder().encodeToString(part.toByteArray()))
        }
    }

    /** phone이 조각을 모은다. 같은 runId의 조각이 모두 오면 기록을 돌려주고 모은 것을 버린다. 조립에 실패하면 버리고 null이다. */
    class Assembler {
        private val parts = mutableMapOf<RunId, Array<String?>>()

        @Synchronized
        fun add(part: WatchRunRecordPart): WatchRunRecord? {
            if (part.count <= 0 || part.index !in 0 until part.count) return null
            val slots = parts.getOrPut(part.runId) { arrayOfNulls(part.count) }
            if (slots.size != part.count) {
                parts[part.runId] = arrayOfNulls<String>(part.count).also { it[part.index] = part.data }
                return null
            }
            slots[part.index] = part.data
            if (slots.any { it == null }) return null
            parts.remove(part.runId)
            val bytes =
                try {
                    slots.joinToString("") { it.orEmpty() }.let { Base64.getDecoder().decode(it) }
                } catch (_: IllegalArgumentException) {
                    return null
                }
            return WatchMessageCodec.decode(bytes) as? WatchRunRecord
        }
    }
}
