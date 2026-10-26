package com.learnrun.wear.run

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.domain.model.RunId
import com.learnrun.wear.storage.StoredWatchRunStore
import java.time.Instant

/** "이어서 달릴까요?"에 보여 줄 값(013 US6-6). */
data class WearRecoveryPrompt(
    val runId: RunId,
    val elapsedMs: Long,
    val distanceMeters: Double,
    val lastCheckpointAt: Instant,
)

/**
 * 강제 종료 뒤 기록 복구(013 US6, T040). 앱을 다시 열면 기록 중이던 보관 기록을 찾아 묻고, 이어 가면 마지막 중간 저장 지점부터 잇는다.
 * 이어 가지 않으면 중간 저장 지점에서 끝낸 것으로 두고 phone에 보낸다(006 복구 규칙과 같다).
 */
class WearRunRecovery(
    private val store: StoredWatchRunStore,
) {
    fun pending(): StoredWatchRun? =
        store.list().firstOrNull {
            it.state == StoredWatchRunState.RECORDING ||
                it.state == StoredWatchRunState.PAUSED
        }

    fun prompt(run: StoredWatchRun): WearRecoveryPrompt? {
        val checkpoint = run.checkpoint ?: return null
        return WearRecoveryPrompt(run.runId, checkpoint.elapsedMs, checkpoint.distanceMeters, checkpoint.at)
    }
}
