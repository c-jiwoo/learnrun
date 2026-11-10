package com.learnrun.core.data.feedback

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.PlacementCandidate
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * 010 FeedbackRepository 구현(T032). 화면은 Room만 읽고, 서버 상태는 결과 화면 polling·보강 요청·증분 조회로 Room에 채운다.
 * 증분 조회는 001 [SyncCoordinator]의 마지막 성공 시각이 바뀔 때 이어서 부른다.
 * 반응(진입·노출·도움이 됐어요)과 outbox는 같은 Room 트랜잭션에 기록한다.
 * 서버 상태를 받기 전이라도 시작 snapshot에 AI 동의 참조가 없거나 지금 기기의 AI 피드백 동의가 GRANTED가 아니면 기다리지 않고
 * [FeedbackView.ConsentOff]를 낸다(T049). 이미 받은 서버 결과는 동의를 바꿔도 그대로 보여 준다(철회 전 문장 유지, spec US3-1).
 */
class DefaultFeedbackRepository(
    private val databases: UserDatabaseProvider,
    private val api: FeedbackApi,
    private val syncCoordinator: SyncCoordinator,
    private val consents: ConsentRepository,
    private val clock: Clock,
    scope: CoroutineScope,
    private val outbox: OutboxWriter,
) : FeedbackRepository {
    private val poller = FeedbackPoller(api, clock, store = { store(it) })

    // run별로 서버가 확정 응답(성공·4xx)을 준 마지막 재조회 시각. 같은 run을 짧은 간격으로 다시 묻지 않게 한다. 네트워크 오류·5xx는
    // 기록하지 않아 바로 다시 물을 수 있다. 계정이 바뀌면 비운다(기기 메모리 기준, 프로세스가 다시 뜨면 비운다).
    private val refreshedAt = ConcurrentHashMap<String, Instant>()

    // 지금 조회 중인 run. 상세 진입과 동기화 뒤 재조회가 같은 run을 동시에 부르지 않게 한다.
    private val refreshing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // refreshedAt이 어느 계정의 기록인지.
    private val refreshOwner = AtomicReference<String?>(null)

    init {
        scope.launch {
            syncCoordinator
                .observeStatus()
                .mapNotNull { it.lastSucceededAt }
                .distinctUntilChanged()
                // 계정 DB가 닫히는 중(로그아웃·계정 전환)이면 Room이 예외를 던진다. 다음 동기화 때 다시 받으므로 여기서 삼켜 scope 밖으로 새지 않게 한다.
                .collect { quietly { syncChanges() } }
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
                    dao.observeInvalidMeasurement(id),
                ) { result, reaction, withoutConsentRef, granted, invalidMeasurement ->
                    val view = toView(result, reaction)
                    when {
                        // 무효 측정은 서버가 요청을 만들지 않으므로 서버 응답을 기다리지 않는다(spec Clarifications 2026-10-30).
                        invalidMeasurement -> FeedbackView.Empty(FeedbackEmptyReason.NOT_APPLICABLE)

                        view == FeedbackView.Waiting && (withoutConsentRef || !granted) -> FeedbackView.ConsentOff

                        else -> view
                    }
                }
            }.distinctUntilChanged()

    override fun observePlacementCandidate(): Flow<PlacementCandidate?> =
        databases
            .observeAccount(flowOf(null)) { db, userId ->
                db.feedbackDao().observePlacementCandidate(userId.toString()).map { row ->
                    row?.let { PlacementCandidate(RunId(UUID.fromString(it.runId)), it.stageRunSaved) }
                }
            }.distinctUntilChanged()

    override suspend fun opensOnResultScreen(runId: RunId): Boolean =
        databases
            .currentOrNull()
            ?.feedbackDao()
            ?.isAssessmentRun(runId.toString())
            ?.not() ?: true

    // 상세 화면 flow 안에서 부르므로 DB가 닫혀도 예외를 내지 않는다. 다음 진입이나 동기화 때 다시 받는다.
    override suspend fun refreshPending(runId: RunId) =
        quietly {
            val db = databases.currentOrNull() ?: return@quietly
            val id = runId.toString()
            if (db.feedbackDao().isAwaitingFeedback(id)) refreshOnce(id)
        }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FeedbackRepository", "피드백을 다시 받지 못했어요: ${e.javaClass.simpleName}")
        }
    }

    // 증분 조회 뒤, 끝난 지 얼마 안 된 run 가운데 결과가 아직 없는 몇 개만 다시 받는다. 동기화가 다시 돌지 않으면 받을 기회가 없어서다.
    private suspend fun refreshRecentPending() {
        val db = databases.currentOrNull() ?: return
        db
            .feedbackDao()
            .listAwaitingFeedback(clock.now().minus(RECENT_WINDOW), RECENT_LIMIT)
            .forEach { refreshOnce(it) }
    }

    private suspend fun refreshOnce(runId: String) {
        val owner = databases.currentUserId()?.toString() ?: return
        if (refreshOwner.getAndSet(owner) != owner) refreshedAt.clear()
        // 조회 중 표시를 먼저 원자적으로 잡고 간격을 본다. 앞선 호출은 표시를 풀기 전에 시각을 남기므로 뒤 호출이 그 시각을 본다.
        if (!refreshing.add(runId)) return
        try {
            val now = clock.now()
            refreshedAt.entries.removeIf { Duration.between(it.value, now) >= REFRESH_GAP }
            if (refreshedAt.containsKey(runId)) return
            val result = apiCall { api.getRunFeedback(UUID.fromString(runId)) }
            if (result is DomainResult.Success) store(result.value)
            if (result.isConfirmed()) refreshedAt[runId] = now
        } finally {
            refreshing.remove(runId)
        }
    }

    // 서버가 판단을 내린 응답. 네트워크 오류·5xx·429·인증 만료는 일시적이라 간격을 걸지 않는다.
    private fun DomainResult<*>.isConfirmed(): Boolean =
        this is DomainResult.Success ||
            (
                this is DomainResult.Failure && error !is DomainError.Offline && error !is DomainError.Unavailable &&
                    error != DomainError.Unauthenticated
            )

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
            recordReaction(runId, at, ReactionKind.OPENED)
        return (stored as? DomainResult.Success)?.value ?: at
    }

    override suspend fun markShownOnResult(
        runId: RunId,
        at: Instant,
    ) {
        recordReaction(runId, at, ReactionKind.SHOWN)
    }

    override suspend fun markHelpful(
        runId: RunId,
        at: Instant,
    ): DomainResult<Unit> =
        when (val result = recordReaction(runId, at, ReactionKind.HELPFUL)) {
            is DomainResult.Success -> DomainResult.Success(Unit)
            is DomainResult.Failure -> result
        }

    private suspend fun recordReaction(
        runId: RunId,
        at: Instant,
        kind: ReactionKind,
    ): DomainResult<Instant?> {
        val result =
            databases.write { db, user ->
                db.withTransaction {
                    val dao = db.feedbackDao()
                    val id = runId.toString()
                    if (!dao.runExists(id)) return@withTransaction DomainResult.Failure(DomainError.Validation("RUN_NOT_FOUND"))
                    val changed =
                        when (kind) {
                            ReactionKind.OPENED -> {
                                val inserted = dao.insertReactionIfAbsent(FeedbackReactionEntity(id, at, null, null)) != -1L
                                inserted || dao.markResultOpened(id, at) > 0
                            }

                            ReactionKind.SHOWN -> {
                                dao.markShownOnResult(id, at) > 0
                            }

                            ReactionKind.HELPFUL -> {
                                dao.markHelpful(id, at) > 0
                            }
                        }
                    val current = dao.getReaction(id)
                    if (kind == ReactionKind.HELPFUL && current?.shownOnResultAt == null) {
                        return@withTransaction DomainResult.Failure(DomainError.Validation("NOT_SHOWN_ON_RESULT"))
                    }
                    if (changed && current != null) {
                        outbox.registered(db, user, runId, FeedbackReactionMutation.TYPE) { mutation ->
                            NetworkJson.json.encodeToString(
                                FeedbackReactionPutDto.serializer(),
                                FeedbackReactionPutDto(mutation.value, current.resultOpenedAt, current.shownOnResultAt, current.helpfulAt),
                            )
                        }
                    }
                    DomainResult.Success(current?.resultOpenedAt)
                }
            }
        if (result is DomainResult.Success) {
            syncCoordinator.requestSync(SyncReason.LOCAL_CHANGE)
        } else {
            // 진입·노출 API는 반환 오류가 없으므로 기록 손실을 진단할 수 있게 종류만 남긴다.
            Log.w("FeedbackRepository", "피드백 반응을 저장하지 못했어요: $kind")
        }
        return result
    }

    private enum class ReactionKind { OPENED, SHOWN, HELPFUL }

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
            if (!page.hasMore || page.items.isEmpty()) break
            cursor = page.nextCursor
        }
        quietly { refreshRecentPending() }
        return DomainResult.Success(Unit)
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
        val RECENT_WINDOW: Duration = Duration.ofHours(24)
        const val RECENT_LIMIT = 3
        val REFRESH_GAP: Duration = Duration.ofSeconds(30)
    }
}
