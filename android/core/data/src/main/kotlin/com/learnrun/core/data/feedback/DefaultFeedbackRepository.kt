package com.learnrun.core.data.feedback

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.SyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * 010 FeedbackRepository 구현(T032). 화면은 Room만 읽고, 서버 상태는 결과 화면 polling·보강 요청·증분 조회로 Room에 채운다.
 * 증분 조회는 001 [SyncCoordinator]의 마지막 성공 시각이 바뀔 때 이어서 부른다(001 동기화 코드는 고치지 않는다).
 * 반응(진입·노출·도움이 됐어요)은 기기에 먼저 남기고, 서버 전송(outbox)은 T066이 더한다.
 */
class DefaultFeedbackRepository(
    private val databases: UserDatabaseProvider,
    private val api: FeedbackApi,
    syncCoordinator: SyncCoordinator,
    private val clock: Clock,
    scope: CoroutineScope,
) : FeedbackRepository {
    private val poller = FeedbackPoller(api, clock, ::store)

    init {
        scope.launch {
            syncCoordinator
                .observeStatus()
                .mapNotNull { it.lastSucceededAt }
                .distinctUntilChanged()
                .collect { syncChanges() }
        }
    }

    override fun observe(runId: RunId): Flow<FeedbackView> =
        databases
            .observeAccount(flowOf(FeedbackView.Waiting)) { db, _ ->
                val dao = db.feedbackDao()
                combine(dao.observeResult(runId.toString()), dao.observeReaction(runId.toString()), ::toView)
            }.distinctUntilChanged()

    override suspend fun request(runId: RunId): DomainResult<Unit> =
        when (val result = apiCall { api.ensureRunFeedback(UUID.fromString(runId.toString())) }) {
            is DomainResult.Success -> {
                store(result.value)
                DomainResult.Success(Unit)
            }

            is DomainResult.Failure -> {
                result
            }
        }

    override fun startResultPolling(
        runId: RunId,
        until: Instant,
        scope: CoroutineScope,
    ): Job = scope.launch { poller.poll(runId, until) }

    override suspend fun markResultOpened(
        runId: RunId,
        at: Instant,
    ): Instant {
        val stored =
            databases.write { db, _ ->
                val dao = db.feedbackDao()
                dao.insertReactionIfAbsent(FeedbackReactionEntity(runId.toString(), at, null, null))
                DomainResult.Success(dao.getReaction(runId.toString())?.resultOpenedAt)
            }
        return (stored as? DomainResult.Success)?.value ?: at
    }

    override suspend fun markShownOnResult(
        runId: RunId,
        at: Instant,
    ) {
        databases.write { db, _ -> DomainResult.Success(db.feedbackDao().markShownOnResult(runId.toString(), at)) }
    }

    override suspend fun markHelpful(
        runId: RunId,
        at: Instant,
    ): DomainResult<Unit> =
        databases.write { db, _ ->
            db.feedbackDao().markHelpful(runId.toString(), at)
            DomainResult.Success(Unit)
        }

    override suspend fun syncChanges(): DomainResult<Unit> {
        val userId = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
        while (true) {
            val cursor =
                databases
                    .currentOrNull()
                    ?.syncCursorDao()
                    ?.get(userId.toString(), STREAM)
                    ?.cursor
            val page =
                when (val result = apiCall { api.listFeedbackChanges(cursor) }) {
                    is DomainResult.Success -> result.value
                    is DomainResult.Failure -> return result
                }
            page.items.forEach { store(it) }
            databases.write { db, _ ->
                db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), STREAM, page.nextCursor, null))
                DomainResult.Success(Unit)
            }
            if (!page.hasMore) return DomainResult.Success(Unit)
        }
    }

    // 이 기기에 run 행이 있을 때만 저장한다(feedback_results는 runs FK). 없는 run은 run 복원 뒤 다음 증분 조회가 채운다.
    private suspend fun store(dto: FeedbackViewDto) {
        val entity = dto.toEntity() ?: return
        databases.write { db, _ ->
            val dao = db.feedbackDao()
            if (dao.runExists(entity.runId)) dao.upsertResult(entity)
            DomainResult.Success(Unit)
        }
    }

    private companion object {
        const val STREAM = "feedback"
    }
}
