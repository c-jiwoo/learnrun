package com.learnrun.core.data.records

import android.database.sqlite.SQLiteException
import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** hot 이벤트는 즉시 구독하고, 계정 DB를 열 때 저장된 복원 출처도 관찰한다. */
class RunCompletedSubscriber(
    private val runs: RunRepository,
    private val databases: UserDatabaseProvider,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val milestones: MilestoneOnRunCompleted? = null,
) {
    private val installed = AtomicBoolean()

    fun install() {
        if (!installed.compareAndSet(false, true)) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runs.completedEvents.collect { event ->
                val captured = databases.current.value
                if (captured != null && milestones != null) {
                    try {
                        milestones.apply(captured, event.runId.toString(), event.origin)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SQLiteException) {
                        logFailure(e)
                    } catch (e: IllegalStateException) {
                        logFailure(e)
                    }
                }
                if (event.origin == CompletionOrigin.SYNC_RESTORE) {
                    val opened = databases.current.value ?: return@collect
                    try {
                        recover(opened)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SQLiteException) {
                        logFailure(e)
                    } catch (e: IllegalStateException) {
                        logFailure(e)
                    }
                }
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            databases.current.collectLatest { opened ->
                if (opened == null || milestones == null) return@collectLatest
                opened.database
                    .distanceMilestoneDao()
                    .observeUnprocessed(opened.userId.toString())
                    .onEach { ids ->
                        for (id in ids) {
                            val origin =
                                opened.database
                                    .runCompletionOriginDao()
                                    .get(id)
                                    ?.origin ?: continue
                            milestones.apply(opened, id, origin)
                        }
                    }.retryWhen { cause, attempt ->
                        if ((cause is SQLiteException || cause is IllegalStateException) && attempt < 2 &&
                            databases.current.value === opened
                        ) {
                            delay(500L * (attempt + 1))
                            true
                        } else {
                            false
                        }
                    }.catch { cause ->
                        if (cause is SQLiteException || cause is IllegalStateException) logFailure(cause) else throw cause
                    }.collect {}
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            databases.current.collectLatest { opened ->
                if (opened == null) return@collectLatest
                opened.database
                    .runResultViewDao()
                    .observeUnseenRestores(opened.userId.toString())
                    .onEach { if (it.isNotEmpty()) recover(opened) }
                    .retryWhen { cause, attempt ->
                        if ((cause is SQLiteException || cause is IllegalStateException) && attempt < 2 &&
                            databases.current.value === opened
                        ) {
                            delay(500L * (attempt + 1))
                            true
                        } else {
                            false
                        }
                    }.catch { cause ->
                        if (cause is SQLiteException || cause is IllegalStateException) logFailure(cause) else throw cause
                    }.collect {}
            }
        }
    }

    private suspend fun recover(opened: UserDatabaseProvider.OpenedDatabase) {
        if (databases.current.value !== opened) return
        // 캡처한 계정 DB에만 쓴다. 계정 전환 뒤 같은 runId가 있어도 새 계정에 이벤트를 적용하지 않는다.
        opened.database.runResultViewDao().recoverRestored(opened.userId.toString(), clock.now())
    }

    private fun logFailure(cause: Throwable) {
        // 실패한 출처 행은 그대로 남고 다음 재시도·DB 열기에서 다시 처리한다.
        Log.w("RecordsCompletion", "completion processing unavailable: ${cause.javaClass.simpleName}")
    }
}
