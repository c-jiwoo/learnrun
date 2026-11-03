package com.learnrun.app.watch

import android.content.SharedPreferences
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.logging.Logger

/** 아직 보지 않은 워치 결과. [owner]는 저장한 계정이다. 이 형식 전에 저장한 항목은 null이다. */
data class PendingWatchResult(
    val runId: RunId,
    val owner: Id?,
)

/** 아직 보지 않은 워치 결과 보관. 계정 DB 밖에 있어 계정을 같이 둔다(S15P31E104-415). 앱은 SharedPreferences에 둔다. */
interface WatchResultPending {
    fun all(): List<PendingWatchResult>

    fun add(
        runId: RunId,
        owner: Id?,
    )

    fun remove(runId: RunId)

    /** 계정 삭제·기록 초기화 때 그 계정 항목을 지운다. */
    fun removeOwner(owner: Id)
}

class PrefsWatchResultPending(
    private val prefs: SharedPreferences,
) : WatchResultPending {
    // 항목은 "owner/runId"다. 계정을 같이 두기 전 항목은 "runId"만 있다.
    override fun all(): List<PendingWatchResult> = raw().sorted().mapNotNull(::parse)

    override fun add(
        runId: RunId,
        owner: Id?,
    ) = save(raw().filterNot { parse(it)?.runId == runId }.toSet() + (owner?.let { "$it/$runId" } ?: runId.toString()))

    override fun remove(runId: RunId) = save(raw().filterNot { parse(it)?.runId == runId }.toSet())

    override fun removeOwner(owner: Id) = save(raw().filterNot { parse(it)?.owner == owner }.toSet())

    private fun parse(value: String): PendingWatchResult? =
        runCatching {
            val parts = value.split('/')
            when (parts.size) {
                1 -> PendingWatchResult(Id(UUID.fromString(parts[0])), null)
                2 -> PendingWatchResult(Id(UUID.fromString(parts[1])), Id(UUID.fromString(parts[0])))
                else -> null
            }
        }.getOrNull()

    private fun raw(): Set<String> = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty()

    private fun save(value: Set<String>) = prefs.edit().putStringSet(KEY_PENDING, value).apply()

    companion object {
        const val PREFS_NAME = "watch_results"
        private const val KEY_PENDING = "pending"
    }
}

/**
 * 워치에서 넘어온 기록의 후처리와 결과 화면 연결(013 US6, T043, contracts/watch-transfer.md 5절).
 *
 * - 저장 뒤 009 [PendingReportFinalizer]로 DEM GAP·008 피로·판정·004 요청을 한 번에 돌린다. 소속 주는 001에 저장된 snapshot 값이다.
 * - 아직 보지 않은 결과는 종료 처리 전에 [pending]에 남겨 프로세스가 죽어도 잃지 않는다(FR-026). 결과 알림은 [notify]가 띄운다.
 * - 달리는 중이거나 이어 달리기 질문([recoveryPending]), 측정 후 선택([assessmentPending])이 있으면 그것을 먼저 보여 주고,
 *   앱이 앞에 올 때 006 "화면 밖에서 끝난 run" 경로로 결과 화면을 연다.
 */
class WatchResultCoordinator(
    private val pending: WatchResultPending,
    private val finalizer: PendingReportFinalizer,
    private val holder: ActiveRunSessionHolder,
    private val recoveryPending: suspend () -> Boolean,
    private val assessmentPending: suspend () -> Boolean,
    private val notify: (RunId) -> Unit,
    // 지금 열린 계정. 대기 항목에 같이 저장하고, 다른 계정의 결과로 보내지 않는다(S15P31E104-415).
    private val currentAccount: () -> Id? = { null },
    // 계정을 같이 두기 전 항목은 그 기록이 지금 열린 계정 DB에 있을 때만 보낸다.
    private val ownsRun: suspend (RunId) -> Boolean = { true },
) {
    private val mutex = Mutex()

    suspend fun onImported(runId: RunId) {
        mutex.withLock { pending.add(runId, currentAccount()) }
        try {
            finalizer.finalize(runId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 기록 종료 처리 실패: ${e.javaClass.simpleName}")
        }
        try {
            notify(runId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 결과 알림 실패: ${e.javaClass.simpleName}")
        }
        showIfIdle()
    }

    /** 앱이 앞에 올 때 부른다. 보여 줄 결과가 있고 다른 화면이 먼저가 아니면 결과로 보낸다. */
    suspend fun showIfIdle() =
        mutex.withLock {
            // 다른 계정의 결과는 남겨 둔다. 그 계정으로 다시 로그인하면 보여 준다. 계정을 지우면 [onAccountDeleted]가 지운다.
            // 계정 DB가 닫혀 있으면 누구 결과인지 판단하지 않는다.
            val current = currentAccount() ?: return@withLock
            var next: RunId? = null
            for (item in pending.all()) {
                if (item.owner != null) {
                    if (item.owner == current) next = item.runId else continue
                } else if (ownsRun(item.runId)) {
                    next = item.runId
                } else {
                    // 계정을 같이 두기 전 항목이 지금 계정 기록이 아니면 버린다. 주인을 알 수 없어 계정 삭제로도 지울 수 없다.
                    // 결과 화면만 다시 뜨지 않고 기록은 그 계정의 기록 탭에 남아 있다.
                    pending.remove(item.runId)
                    continue
                }
                break
            }
            next ?: return@withLock
            if (holder.snapshot.value != null || holder.finishedRun.value != null) return@withLock
            if (recoveryPending()) return@withLock
            if (assessmentPending()) return@withLock
            pending.remove(next)
            holder.markFinished(next)
        }

    /** 계정 삭제·기록 초기화 뒤 그 계정의 대기 결과를 지운다. 그 기록은 더는 없다. */
    suspend fun onAccountDeleted(userId: Id?) {
        userId ?: return
        mutex.withLock { pending.removeOwner(userId) }
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchResultCoordinator::class.java.name)
    }
}
