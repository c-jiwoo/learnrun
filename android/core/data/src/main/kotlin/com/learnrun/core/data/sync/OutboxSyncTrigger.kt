package com.learnrun.core.data.sync

import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

/**
 * 열린 계정 DB의 outbox에 새 행이 생기면 [SyncReason.LOCAL_CHANGE]로 전송을 요청한다(T188).
 * 온보딩·프로필·체중·stage 등 [OutboxWriter]로 쓰는 모든 로컬 변경이 다음 cold start·로그인·연결 복구를 기다리지 않게 한다.
 * - repository마다 부르지 않고 outbox 테이블 하나를 본다. Room 관찰 쿼리는 트랜잭션이 커밋된 뒤에만 다시 읽으므로
 *   커밋 전이나 롤백된 행으로는 요청하지 않는다.
 * - 처음 보는 mutationId가 있을 때만 요청한다. 전송 결과 반영(상태 변경·삭제)이나 같은 행 덮어쓰기는 요청하지 않는다.
 *   계정 DB가 열린 직후 남아 있던 행도 한 번 요청한다.
 * - LOCAL_CHANGE는 계정별 unique work(KEEP) 예약만 하므로 연속 저장의 요청은 대기 중인 작업 하나로 합쳐진다.
 *   실행 중인 작업이 받지 못한 새 행은 [SyncCoordinatorImpl]이 같은 전송에서 다시 돌아 보낸다.
 * app의 Application이 [install]한다.
 */
class OutboxSyncTrigger(
    private val databases: UserDatabaseProvider,
    private val sync: SyncCoordinator,
    private val scope: CoroutineScope,
) {
    fun install() {
        scope.launch {
            // 요청이나 관찰이 한 번 실패해도 프로세스가 끝날 때까지 끊기지 않게 한다. 다시 붙으면 남은 행으로 한 번 요청한다.
            newRows()
                .retryWhen { e, _ ->
                    if (e is CancellationException) return@retryWhen false
                    Log.w(TAG, "outbox observe failed: ${e.javaClass.simpleName}")
                    delay(RETRY_MS)
                    true
                }.collect { request() }
        }
    }

    private fun request() {
        try {
            sync.requestSync(SyncReason.LOCAL_CHANGE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 이번 요청을 놓쳐도 다음 새 행이나 앱 복귀·연결 복구·종료 저장 요청으로 보낸다.
            Log.w(TAG, "requestSync failed: ${e.javaClass.simpleName}")
        }
    }

    /** 새 mutationId가 보일 때마다 한 번 내보낸다. 계정이 바뀌면 그 계정 DB를 처음부터 다시 본다. */
    internal fun newRows(): Flow<Unit> =
        databases.observeAccount { db, _ ->
            flow {
                var seen = emptySet<String>()
                db.outboxDao().observeMutationIds().collect { ids ->
                    val current = ids.toSet()
                    val added = current.any { it !in seen }
                    seen = current
                    if (added) emit(Unit)
                }
            }
        }

    private companion object {
        const val TAG = "OutboxSyncTrigger"
        const val RETRY_MS = 1_000L
    }
}
