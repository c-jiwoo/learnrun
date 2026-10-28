package com.learnrun.app.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.logging.Logger

/**
 * 심박 공백 보충을 거는 시점(013 US3, T026).
 *
 * - 앱이 화면에 나올 때마다 열린 계정의 완료 기록과 보관된 심박 공백을 기간 제한 없이 다시 확인한다
 *   (US3-4·FR-018). 같은 계정·권한이면 3분 안의 재조회는 생략하고, 화면이 떠 있는 동안 계정이 바뀌면 새 계정에서 확인한다.
 *   보충 결과가 없거나 일부만 채웠어도 다음 재조회 시점에 다시 확인한다. 계정 변경으로 중단된 탐색도 완료로 고정하지 않는다.
 *   worker만 프로세스를 띄운 경우([AppOpenTracker.opens]가 0)는 보지 않는다. 그때는 10분 뒤 worker가 따로 본다.
 * - 이 기기에서 끝냈거나 워치에서 넘겨받은 기록은 바로 한 번 채우고 10분 뒤 worker를 예약한다(US3-2·3).
 *   다른 기기 기록을 내려받은 경우(SYNC_RESTORE)는 그 기기가 채운다.
 * - 보충이 실패해도 기록·결과 표시는 기다리지 않는다. 실패는 다음 시점으로 넘긴다.
 *   10분 뒤 예약(WorkManager)이 실패해도 완료 이벤트 수집은 계속한다.
 */
class WatchBackfillStartup(
    private val accounts: Flow<Id?>,
    private val opens: Flow<Int>,
    private val refreshGate: AppOpenSyncGate,
    private val completions: Flow<RunCompleted>,
    private val backfill: suspend (RunId) -> Unit,
    private val backfillRecent: suspend () -> Unit,
    private val scheduleRetry: (RunId) -> Unit,
    private val scope: CoroutineScope,
) {
    fun install() {
        scope.launch {
            combine(accounts.filterNotNull().distinctUntilChanged(), opens.filter { it > 0 }) { account, _ -> account }
                .collect { account -> quietly { if (refreshGate.shouldSync(account)) backfillRecent() } }
        }
        scope.launch {
            completions.collect { event ->
                if (event.origin in OWN_ORIGINS) {
                    // Health Connect 읽기가 느려도 다음 완료 이벤트를 막지 않는다.
                    scope.launch { quietly { backfill(event.runId) } }
                    quietly { scheduleRetry(event.runId) }
                }
            }
        }
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 심박 보충 시작 실패: ${e.javaClass.simpleName}")
            null
        }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchBackfillStartup::class.java.name)
        val OWN_ORIGINS = setOf(CompletionOrigin.LOCAL_FINISH, CompletionOrigin.WATCH_TRANSFER)
    }
}
