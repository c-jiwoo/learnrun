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
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.SyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * 010 FeedbackRepository 구현(T032). 화면은 Room만 읽고, 서버 상태는 결과 화면 polling·보강 요청·증분 조회로 Room에 채운다.
 * 증분 조회는 001 [SyncCoordinator]의 마지막 성공 시각이 바뀔 때 이어서 부른다(001 동기화 코드는 고치지 않는다).
 * 반응(진입·노출·도움이 됐어요)은 기기에 먼저 남기고, 서버 전송(outbox)은 T066이 더한다.
 * 서버 상태를 받기 전이라도 시작 snapshot에 AI 동의 참조가 없거나 지금 기기의 AI 피드백 동의가 GRANTED가 아니면 기다리지 않고
 * [FeedbackView.ConsentOff]를 낸다(T049). 이미 받은 서버 결과는 동의를 바꿔도 그대로 보여 준다(철회 전 문장 유지, spec US3-1).
 */
class DefaultFeedbackRepository(
    private val databases: UserDatabaseProvider,
    private val api: FeedbackApi,
    syncCoordinator: SyncCoordinator,
    private val consents: ConsentRepository,
    private val clock: Clock,
    scope: CoroutineScope,
) : FeedbackRepository {
    private val poller = FeedbackPoller(api, clock, store = { store(it) })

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
                val id = runId.toString()
                combine(
                    dao.observeResult(id),
                    dao.observeReaction(id),
                    dao.observeRunWithoutAiConsent(id),
                    consents.observeEffective().map { it.isGranted(ConsentKind.AI_FEEDBACK) },
                ) { result, reaction, withoutConsentRef, granted ->
                    val view = toView(result, reaction)
                    if (view == FeedbackView.Waiting && (withoutConsentRef || !granted)) FeedbackView.ConsentOff else view
                }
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
    ): Job =
        scope.launch {
            val synced =
                databases.observeAccount(flowOf(false)) { db, _ -> db.feedbackDao().observeRunSynced(runId.toString()) }
            poller.poll(runId, until, synced)
        }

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
        var cursor =
            databases
                .currentOrNull()
                ?.syncCursorDao()
                ?.get(userId.toString(), STREAM)
                ?.cursor
        // run 행이 없어 저장하지 못한 결과가 나온 뒤로는 cursor를 저장하지 않는다. 다음 증분 조회가 그 페이지부터 다시 받고,
        // 그사이 run이 복원됐으면 그때 저장한다(001 ChangePuller와 같은 방식). 이미 저장한 결과는 같은 값이라 다시 써도 바뀌지 않는다.
        var held = false
        while (true) {
            val page =
                when (val result = apiCall { api.listFeedbackChanges(cursor) }) {
                    is DomainResult.Success -> result.value
                    is DomainResult.Failure -> return result
                }
            var skipped = false
            page.items.forEach { if (!store(it)) skipped = true }
            if (!held) {
                // 이 페이지에서 건너뛴 결과가 있으면 이 페이지를 요청한 cursor를 남긴다.
                val saved = if (skipped) cursor else page.nextCursor
                databases.write { db, _ ->
                    db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), STREAM, saved, null))
                    DomainResult.Success(Unit)
                }
            }
            if (skipped) held = true
            if (!page.hasMore || page.items.isEmpty()) return DomainResult.Success(Unit)
            cursor = page.nextCursor
        }
    }

    // 이 기기에 run 행이 있을 때만 저장한다(feedback_results는 runs FK). run이 없으면 false를 돌려 증분 조회가 cursor를 붙잡게 한다.
    // 알 수 없는 상태 값은 저장하지 않고 넘긴다(NetworkJson 규칙).
    private suspend fun store(dto: FeedbackViewDto): Boolean {
        val entity = dto.toEntity() ?: return true
        val stored =
            databases.write { db, _ ->
                val dao = db.feedbackDao()
                val exists = dao.runExists(entity.runId)
                if (exists) dao.upsertResultIfNewer(entity)
                DomainResult.Success(exists)
            }
        return (stored as? DomainResult.Success)?.value ?: false
    }

    private companion object {
        const val STREAM = "feedback"
    }
}
