package com.learnrun.app.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * 심박 공백 보충을 거는 시점(013 US3, T026).
 *
 * - 계정 DB가 열리면 그 계정에서 한 번, 최근에 끝난 워치 기록의 남은 공백을 다시 채운다(다음 앱 실행, US3-4).
 *   [backfillRecent]가 false를 돌려주면(조회 실패, 권한 없음, 계정 변경으로 중단) 끝난 것으로 두지 않고 그 계정이 다시 열릴 때 또 본다.
 *   공백만 남은 기록은 대기 목록이 보관해 다음 앱 실행에서 다시 보므로 같은 프로세스에서는 다시 탐색하지 않는다.
 * - 이 기기에서 끝냈거나 워치에서 넘겨받은 기록은 바로 한 번 채우고 10분 뒤 worker를 예약한다(US3-2·3).
 *   다른 기기 기록을 내려받은 경우(SYNC_RESTORE)는 그 기기가 채운다.
 * - 보충이 실패해도 기록·결과 표시는 기다리지 않는다. 실패는 다음 시점으로 넘긴다.
 *   10분 뒤 예약(WorkManager)이 실패해도 완료 이벤트 수집은 계속한다.
 */
class WatchBackfillStartup(
    private val accounts: Flow<Id?>,
    private val completions: Flow<RunCompleted>,
    private val backfill: suspend (RunId) -> Unit,
    private val backfillRecent: suspend () -> Boolean,
    private val scheduleRetry: (RunId) -> Unit,
    private val scope: CoroutineScope,
) {
    private val done = ConcurrentHashMap.newKeySet<Id>()

    fun install() {
        scope.launch {
            accounts.filterNotNull().collect { account ->
                if (account !in done && quietly { backfillRecent() } == true) done.add(account)
            }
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
