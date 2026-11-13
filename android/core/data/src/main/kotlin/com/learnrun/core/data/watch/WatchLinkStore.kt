package com.learnrun.core.data.watch

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/**
 * 이 기기의 워치 연결 의도, 계정마다 사용자가 직접 끊었는지, node별 마지막 연결 시각.
 * 2026-11-14(S15P31E104-597)부터 페어링된 워치는 자동으로 연결로 보고, 설정에서 직접 끊은 계정([Links.unlinkedOwners])만 연결 의도를 끈다.
 * 계정 DB가 아니라 기기 값이라 SharedPreferences에 두고, 연결 의도를 만든 계정을 [Links.owner]로 함께 남긴다.
 * 로그인한 계정이 [Links.owner]와 다르거나 앱을 다시 설치해 값이 없으면 [WatchPermissionCoordinator]가
 * 그 계정으로 다시 맞춘다(US5-5). [prefs]가 null이면 메모리에만 둔다.
 */
class WatchLinkStore(
    private val prefs: SharedPreferences? = null,
) {
    data class Links(
        val linked: Boolean = false,
        // 연결 의도를 정한 계정 id. 다른 계정의 의도가 이 계정 프로필에 쓰이지 않게 한다.
        val owner: String? = null,
        // 설정 "연결 해제"를 누른 계정. 이 기기에서 다른 계정을 거쳐 돌아와도 끊은 기록이 남아 자동 연결하지 않는다.
        // 계정 없이 끊으면 [NO_OWNER]로 남긴다.
        val unlinkedOwners: Set<String> = emptySet(),
        val lastConnectedAt: Map<String, Instant> = emptyMap(),
    ) {
        /** 지금 계정이 설정에서 직접 끊었다. 참이면 자동 연결하지 않고 설정의 연결 버튼으로만 다시 연결한다. */
        val userUnlinked: Boolean get() = (owner ?: NO_OWNER) in unlinkedOwners
    }

    private val state = MutableStateFlow(load())

    val current: Links get() = state.value

    fun observe(): Flow<Links> = state.asStateFlow()

    fun setLinked(
        linked: Boolean,
        owner: String? = current.owner,
    ) = save { it.copy(linked = linked, owner = owner) }

    /** 설정 "갤럭시 워치 연결". 그 계정의 직접 끊음을 지우고 연결 의도를 켠다. */
    fun linkByUser(owner: String?) =
        save { it.copy(linked = true, owner = owner, unlinkedOwners = it.unlinkedOwners - (owner ?: NO_OWNER)) }

    /** 설정 "연결 해제". 지금 계정이 직접 끊었다고 남겨 앱을 다시 켜거나 다른 계정을 거쳐 돌아와도 자동 연결하지 않는다. */
    fun unlinkByUser() = save { it.copy(linked = false, unlinkedOwners = it.unlinkedOwners + (it.owner ?: NO_OWNER)) }

    /**
     * 로그인한 계정이 기기 값의 계정과 다르거나 재설치로 값이 없으면 그 계정으로 새로 맞춘다. 그 계정이 이 기기에서 직접 끊은 적이
     * 없으면 자동 연결하고, 끊은 적이 있으면 연결 의도를 끈 채로 둔다(S15P31E104-597).
     */
    fun adopt(owner: String) = save { it.copy(linked = owner !in it.unlinkedOwners, owner = owner) }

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
                state.value.owner?.let { putString(KEY_OWNER, it) }
                // 저장소가 넘겨준 집합을 그대로 고치지 않도록 새 집합으로 넣는다.
                if (state.value.unlinkedOwners.isNotEmpty()) putStringSet(KEY_UNLINKED_OWNERS, HashSet(state.value.unlinkedOwners))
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
            unlinkedOwners = (all[KEY_UNLINKED_OWNERS] as? Set<*>)?.filterIsInstance<String>()?.toSet().orEmpty(),
            lastConnectedAt =
                all
                    .filterKeys { it.startsWith(CONNECTED_PREFIX) }
                    .mapNotNull { (key, value) -> (value as? Long)?.let { key.removePrefix(CONNECTED_PREFIX) to Instant.ofEpochMilli(it) } }
                    .toMap(),
        )
    }

    companion object {
        const val PREFS_NAME = "learnrun-watch-link"

        // 계정 없이 끊은 기록의 자리. 계정 id(UUID)와 겹치지 않는다.
        const val NO_OWNER = ""
        private const val KEY_LINKED = "linked"
        private const val KEY_OWNER = "owner"
        private const val KEY_UNLINKED_OWNERS = "unlinkedOwners"
        private const val CONNECTED_PREFIX = "connectedAt/"
    }
}
