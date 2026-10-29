package com.learnrun.core.data.watch

import android.content.SharedPreferences
import com.learnrun.core.data.auth.AccountDeletionHook
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserId
import java.util.UUID

/** 계정별 심박 보충 대기 ID. 공백이 모두 메워지거나 기록이 삭제되거나 계정이 삭제될 때까지 보관한다. */
class PendingHeartRateBackfillStore(
    private val prefs: SharedPreferences? = null,
) : AccountDeletionHook {
    private val memory = mutableMapOf<UserId, Set<RunId>>()

    @Synchronized
    fun ids(owner: UserId): Set<RunId> =
        if (prefs == null) {
            memory[owner].orEmpty()
        } else {
            prefs
                .getStringSet(owner.toString(), emptySet())
                .orEmpty()
                .mapNotNull { value ->
                    runCatching { Id(UUID.fromString(value)) }.getOrNull()
                }.toSet()
        }

    @Synchronized
    fun add(
        owner: UserId,
        id: RunId,
    ) = save(owner, ids(owner) + id)

    @Synchronized
    fun remove(
        owner: UserId,
        id: RunId,
    ) = save(owner, ids(owner) - id)

    @Synchronized
    fun clear(owner: UserId) = save(owner, emptySet())

    override suspend fun onAccountDeleted(userId: UserId?) {
        userId?.let(::clear)
    }

    private fun save(
        owner: UserId,
        ids: Set<RunId>,
    ) {
        if (prefs == null) {
            memory[owner] = ids.toSet()
        } else {
            // 다음 프로세스가 이어서 읽도록 완료를 확인한다. 실패해도 다음 전체 탐색에서 다시 찾는다.
            val editor = prefs.edit()
            if (ids.isEmpty()) editor.remove(owner.toString()) else editor.putStringSet(owner.toString(), ids.map { it.toString() }.toSet())
            check(editor.commit()) { "심박 보충 대기 저장 실패" }
        }
    }

    companion object {
        const val PREFS_NAME = "pending_heart_rate_backfill"
    }
}
