package com.learnrun.core.data.sync

import android.database.sqlite.SQLiteException
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

/** 401을 받았을 때 세션을 한 번 갱신한다. 갱신했으면 true. */
fun interface SessionRefresher {
    suspend fun refresh(): Boolean
}

/** 백그라운드 전송 예약. 계정마다 따로 예약하고 다른 계정 작업은 그 계정 DB가 열려 있을 때만 돈다. */
interface SyncScheduler {
    fun enqueue(
        userId: Id,
        delay: Duration = Duration.ZERO,
    )

    fun cancel(userId: Id)
}

/** 지수 backoff에 equal jitter를 더한다(research 5절). 서버 Retry-After보다 일찍 다시 보내지 않는다. */
class SyncBackoff(
    private val base: Duration = Duration.ofSeconds(30),
    private val max: Duration = Duration.ofHours(1),
    private val random: Random = Random.Default,
) {
    fun delayFor(
        attempts: Int,
        retryAfter: Duration?,
    ): Duration {
        val exponential = base.toMillis() shl (attempts - 1).coerceIn(0, MAX_SHIFT)
        val capped = minOf(exponential, max.toMillis())
        val jittered = Duration.ofMillis(capped / 2 + random.nextLong(capped / 2 + 1))
        return maxOf(jittered, retryAfter ?: Duration.ZERO)
    }

    private companion object {
        const val MAX_SHIFT = 16
    }
}

/**
 * outbox 전송(T053, data-model 16절·research 5절).
 * - 동의 → profile → 기반 상태 → run 순서로 보낸다. 일시 장애·인증 실패가 나면 그 뒤 순서는 이번에 보내지 않는다.
 * - 전송 직전 SYNCING으로 바꾸고, 시작할 때 남은 SYNCING은 죽은 프로세스의 흔적이라 PENDING으로 되돌린다.
 * - ack 반영·outbox 삭제·cursor 갱신은 한 Room 트랜잭션이다. ack 뒤에도 같은 run에 남은 행이 있으면 SYNCED가 아니다.
 * - 401은 [SessionRefresher]로 한 번만 갱신해 다시 보낸다. 409는 CONFLICT로 병합을 기다리고, 그 밖의 4xx(422 등)도
 *   다시 보내도 같은 결과라 CONFLICT 행으로 두고 lastError에 REJECTED를 남긴다. 429·5xx·네트워크 오류는 RETRY다.
 * - 진행 중(endedAt == null) run의 tracking 행은 보내지 않고 남겨 둔다(1.1.0). start는 그대로 보낸다.
 * - 열린 계정 DB만 다룬다. 예약 작업의 계정과 지금 열린 계정이 다르면 아무것도 보내지 않는다.
 * - 보낸 뒤 서버 run 변경분을 받아 409 영역을 병합하고(T115 [ChangePuller]), 병합해 새로 넣은 mutation은 같은 전송에서 한 번 더 보낸다.
 */
