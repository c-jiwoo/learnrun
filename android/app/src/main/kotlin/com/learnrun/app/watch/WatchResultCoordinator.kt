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

/** 아직 보지 않은 워치 결과의 runId 보관. 앱은 SharedPreferences에 둔다. */
interface WatchResultPending {
    fun all(): List<RunId>

    fun add(runId: RunId)

    fun remove(runId: RunId)
}

class PrefsWatchResultPending(
    private val prefs: SharedPreferences,
) : WatchResultPending {
    override fun all(): List<RunId> =
        prefs
            .getStringSet(KEY_PENDING, emptySet())
            .orEmpty()
            .sorted()
            .map { Id(UUID.fromString(it)) }

    override fun add(runId: RunId) = save(raw() + runId.toString())

    override fun remove(runId: RunId) = save(raw() - runId.toString())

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
    // 지금 열린 계정의 기록인지. 계정 구분 없이 남는 대기 목록이라 다른 계정의 결과로 보내지 않는다(S15P31E104-415).
    private val ownsRun: suspend (RunId) -> Boolean = { true },
) {
    private val mutex = Mutex()

    suspend fun onImported(runId: RunId) {
        mutex.withLock { pending.add(runId) }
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
            // 다른 계정의 결과는 남겨 둔다. 그 계정으로 다시 로그인하면 보여 준다.
            val next = pending.all().firstOrNull { ownsRun(it) } ?: return@withLock
            if (holder.snapshot.value != null || holder.finishedRun.value != null) return@withLock
            if (recoveryPending()) return@withLock
            if (assessmentPending()) return@withLock
            pending.remove(next)
            holder.markFinished(next)
        }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchResultCoordinator::class.java.name)
    }
}
