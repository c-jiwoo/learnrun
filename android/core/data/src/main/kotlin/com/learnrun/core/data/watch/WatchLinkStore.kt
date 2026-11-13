package com.learnrun.core.data.watch

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/**
 * 이 기기의 워치 연결 의도, 사용자가 직접 끊었는지, node별 마지막 연결 시각.
 * 2026-11-14(S15P31E104-597)부터 페어링된 워치는 자동으로 연결로 보고, 설정에서 직접 끊은 경우([Links.userUnlinked])만 연결 의도를 끈다.
 * 계정 DB가 아니라 기기 값이라 SharedPreferences에 두고, 연결 의도를 만든 계정을 [Links.owner]로 함께 남긴다.
 * 로그인한 계정이 [Links.owner]와 다르거나 앱을 다시 설치해 값이 없으면 [WatchPermissionCoordinator]가
 * 그 계정 프로필의 연결 이력으로 다시 맞춘다(US5-5). [prefs]가 null이면 메모리에만 둔다.
 */
class WatchLinkStore(
    private val prefs: SharedPreferences? = null,
) {
    data class Links(
        val linked: Boolean = false,
        // 설정 "연결 해제"를 눌렀다. 참이면 자동 연결하지 않고 설정의 연결 버튼으로만 다시 연결한다. 이전 버전 값에는 없어 거짓으로 읽는다.
        val userUnlinked: Boolean = false,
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

    /** 설정 "갤럭시 워치 연결". 직접 끊음을 지우고 연결 의도를 켠다. */
    fun linkByUser(owner: String?) = save { it.copy(linked = true, userUnlinked = false, owner = owner) }

    /** 설정 "연결 해제". 직접 끊었다고 남겨 앱을 다시 켜도 자동 연결하지 않는다. */
    fun unlinkByUser() = save { it.copy(linked = false, userUnlinked = true) }

    /**
     * 로그인한 계정이 기기 값의 계정과 다르거나 재설치로 값이 없으면 그 계정으로 새로 맞춘다. 직접 끊은 기록은 기기·계정마다라
     * 새 계정은 끊은 적이 없는 것으로 보고 자동 연결한다(S15P31E104-597).
     */
    fun adopt(owner: String) = save { it.copy(linked = true, userUnlinked = false, owner = owner) }

    /** 같은 계정이면 직접 끊지 않은 한 연결 의도를 켠다. 이전 버전에서 연결을 누르지 않았던 사용자도 여기서 자동 연결된다. */
    fun autoLink() = save { if (it.userUnlinked) it else it.copy(linked = true) }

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
                putBoolean(KEY_USER_UNLINKED, state.value.userUnlinked)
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
            userUnlinked = all[KEY_USER_UNLINKED] as? Boolean ?: false,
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
        private const val KEY_USER_UNLINKED = "userUnlinked"
        private const val KEY_OWNER = "owner"
        private const val CONNECTED_PREFIX = "connectedAt/"
    }
}