class SyncCoordinatorImpl(
    private val databases: UserDatabaseProvider,
    private val api: FoundationApi,
    private val sessionRefresher: SessionRefresher,
    private val scheduler: SyncScheduler,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val backoff: SyncBackoff = SyncBackoff(),
    outbox: OutboxWriter = OutboxWriter(RandomIdGenerator),
    restoredRuns: RestoredRunListener = RestoredRunListener {},
) : SyncCoordinator {
    private val puller = ChangePuller(outbox, restoredRuns)
    private val mutex = Mutex()
    private val state = MutableStateFlow(AccountState())

    override fun requestSync(reason: SyncReason) {
        val userId = databases.currentUserId() ?: return
        // 네트워크가 없어도 WorkManager가 연결되는 대로 실행한다.
        scheduler.enqueue(userId)
        // 앱 복귀·종료 저장·연결 복구 등은 바로 한 번 보낸다. 잦은 로컬 저장은 예약 작업에 맡긴다.
        if (reason != SyncReason.LOCAL_CHANGE) scope.launch { syncFor(userId) }
    }

    override fun observeStatus(): Flow<SyncStatus> =
        databases
            .observeAccount(flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))) { db, userId ->
                combine(db.outboxDao().observeCount(), db.outboxDao().observeConflictCount(), state) { count, conflicts, current ->
                    val mine = current.takeIf { it.userId == userId } ?: AccountState(userId)
                    val phase =
                        when {
                            mine.running -> SyncPhase.SYNCING
                            conflicts > 0 || mine.actionRequired -> SyncPhase.ACTION_REQUIRED
                            mine.retryAt != null && count > 0 -> SyncPhase.RETRY_SCHEDULED
                            count > 0 -> SyncPhase.WAITING
                            else -> SyncPhase.IDLE
                        }
                    SyncStatus(phase, count, mine.lastSucceededAt, mine.lastError)
                }
            }.distinctUntilChanged()

    /** 지금 열린 계정의 outbox를 한 번 보낸다. */
    suspend fun syncNow() {
        databases.currentUserId()?.let { syncFor(it) }
    }

    /** [userId] 계정 DB가 열려 있을 때만 보낸다. SyncWorker가 부른다. */
    suspend fun syncFor(userId: Id) {
        mutex.withLock {
            val opened = databases.current.value
            if (opened == null || opened.userId != userId) return
            pass(opened.database, userId)
        }
    }

    private suspend fun pass(
        db: LearnRunDatabase,
        userId: Id,
    ) {
        state.update { (if (it.userId == userId) it else AccountState(userId)).copy(running = true) }
        val result = PassResult()
        try {
            db.outboxDao().recoverSyncing()
            db.runDao().recoverSyncing()
            sendInOrder(db, userId, result)
            if (!result.stopped) pullChanges(db, userId, result)
        } catch (_: SQLiteException) {
            result.record(Failure(DomainError.Unavailable(), FailureKind.RETRY, LOCAL_ERROR))
        } finally {
            finishPass(db, userId, result)
        }
    }

    private suspend fun sendInOrder(
        db: LearnRunDatabase,
        userId: Id,
        result: PassResult,
    ) {
        val queued = db.outboxDao().listAll()
        for (kind in SINGLE_ORDER) {
            for (row in queued.filter { it.kind == kind }) {
                // 앞선 ack가 행을 바꿨을 수 있어(동의 id 교체) 다시 읽는다.
                val current = db.outboxDao().get(row.mutationId)?.takeIf { it.isSendable() } ?: continue
                sendSingle(db, userId, current, result)
                if (result.stopped) return
            }
        }
        sendRuns(db, result)
    }

    private suspend fun finishPass(
        db: LearnRunDatabase,
        userId: Id,
        result: PassResult,
    ) {
        val now = clock.now()
        val retryAt =
            runCatching { db.outboxDao().listAll() }
                .getOrDefault(emptyList())
                .filter { it.state == SyncState.RETRY }
                .mapNotNull { it.nextAttemptAt }
                .minOrNull()
        retryAt?.let { scheduler.enqueue(userId, Duration.between(now, it).coerceAtLeast(Duration.ZERO)) }
        state.update { previous ->
            val base = if (previous.userId == userId) previous else AccountState(userId)
            base.copy(
                running = false,
                actionRequired = result.actionRequired,
                retryAt = retryAt,
                lastSucceededAt = if (result.error == null) now else base.lastSucceededAt,
                lastError = result.error,
            )
        }
    }

    // run 변경분 수신과 409 병합

    private suspend fun pullChanges(
        db: LearnRunDatabase,
        userId: Id,
        result: PassResult,
    ) {
        val pulled =
            puller.pull(db, userId) { cursor ->
                when (val outcome = call { api.listRuns(cursor, MAX_BATCH) }) {
                    is Outcome.Ok -> {
                        RunPageResult.Loaded(outcome.body)
                    }

                    is Outcome.Failed -> {
                        if (outcome.failure.code == CURSOR_EXPIRED) {
                            RunPageResult.CursorExpired
                        } else {
                            result.record(outcome.failure)
                            RunPageResult.Failed
                        }
                    }
                }
            }
        if (pulled.resent && !result.stopped) sendRuns(db, result)
        // 이번 전송에서 받은 409를 모두 병합해 보냈으면 더 확인할 것이 없다.
        if (db.outboxDao().listAll().none { it.state == SyncState.CONFLICT }) result.clearConflict()
    }

    // 동의·profile·기반 상태: 한 행씩 보낸다.

    private suspend fun sendSingle(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        result: PassResult,
    ) {
        val json = NetworkJson.json
        when (row.kind) {
            OutboxKind.CONSENT -> {
                val prepared = markSyncing(db, row)
                val outcome =
                    if (row.section == OutboxSections.CONSENT_WITHDRAW) {
                        val body = json.decodeFromString(ConsentWithdrawDto.serializer(), row.payload)
                        call { api.withdrawConsent(UUID.fromString(row.entityId), body) }
                    } else {
                        call { api.recordConsent(json.decodeFromString(ConsentCreateDto.serializer(), row.payload)) }
                    }
                handle(db, listOf(prepared), outcome, result) { ackConsent(db, userId, prepared, it) }
            }

            OutboxKind.PROFILE -> {
                val prepared = markSyncing(db, row)
                val outcome = call { api.patchProfile(json.decodeFromString(ProfilePatchDto.serializer(), row.payload)) }
                handle(db, listOf(prepared), outcome, result) { ackProfile(db, userId, prepared, it) }
            }

            OutboxKind.FOUNDATION -> {
                // 한 번이라도 보낸 행은 같은 본문으로 다시 보낸다. 처음 보내면 지금 아는 서버 revision을 쓴다.
                val known = db.syncCursorDao().get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)?.revision ?: 0
                val prepared = markSyncing(db, row, baseRevision = if (row.attempts > 0) row.baseRevision else known)
                val body = json.decodeFromString(FoundationMutationDto.serializer(), row.payload).copy(baseRevision = prepared.baseRevision)
                val outcome = call { api.syncFoundation(body) }
                handle(db, listOf(prepared), outcome, result) { ackFoundation(db, userId, prepared, it) }
            }

            OutboxKind.RUN -> {
                Unit
            }
        }
    }

    private suspend fun ackConsent(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        body: ConsentRecordDto,
    ) {
        db.outboxDao().delete(row.mutationId)
        val server = body.toDomain(userId).getOrNull() ?: return
        val dao = db.consentRecordDao()
        val local = dao.get(row.entityId)?.toDomain()
        // 동의 생성 요청에는 id가 없어 서버가 새 id를 준다. 남은 철회 요청도 새 id로 옮긴다.
        if (server.id.toString() != row.entityId) {
            dao.delete(row.entityId)
            db.outboxDao().reassignEntity(row.entityId, server.id.toString())
        }
        // 서버가 아직 모르는 offline 철회 시각은 지킨다(보수적 차단).
        dao.upsert(server.copy(withdrawalObservedAt = server.withdrawalObservedAt ?: local?.withdrawalObservedAt).toEntity())
    }

    private suspend fun ackProfile(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        body: ProfileViewDto,
    ) {
        db.outboxDao().delete(row.mutationId)
        val profiles = db.userProfileDao()
        val stored = profiles.get(userId.toString())
        val user = db.userDao().get(userId.toString())
        val restored = body.toDomain(user?.accountHint).getOrNull()
        // 아직 안 보낸 profile 변경이 있으면 로컬 값이 앞서 있으므로 revision만 받는다.
        if (restored != null && db.outboxDao().countByKind(OutboxKind.PROFILE) == 0) {
            profiles.upsert(restored.profile.toEntity(restored.revision, restored.updatedAt))
            user?.let { db.userDao().upsert(it.copy(nickname = restored.user.nickname)) }
        } else if (stored != null) {
            profiles.upsert(stored.copy(revision = body.profile.revision, updatedAt = body.profile.updatedAt))
        }
    }

    private suspend fun ackFoundation(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        body: FoundationStateDto,
    ) {
        db.outboxDao().delete(row.mutationId)
        val cursors = db.syncCursorDao()
        val cursor = cursors.get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)
        cursors.upsert(SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION, cursor?.cursor, body.revision))
        if (db.outboxDao().countByKind(OutboxKind.FOUNDATION) > 0) return
        // 남은 변경이 없으면 서버가 반영한 상태를 그대로 받는다. stage=null은 유지다.
        val snapshot = body.toDomain(userId).getOrNull() ?: return
        val stage = db.stageDao()
        snapshot.stage?.let { stage.upsertStage(it.toEntity()) }
        db.goalChangeReservationDao().upsertAll(snapshot.goalChanges.map { it.toEntity() })
        stage.upsertMeasurements(snapshot.measurements.map { it.toEntity() })
        stage.upsertReservations(snapshot.ladderReservations.map { it.toEntity() })
        stage.insertHistory(snapshot.ladderHistory.map { it.toEntity() })
    }

    // run: 영역 mutation을 batch로 보낸다.

    private suspend fun sendRuns(
        db: LearnRunDatabase,
        result: PassResult,
    ) {
        val rows = db.outboxDao().listAll().filter { it.kind == OutboxKind.RUN }
        // 충돌한 영역은 병합 전까지 그 뒤 변경도 보내지 않는다.
        val blocked = rows.filter { it.state == SyncState.CONFLICT }.map { it.entityId to it.section }.toSet()
        val endedAt = mutableMapOf<String, Instant?>()
        val sendable =
            rows.filter { row ->
                row.isSendable() &&
                    (row.entityId to row.section) !in blocked &&
                    // 진행 중 run의 tracking은 종료 뒤에 보낸다(1.1.0).
                    !(
                        row.section == OutboxSections.TRACKING &&
                            endedAt.getOrPut(row.entityId) {
                                db
                                    .runDao()
                                    .getRun(row.entityId)
                                    ?.tracking
                                    ?.endedAt
                            } == null
                    )
            }
        for (chunk in sendable.chunked(MAX_BATCH)) {
            sendRunChunk(db, chunk, result)
            if (result.stopped) return
        }
    }

    private suspend fun sendRunChunk(
        db: LearnRunDatabase,
        chunk: List<OutboxEntity>,
        result: PassResult,
    ) {
        // 같은 영역 행이 여럿이면 서버가 앞 행을 반영한 뒤의 revision을 이어서 쓴다.
        val next = mutableMapOf<Pair<String, String>, Long>()
        val prepared =
            chunk.map { row ->
                val key = row.entityId to row.section
                val known = next[key] ?: serverRevision(db, row)
                val base =
                    when {
                        row.section == OutboxSections.START -> 0
                        row.attempts > 0 -> row.baseRevision
                        else -> known
                    }
                next[key] = base + 1
                markSyncing(db, row, base)
            }
        prepared.map { it.entityId }.distinct().forEach { db.runDao().updateSyncState(it, SyncState.SYNCING) }
        val body =
            RunBatchDto.of(
                prepared.map {
                    RunMutationDto(
                        mutationId = UUID.fromString(it.mutationId),
                        runId = UUID.fromString(it.entityId),
                        section = requireNotNull(OutboxSections.runSection(it.section)),
                        baseRevision = it.baseRevision,
                        payload = NetworkJson.json.parseToJsonElement(it.payload),
                    )
                },
            )
        when (val outcome = call { api.syncRuns(body) }) {
            is Outcome.Failed -> {
                fail(db, prepared, outcome.failure, result)
            }

            is Outcome.Ok -> {
                val byMutation = outcome.body.results.associateBy { it.mutationId.toString() }
                prepared.forEach { row -> applyRunResult(db, row, byMutation[row.mutationId], result) }
            }
        }
    }

    private suspend fun applyRunResult(
        db: LearnRunDatabase,
        row: OutboxEntity,
        item: BatchItemResultDto?,
        result: PassResult,
    ) {
        val code = item?.error?.error?.code ?: item?.status ?: "MISSING_RESULT"
        when (item?.status) {
            "APPLIED", "DUPLICATE" -> {
                ack(db, listOf(row), result) { ackRun(db, row, item) }
            }

            "CONFLICT" -> {
                fail(db, listOf(row), Failure(DomainError.Conflict(code), FailureKind.CONFLICT, code), result)
            }

            "REJECTED" -> {
                // 항목 거절의 HTTP 상태는 error.details.status에 있다. 없으면 고쳐야 하는 거절(422)로 본다.
                val status =
                    item.error
                        ?.error
                        ?.details
                        ?.get("status")
                        ?.jsonPrimitive
                        ?.intOrNull ?: HTTP_UNPROCESSABLE
                fail(db, listOf(row), failureFor(status, code, retryAfter = null), result)
            }

            else -> {
                fail(db, listOf(row), Failure(DomainError.Unavailable(), FailureKind.RETRY, code), result)
            }
        }
    }

    private suspend fun ackRun(
        db: LearnRunDatabase,
        row: OutboxEntity,
        item: BatchItemResultDto,
    ) {
        val dao = db.runDao()
        db.outboxDao().delete(row.mutationId)
        val run = dao.getRun(row.entityId) ?: return
        val section = requireNotNull(OutboxSections.runSection(row.section))
        val left = db.outboxDao().listByEntity(row.entityId)
        // ack 받은 revision보다 로컬이 앞서면(남은 행이 있으면) SYNCED가 아니다.
        val syncState =
            when {
                left.isEmpty() -> SyncState.SYNCED
                left.any { it.state == SyncState.CONFLICT } -> SyncState.CONFLICT
                else -> SyncState.PENDING
            }
        dao.upsertRun(run.copy(sync = run.sync.withServer(section, item), syncState = syncState))
    }

    private suspend fun serverRevision(
        db: LearnRunDatabase,
        row: OutboxEntity,
    ): Long {
        val sync = db.runDao().getRun(row.entityId)?.sync ?: return 0
        return when (OutboxSections.runSection(row.section)) {
            RunSection.START -> sync.startRevision
            RunSection.TRACKING -> sync.trackingRevision
            RunSection.REPORT -> sync.reportRevision
            RunSection.JUDGEMENT -> sync.judgementRevision
            null -> null
        } ?: 0
    }

    // 공통

    private suspend fun markSyncing(
        db: LearnRunDatabase,
        row: OutboxEntity,
        baseRevision: Long = row.baseRevision,
    ): OutboxEntity = row.copy(state = SyncState.SYNCING, baseRevision = baseRevision).also { db.outboxDao().update(it) }

    private suspend fun <T> handle(
        db: LearnRunDatabase,
        rows: List<OutboxEntity>,
        outcome: Outcome<T>,
        result: PassResult,
        onAck: suspend (T) -> Unit,
    ) {
        when (outcome) {
            is Outcome.Ok -> ack(db, rows, result) { onAck(outcome.body) }
            is Outcome.Failed -> fail(db, rows, outcome.failure, result)
        }
    }

    /** ack 반영을 한 트랜잭션으로 한다. 로컬 반영이 실패하면 outbox를 지우지 않고 다시 보낸다. */
    private suspend fun ack(
        db: LearnRunDatabase,
        rows: List<OutboxEntity>,
        result: PassResult,
        apply: suspend () -> Unit,
    ) {
        try {
            db.transact {
                apply()
                DomainResult.Success(Unit)
            }
        } catch (_: SQLiteException) {
            fail(db, rows, Failure(DomainError.Unavailable(), FailureKind.RETRY, LOCAL_ERROR), result)
        }
    }

    private suspend fun fail(
        db: LearnRunDatabase,
        rows: List<OutboxEntity>,
        failure: Failure,
        result: PassResult,
    ) {
        val now = clock.now()
        rows.forEach { row ->
            val attempts = row.attempts + 1
            val (state, runState) =
                when (failure.kind) {
                    FailureKind.RETRY -> SyncState.RETRY to SyncState.RETRY

                    // 서버에 닿지 않았으므로 시도 횟수를 늘리지 않고 다시 로그인한 뒤 보낸다.
                    FailureKind.AUTH -> SyncState.PENDING to SyncState.PENDING

                    FailureKind.CONFLICT, FailureKind.REJECTED -> SyncState.CONFLICT to SyncState.CONFLICT
                }
            val next = if (failure.kind == FailureKind.RETRY) now.plus(backoff.delayFor(attempts, failure.retryAfter)) else null
            db.outboxDao().updateState(
                mutationId = row.mutationId,
                state = state,
                attempts = if (failure.kind == FailureKind.AUTH) row.attempts else attempts,
                nextAttemptAt = next,
                lastError = "${failure.kind}:${failure.code}",
            )
            if (row.kind == OutboxKind.RUN) db.runDao().updateSyncState(row.entityId, runState)
        }
        result.record(failure)
    }

    /** 401이면 세션을 한 번 갱신해 다시 보낸다. 오류 본문에서 code와 Retry-After를 꺼낸다. */
    private suspend fun <T> call(block: suspend () -> Response<T>): Outcome<T> {
        var response = request(block) ?: return OFFLINE
        if (response.code() == HTTP_UNAUTHORIZED && refreshSession()) response = request(block) ?: return OFFLINE
        val body = response.body()
        if (response.isSuccessful && body != null) return Outcome.Ok(body)
        val code =
            response
                .errorBody()
                ?.string()
                ?.let { text ->
                    runCatching {
                        NetworkJson.json
                            .decodeFromString(ErrorDto.serializer(), text)
                            .error.code
                    }.getOrNull()
                }
                ?: "HTTP_${response.code()}"
        val retryAfter = response.headers()["Retry-After"]?.toLongOrNull()?.let { Duration.ofSeconds(it) }
        return Outcome.Failed(failureFor(response.code(), code, retryAfter))
    }

    private suspend fun <T> request(block: suspend () -> Response<T>): Response<T>? =
        try {
            block()
        } catch (_: IOException) {
            null
        }

    private suspend fun refreshSession(): Boolean =
        try {
            sessionRefresher.refresh()
        } catch (_: IOException) {
            false
        }

    private fun failureFor(
        status: Int?,
        code: String,
        retryAfter: Duration?,
    ): Failure =
        when {
            status == HTTP_UNAUTHORIZED || status == HTTP_FORBIDDEN -> {
                Failure(DomainError.Unauthenticated, FailureKind.AUTH, code)
            }

            status == HTTP_CONFLICT -> {
                Failure(DomainError.Conflict(code), FailureKind.CONFLICT, code)
            }

            status == HTTP_TOO_MANY || status == null || status >= HTTP_SERVER_ERROR -> {
                Failure(
                    DomainError.Unavailable(retryAfter),
                    FailureKind.RETRY,
                    code,
                    retryAfter,
                )
            }

            // 형식 오류·업무 규칙 위반(422)은 고쳐야 다시 보낼 수 있다.
            else -> {
                Failure(DomainError.Validation(code), FailureKind.REJECTED, code)
            }
        }

    private fun OutboxEntity.isSendable(): Boolean = state == SyncState.PENDING || state == SyncState.RETRY

    private enum class FailureKind {
        RETRY,
        AUTH,
        CONFLICT,
        REJECTED,
    }

    private class Failure(
        val error: DomainError,
        val kind: FailureKind,
        val code: String,
        val retryAfter: Duration? = null,
    )

    private sealed interface Outcome<out T> {
        class Ok<T>(
            val body: T,
        ) : Outcome<T>

        class Failed(
            val failure: Failure,
        ) : Outcome<Nothing>
    }

    /** 이번 전송의 결과. 일시 장애·인증 실패는 뒤 순서를 멈춘다. */
    private class PassResult {
        var error: DomainError? = null
        var actionRequired = false
        var stopped = false
        private var kind: FailureKind? = null

        fun record(failure: Failure) {
            error = failure.error
            kind = failure.kind
            when (failure.kind) {
                FailureKind.RETRY -> {
                    stopped = true
                }

                FailureKind.AUTH -> {
                    stopped = true
                    actionRequired = true
                }

                FailureKind.CONFLICT, FailureKind.REJECTED -> {
                    actionRequired = true
                }
            }
        }

        fun clearConflict() {
            if (kind != FailureKind.CONFLICT) return
            error = null
            kind = null
            actionRequired = false
        }
    }

    private data class AccountState(
        val userId: Id? = null,
        val running: Boolean = false,
        val actionRequired: Boolean = false,
        val retryAt: Instant? = null,
        val lastSucceededAt: Instant? = null,
        val lastError: DomainError? = null,
    )

    private companion object {
        val SINGLE_ORDER = listOf(OutboxKind.CONSENT, OutboxKind.PROFILE, OutboxKind.FOUNDATION)
        val OFFLINE = Outcome.Failed(Failure(DomainError.Offline, FailureKind.RETRY, "OFFLINE"))
        const val LOCAL_ERROR = "LOCAL_APPLY_FAILED"
        const val CURSOR_EXPIRED = "CURSOR_EXPIRED"
        const val MAX_BATCH = 100
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_CONFLICT = 409
        const val HTTP_UNPROCESSABLE = 422
        const val HTTP_TOO_MANY = 429
        const val HTTP_SERVER_ERROR = 500
    }
}

