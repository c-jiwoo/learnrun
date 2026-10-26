package com.learnrun.core.data.watch

import android.content.SharedPreferences
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchClockSync
import java.time.Instant

/**
 * run 하나의 워치 시각 → phone 시각 변환값(013 US3, T051). 측정을 시작하거나 다시 붙을 때 정한 보정값과
 * 그때의 phone 단조 시각·벽시계를 함께 둔다. 앱을 다시 띄워도 늦게 온 재전송 샘플을 기록 시각에 맞출 수 있다.
 */
data class WatchClockAnchor(
    val offsetNanos: Long,
    val phoneElapsedNanos: Long,
    val phoneAt: Instant,
) {
    fun toInstant(watchElapsedNanos: Long): Instant =
        phoneAt.plusNanos(WatchClockSync(offsetNanos, 0).toPhoneNanos(watchElapsedNanos) - phoneElapsedNanos)
}

/**
 * run별 워치 시각 변환값과 phone이 보낸 마지막 누적 ACK(013 US3, T051).
 *
 * - 기록 내용이 아니라 기기 값이라 계정 DB가 아닌 SharedPreferences에 둔다. 심박 값은 넣지 않는다.
 * - 최근에 쓴 [maxRuns]개 run만 남긴다. [prefs]가 null이면 메모리에만 둔다.
 */
class WatchClockStore(
    private val prefs: SharedPreferences? = null,
    private val maxRuns: Int = MAX_RUNS,
) {
    private data class Entry(
        val anchor: WatchClockAnchor? = null,
        val ackedThrough: Long? = null,
    )

    private val entries: LinkedHashMap<String, Entry> = load()

    @Synchronized
    fun saveClock(
        runId: RunId,
        anchor: WatchClockAnchor,
    ) = save(runId) { it.copy(anchor = anchor) }

    @Synchronized
    fun clock(runId: RunId): WatchClockAnchor? = entries[runId.toString()]?.anchor

    /** 보낸 누적 ACK를 남긴다. 이미 더 큰 값이 있으면 그대로 둔다. */
    @Synchronized
    fun saveAck(
        runId: RunId,
        throughSeq: Long,
    ) = save(runId) { entry -> if ((entry.ackedThrough ?: -1L) >= throughSeq) entry else entry.copy(ackedThrough = throughSeq) }

    @Synchronized
    fun ackedThrough(runId: RunId): Long? = entries[runId.toString()]?.ackedThrough

    private fun save(
        runId: RunId,
        change: (Entry) -> Entry,
    ) {
        val key = runId.toString()
        val before = entries[key]
        val after = change(before ?: Entry())
        if (after == before) return
        // 최근에 쓴 run이 뒤에 오도록 다시 넣는다.
        entries.remove(key)
        entries[key] = after
        while (entries.size > maxRuns) entries.remove(entries.keys.first())
        persist()
    }

    private fun persist() {
        val editor = prefs?.edit() ?: return
        editor.clear()
        editor.putString(KEY_RUNS, entries.keys.joinToString(SEPARATOR))
        entries.forEach { (runId, entry) ->
            entry.anchor?.let {
                editor.putString(
                    CLOCK_PREFIX + runId,
                    listOf(it.offsetNanos, it.phoneElapsedNanos, it.phoneAt.toEpochMilli()).joinToString(SEPARATOR),
                )
            }
            entry.ackedThrough?.let { editor.putLong(ACK_PREFIX + runId, it) }
        }
        editor.apply()
    }

    private fun load(): LinkedHashMap<String, Entry> {
        val result = LinkedHashMap<String, Entry>()
        val prefs = prefs ?: return result
        prefs
            .getString(KEY_RUNS, null)
            .orEmpty()
            .split(SEPARATOR)
            .filter { it.isNotBlank() }
            .forEach { runId ->
                val ack = if (prefs.contains(ACK_PREFIX + runId)) prefs.getLong(ACK_PREFIX + runId, -1L) else null
                result[runId] = Entry(prefs.getString(CLOCK_PREFIX + runId, null)?.let(::parseAnchor), ack)
            }
        return result
    }

    private fun parseAnchor(value: String): WatchClockAnchor? {
        val parts = value.split(SEPARATOR).map { it.toLongOrNull() ?: return null }
        if (parts.size != 3) return null
        return WatchClockAnchor(parts[0], parts[1], Instant.ofEpochMilli(parts[2]))
    }

    companion object {
        const val PREFS_NAME = "watch_clock"
        const val MAX_RUNS = 20

        private const val KEY_RUNS = "runs"
        private const val CLOCK_PREFIX = "clock."
        private const val ACK_PREFIX = "ack."
        private const val SEPARATOR = ","
    }
}
