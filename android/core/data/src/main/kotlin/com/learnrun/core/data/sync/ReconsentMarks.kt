package com.learnrun.core.data.sync

import android.content.SharedPreferences
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Instant

/**
 * 옛 문구라 서버가 거절해(409 CONSENT_VERSION_CHANGED) 지운 동의의 종류와 기기 동의 시각(FR-015).
 * 동의 행은 서버에 없어 지우지만, 사용자는 동의했던 것이라 미동의로 두지 않고 현재 문구로 다시 묻는다.
 * Room 스키마를 바꾸지 않으려고 계정 id를 키에 넣어 SharedPreferences에 둔다. [prefs]가 null이면 메모리에만 둔다.
 */
class ReconsentMarks(
    private val prefs: SharedPreferences? = null,
) {
    private val state = MutableStateFlow(load())

    fun observe(userId: Id): Flow<Map<ConsentKind, Instant>> = state.map { it.of(userId) }.distinctUntilChanged()

    fun of(userId: Id): Map<ConsentKind, Instant> = state.value.of(userId)

    fun mark(
        userId: Id,
        kind: ConsentKind,
        agreedAt: Instant,
    ) = save { it + (key(userId, kind) to agreedAt) }

    fun clear(
        userId: Id,
        kind: ConsentKind,
    ) = save { it - key(userId, kind) }

    private fun save(change: (Map<String, Instant>) -> Map<String, Instant>) {
        synchronized(this) {
            state.update(change)
            prefs?.edit()?.apply {
                clear()
                state.value.forEach { (key, at) -> putLong(key, at.toEpochMilli()) }
                apply()
            }
        }
    }

    private fun load(): Map<String, Instant> =
        prefs
            ?.all
            .orEmpty()
            .mapNotNull { (key, value) -> (value as? Long)?.let { key to Instant.ofEpochMilli(it) } }
            .toMap()

    private fun Map<String, Instant>.of(userId: Id): Map<ConsentKind, Instant> =
        ConsentKind.entries.mapNotNull { kind -> this[key(userId, kind)]?.let { kind to it } }.toMap()

    private fun key(
        userId: Id,
        kind: ConsentKind,
    ) = "$userId/${kind.name}"

    companion object {
        const val PREFS_NAME = "learnrun-reconsent"
    }
}