private fun RunSyncColumns.withServer(
    section: RunSection,
    item: BatchItemResultDto,
): RunSyncColumns {
    val revision = item.sectionRevision
    val updated = copy(revision = item.revision ?: this.revision, updatedAt = item.updatedAt ?: updatedAt)
    return when (section) {
        RunSection.START -> updated.copy(startRevision = revision ?: startRevision)
        RunSection.TRACKING -> updated.copy(trackingRevision = revision ?: trackingRevision)
        RunSection.REPORT -> updated.copy(reportRevision = revision ?: reportRevision)
        RunSection.JUDGEMENT -> updated.copy(judgementRevision = revision ?: judgementRevision)
    }
}

/** TokenStore의 refresh token으로 세션을 갱신한다. OkHttp authenticator가 없는 fake flavor가 쓴다. */
class TokenStoreSessionRefresher(
    private val tokenStore: TokenStore,
    private val api: () -> FoundationApi,
) : SessionRefresher {
    override suspend fun refresh(): Boolean {
        val current = tokenStore.read() ?: return false
        val response = api().refreshSession(RefreshRequestDto(current.refreshToken))
        val tokens = response.body()
        if (!response.isSuccessful || tokens == null) {
            if (response.code() == HTTP_UNAUTHORIZED) tokenStore.clear()
            return false
        }
        tokenStore.save(StoredTokens(tokens.accessToken, tokens.refreshToken, Id(tokens.userId), tokens.accountHint ?: current.accountHint))
        return true
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}
