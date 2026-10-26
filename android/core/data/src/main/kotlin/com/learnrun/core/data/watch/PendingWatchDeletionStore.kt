package com.learnrun.core.data.watch

import android.content.SharedPreferences
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.PendingWatchDeletion
import com.learnrun.core.domain.watch.WatchDeletionState
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * 워치 데이터 삭제 tombstone 보관(013 T047, data-model 6절). 계정 DB가 아니라 기기 SharedPreferences에 둬서 001이 계정 DB를 지운 뒤에도 남는다.
 * 삭제 요청 ID·대상 node·상태·다음 시도 시각·protocol version만 넣고 계정 식별자·심박·체중은 넣지 않는다. [prefs]가 null이면 메모리에만 둔다.
 * 읽을 때마다 prefs를 다시 보므로 프로세스가 다시 떠도 같은 tombstone을 본다.
 */
class PendingWatchDeletionStore(
    private val prefs: SharedPreferences? = null,
) {
    private val memory = LinkedHashMap<String, String>()

    @Synchronized
    fun all(): List<PendingWatchDeletion> = entries().values.mapNotNull(::decode).sortedBy { it.nextAttemptAt }

    @Synchronized
    fun save(pending: PendingWatchDeletion) {
        val key = pending.deletionRequestId.toString()
        val value = json.encodeToString(Wire.serializer(), Wire.of(pending))
        memory[key] = value
        // 계정 DB를 지운 뒤 워치 삭제를 보장하는 유일한 기록이라 디스크에 바로 쓴다.
        prefs?.edit()?.putString(key, value)?.commit()
    }

    @Synchronized
    fun remove(deletionRequestId: Id) {
        val key = deletionRequestId.toString()
        memory.remove(key)
        prefs?.edit()?.remove(key)?.commit()
    }

    private fun entries(): Map<String, String> =
        prefs?.all?.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }?.toMap() ?: memory

    private fun decode(value: String): PendingWatchDeletion? =
        try {
            val wire = json.decodeFromString(Wire.serializer(), value)
            PendingWatchDeletion(
                deletionRequestId = Id(UUID.fromString(wire.deletionRequestId)),
                targetNodeId = wire.targetNodeId,
                state = wire.state,
                nextAttemptAt = Instant.parse(wire.nextAttemptAt),
                protocolVersion = wire.protocolVersion,
            )
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }

    @Serializable
    private data class Wire(
        val deletionRequestId: String,
        val targetNodeId: String,
        val state: WatchDeletionState,
        // ISO-8601. epoch ms로 줄이면 나노초가 잘려 저장 전 값과 달라진다.
        val nextAttemptAt: String,
        val protocolVersion: String,
    ) {
        companion object {
            fun of(pending: PendingWatchDeletion) =
                Wire(
                    pending.deletionRequestId.toString(),
                    pending.targetNodeId,
                    pending.state,
                    pending.nextAttemptAt.toString(),
                    pending.protocolVersion,
                )
        }
    }

    companion object {
        const val PREFS_NAME = "watch_deletion"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
