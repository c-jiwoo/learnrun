package com.learnrun.core.data.watch

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/**
 * 이 기기에서 사용자가 워치 연결을 시작했는지와 node별 마지막 연결 시각.
 * 계정 DB가 아니라 기기 값이라 SharedPreferences에 둔다. 앱을 다시 설치하면 사라지고,
 * 그때는 [WatchPermissionCoordinator]가 프로필의 연결 이력으로 [linked]를 되살린다(US5-5).
 * [prefs]가 null이면 메모리에만 둔다.
 */
class WatchLinkStore(
    private val prefs: SharedPreferences? = null,
) {
    data class Links(
        val linked: Boolean = false,
        val lastConnectedAt: Map<String, Instant> = emptyMap(),
    )

    private val state = MutableStateFlow(load())

    val current: Links get() = state.value

    fun observe(): Flow<Links> = state.asStateFlow()

    fun setLinked(linked: Boolean) = save { it.copy(linked = linked) }

    /** 연결을 확인한 node의 시각을 남긴다. 이미 더 늦은 시각이 있으면 그대로 둔다. */
    fun markConnected(
        nodeId: String,
        at: Instant,
    ) = save { links ->
        val previous = links.lastConnectedAt[nodeId]
        if (previous != null && !at.isAfter(previous)) links else links.copy(lastConnectedAt = links.lastConnectedAt + (nodeId to at))
    }

    private fun save(change: (Links) -> Links) {
        synchronized(this) {
            val before = state.value
            state.update(change)
            if (state.value == before) return
            prefs?.edit()?.apply {
                clear()
                putBoolean(KEY_LINKED, state.value.linked)
                state.value.lastConnectedAt.forEach { (nodeId, at) -> putLong(CONNECTED_PREFIX + nodeId, at.toEpochMilli()) }
                apply()
            }
        }
    }

    private fun load(): Links {
        val all = prefs?.all.orEmpty()
        return Links(
            linked = all[KEY_LINKED] as? Boolean ?: false,
            lastConnectedAt =
                all
                    .filterKeys { it.startsWith(CONNECTED_PREFIX) }
                    .mapNotNull { (key, value) -> (value as? Long)?.let { key.removePrefix(CONNECTED_PREFIX) to Instant.ofEpochMilli(it) } }
                    .toMap(),
        )
    }

    companion object {
        const val PREFS_NAME = "learnrun-watch-link"
        private const val KEY_LINKED = "linked"
        private const val CONNECTED_PREFIX = "connectedAt/"
    }
}
