package com.learnrun.app.watch

import com.learnrun.core.data.health.WeightImportOutcome
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.util.logging.Logger

/**
 * 앱을 열 때 Health Connect 체중을 가져온다(013 US4, T030, FR-027, SC-006).
 *
 * - 앱이 화면에 나올 때마다(처음 실행, 백그라운드에서 돌아옴) 열린 계정으로 가져온다. 같은 계정·권한이면 3분 안의 재조회는 생략한다.
 *   화면이 떠 있는 동안 계정이 바뀌어도 새 계정으로 가져온다. worker만 프로세스를 띄운 경우([AppOpenTracker.opens]가 0)는 가져오지 않는다.
 * - 권한이 없으면 가져오지 않는다. 설정 화면은 [com.learnrun.core.data.health.HealthConnectPermissionStore]를 구독해 거절 상태를 안내한다.
 * - 실패해도 앱 시작을 막지 않는다. 토큰이 남지 않으므로 다음에 앱을 열 때 다시 읽는다.
 */
class HealthConnectStartupSync(
    private val accounts: Flow<Id?>,
    private val opens: Flow<Int>,
    private val refreshGate: AppOpenSyncGate,
    private val importWeights: suspend (Id) -> WeightImportOutcome,
    private val scope: CoroutineScope,
) {
    fun install() {
        combine(accounts.filterNotNull().distinctUntilChanged(), opens.filter { it > 0 }) { account, _ -> account }
            .onEach { account ->
                try {
                    if (refreshGate.shouldSync(account)) importWeights(account)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warning("Health Connect 체중 가져오기 실패: ${e.javaClass.simpleName}")
                }
            }.launchIn(scope)
    }

    private companion object {
        val logger: Logger = Logger.getLogger(HealthConnectStartupSync::class.java.name)
    }
}
