package com.learnrun.core.data.watch

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/**
 * 이 기기에서 사용자가 워치 연결을 시작했는지와 node별 마지막 연결 시각.
 * 계정 DB가 아니라 기기 값이라 SharedPreferences에 두고, 연결 의도를 만든 계정을 [Links.owner]로 함께 남긴다.
 * 로그인한 계정이 [Links.owner]와 다르거나 앱을 다시 설치해 값이 없으면 [WatchPermissionCoordinator]가
 * 그 계정 프로필의 연결 이력으로 다시 맞춘다(US5-5). [prefs]가 null이면 메모리에만 둔다.
 */
class WatchLinkStore(
    private val prefs: SharedPreferences? = null,
) {
    data class Links(
        val linked: Boolean = false,
        // 연결 의도를 정한 계정 id. 다른 계정의 의도가 이 계정 프로필에 쓰이지 않게 한다.
        val owner: String? = null,
        val lastConnectedAt: Map<String, Instant> = emptyMap(),
    )

    private val state = MutableStateFlow(load())

    val current: Links get() = state.value

    fun observe(): Flow<Links> = state.asStateFlow()

    fun setLinked(
        linked: Boolean,
        owner: String? = current.owner,
    ) = save { it.copy(linked = linked, owner = owner) }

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
                state.value.owner?.let { putString(KEY_OWNER, it) }
                state.value.lastConnectedAt.forEach { (nodeId, at) -> putLong(CONNECTED_PREFIX + nodeId, at.toEpochMilli()) }
                apply()
            }
        }
    }

    private fun load(): Links {
        val all = prefs?.all.orEmpty()
        return Links(
            linked = all[KEY_LINKED] as? Boolean ?: false,
            owner = all[KEY_OWNER] as? String,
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
        private const val KEY_OWNER = "owner"
        private const val CONNECTED_PREFIX = "connectedAt/"
    }
}
