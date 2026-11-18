package com.learnrun.core.data.sync

import android.database.sqlite.SQLiteException
import android.util.Log
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.StorageSpace
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.OutboxRow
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
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.stage.remote.StageSyncHandler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.CoroutineExceptionHandler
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
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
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

/**
 * 지수 backoff에 equal jitter를 더한다(research 5절). 서버 Retry-After보다 일찍 다시 보내지 않는다.
 * 네트워크 오류(서버 응답 없음)는 [offlineMax]까지만 늘린다. 연결 복구 callback을 못 받는 경우(프로세스가 없을 때 등)에도
 * 연결된 뒤 늦어도 이 시간 안에 예약 작업이 돌아 SC-006(복구 뒤 5분 안 반영)을 지키게 하려는 상한이다.
 */
class SyncBackoff(
    private val base: Duration = Duration.ofSeconds(30),
    private val max: Duration = Duration.ofHours(1),
    private val offlineMax: Duration = OFFLINE_MAX,
    private val random: Random = Random.Default,
) {
    fun delayFor(
        attempts: Int,
        retryAfter: Duration?,
        offline: Boolean = false,
    ): Duration {
        val exponential = base.toMillis() shl (attempts - 1).coerceIn(0, MAX_SHIFT)
        val capped = minOf(exponential, (if (offline) minOf(max, offlineMax) else max).toMillis())
        val jittered = Duration.ofMillis(capped / 2 + random.nextLong(capped / 2 + 1))
        return maxOf(jittered, retryAfter ?: Duration.ZERO)
    }

    companion object {
        private const val MAX_SHIFT = 16

        // 상한에 닿으면 equal jitter로 2~4분을 기다린다. WorkManager 실행 지연을 더해도 5분 안에 들게 둔다.
        val OFFLINE_MAX: Duration = Duration.ofMinutes(4)
    }
}

/**
 * outbox 전송(T053, data-model 16절·research 5절).
 * - 동의 → profile → 기반 상태 → run 순서로 보낸다. 다른 spec이 등록한 종류([RegisteredMutation])는 지정한 종류 바로 뒤에 보낸다. 일시 장애·인증 실패가 나면 그 뒤 순서는 이번에 보내지 않는다.
 * - 전송 직전 SYNCING으로 바꾸고, 시작할 때 남은 SYNCING은 죽은 프로세스의 흔적이라 PENDING으로 되돌린다.
 * - ack 반영·outbox 삭제·cursor 갱신은 한 Room 트랜잭션이다. ack 뒤에도 같은 run에 남은 행이 있으면 SYNCED가 아니다.
 * - 401은 [SessionRefresher]로 한 번만 갱신해 다시 보낸다. 409는 CONFLICT로 병합을 기다리고, 그 밖의 4xx(422 등)도
 *   다시 보내도 같은 결과라 CONFLICT 행으로 두고 lastError에 REJECTED를 남긴다. 429·5xx·네트워크 오류는 RETRY다.
 * - 403은 계정 차단(openapi)이라 행을 PENDING으로 두고 lastError에 BLOCKED를 남긴다. 다시 로그인하기 전까지 보내지 않는다.
 * - RETRY 행의 nextAttemptAt(backoff와 서버 Retry-After 중 늦은 쪽)이 안 지났으면 이번 전송은 아무것도 보내지 않는다.
 *   RETRY는 서버·네트워크 전체 장애라 다른 행도 같이 기다린다. 예외는 [SyncReason.MANUAL]·[SyncReason.CONNECTIVITY_RESTORED]의
 *   네트워크 오류(OFFLINE) 행뿐이다. 연결 복구는 [ConnectivitySyncTrigger]가 새 연결이 검증될 때 한 번만 보내므로
 *   연결된 채 Timeout이 반복되면 backoff를 그대로 지킨다(SC-006).
 * - payload를 못 읽는 행은 그 행만 REJECTED로 격리하고 다음 행을 보낸다.
 * - stageSync가 있으면 기반 상태 행과 그 선행 run 행이 끝날 때까지 뒤 순서를 기다린다. 거절이 확정된(REJECTED) 행은 다시 보내지
 *   않으므로 기다리지 않는다. 1.6.0 전 outbox 변경(RECORD 축·EASIER·KEEP)이 422로 거절돼도 다음 행을 보낸다(T238).
 * - 등록한 종류가 [RegisteredMutation.deferredErrorCodes]로 정한 "선행 데이터 없음" 응답은 그 행만 PENDING·행 nextAttemptAt으로
 *   늦추고(DEFERRED) 다른 행은 계속 보낸다. RETRY가 아니라 계정 전체 backoff를 만들지 않는다. 정한 횟수를 넘으면 행을 지운다.
 *   [RegisteredMutation.isObsolete]가 true인 행은 보내지 않고 지운다.
 * - 전송 중에 새 행이 생기면 [MAX_ROUNDS]까지 다시 돈다. 실행 중인 unique work(KEEP)는 새 예약을 받지 않기 때문이다.
 * - 진행 중(endedAt == null) run의 tracking 행은 보내지 않고 남겨 둔다(1.1.0). start는 그대로 보낸다.
 * - 009 짧은 기록 전송 보류(`run_upload_holds`) 행이 있는 run도 start만 보내고 나머지 영역 행은 남겨 둔다(009 research 15절).
 * - ack 대상 outbox 행이나 run 행이 없으면(009 "버리기"가 지운 뒤 늦게 온 ack) 오류 없이 무시한다.
 * - 열린 계정 DB만 다룬다. 예약 작업의 계정과 지금 열린 계정이 다르면 아무것도 보내지 않는다.
 * - 옛 문구 동의(409 CONSENT_VERSION_CHANGED)는 로컬 동의와 outbox 행을 지우고 현재 문구를 다시 받는다.
 * - 보낸 뒤 서버 run 변경분을 받아 409 영역을 병합하고(T115 [ChangePuller]), 병합해 새로 넣은 mutation은 같은 전송에서 한 번 더 보낸다.
 * - 그 뒤 기능별 [SyncStep](012 등)을 넣은 순서와 상관없이 하나씩 돌린다. 단계의 예외는 그 단계만 건너뛰고 전송 결과를 바꾸지 않는다.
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
    private val consentDocuments: ConsentDocumentStore? = null,
    private val space: StorageSpace = StorageSpace.DEFAULT,
    private val afterPassSteps: Set<SyncStep> = emptySet(),
    registered: Set<RegisteredMutation<*>> = emptySet(),
    private val stageSync: StageSyncHandler? = null,
) : SyncCoordinator {
    private val puller = ChangePuller(outbox, clock, restoredRuns)
    private val singleOrder = singleOrder(registered)
    private val mutex = Mutex()
    private val state = MutableStateFlow(AccountState())

    // pass 밖(예약 실패 등)에서 난 예외로 앱이 죽지 않게 한다. 메시지에 토큰이 섞일 수 있어 종류만 남긴다.
    private val exceptionHandler = CoroutineExceptionHandler { _, e -> Log.w(TAG, "sync failed: ${e.javaClass.simpleName}") }

    override fun requestSync(reason: SyncReason) {
        if (space.transmissionBlocked()) return
        val userId = databases.currentUserId() ?: return
        // 네트워크가 없어도 WorkManager가 연결되는 대로 실행한다.
        scheduler.enqueue(userId)
        // 앱 복귀·종료 저장·연결 복구 등은 바로 한 번 보낸다. 잦은 로컬 저장은 예약 작업에 맡긴다.
        if (reason != SyncReason.LOCAL_CHANGE) scope.launch(exceptionHandler) { syncFor(userId, reason) }
    }

    override fun observeStatus(): Flow<SyncStatus> =
        databases
            .observeAccount(flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))) { db, userId ->
                combine(db.outboxDao().observeCount(), db.outboxDao().observeConflictCount(), state) { count, conflicts, current ->
                    val mine = current.takeIf { it.userId == userId } ?: AccountState(userId)
                    val phase =
                        when {
                            mine.running -> SyncPhase.SYNCING
                            mine.blocked -> SyncPhase.ACCOUNT_BLOCKED
                            conflicts > 0 || mine.actionRequired -> SyncPhase.ACTION_REQUIRED
                            mine.retryAt != null && count > 0 -> SyncPhase.RETRY_SCHEDULED
                            count > 0 -> SyncPhase.WAITING
                            else -> SyncPhase.IDLE
                        }
                    SyncStatus(phase, count, mine.lastSucceededAt, mine.lastError)
                }
            }.distinctUntilChanged()

    /** 지금 열린 계정의 outbox를 한 번 보낸다. 기본은 자동 트리거와 같이 backoff를 지킨다. */
    suspend fun syncNow(reason: SyncReason = SyncReason.APP_FOREGROUND) {
        databases.currentUserId()?.let { syncFor(it, reason) }
    }

    /** [userId] 계정 DB가 열려 있을 때만 보낸다. SyncWorker는 자동 트리거로 부른다. */
    suspend fun syncFor(
        userId: Id,
        reason: SyncReason = SyncReason.APP_FOREGROUND,
    ) {
        mutex.withLock {
            // 시뮬레이터 테스트 공간이 열린 동안은 예약 작업이 돌아도 보내지 않는다.
            if (space.transmissionBlocked()) return
            val opened = databases.current.value
            if (opened == null || opened.userId != userId) return
            pass(opened.database, userId, reason)
        }
    }

    /**
     * "올리고 로그아웃"과 그 재시도(S15P31E104-682). 사용자가 직접 누른 것이라 [SyncReason.MANUAL]로 바로 보낸다.
     * 자동 트리거처럼 보내면 앞선 실패의 네트워크 backoff에 걸려 아무것도 보내지 않고 끝나, 재시도를 눌러도 결과가 같았다.
     * 다시 보내면 올라갈 수 있는데 못 올린 경우(네트워크·서버 일시 장애, 세션 만료, 계정 차단, 429·5xx 대기)만 그 오류를 돌려준다.
     * 거절이 확정된 행(422 등), 병합을 기다리는 409 행, 009 짧은 기록 보류, 선행 데이터 대기처럼 다시 눌러도 올라가지 않는 행만
     * 남았으면 null이다. 이런 행은 로그아웃해도 계정 DB에 잠가 두므로 기기에 두고 로그아웃할 때와 같다(001 data-model 로그아웃 절).
     * 시뮬레이터 테스트 공간은 운영 서버로 보내지 않는 기록이라 null이다.
     */
    suspend fun uploadForLogout(userId: Id): DomainError? =
        mutex.withLock {
            if (space.transmissionBlocked()) return@withLock null
            var outcome: DomainError? = null
            repeat(LOGOUT_PASSES) {
                val opened = databases.current.value
                if (opened == null || opened.userId != userId) return@withLock null
                val result = pass(opened.database, userId, SyncReason.MANUAL)
                outcome = logoutError(result)
                // 기록 초기화 전 변경을 버리느라 멈췄으면 남은 행을 이어서 보낸다.
                if (!result.discarded) return@withLock outcome
            }
            outcome
        }

    private fun logoutError(result: PassResult): DomainError? =
        when {
            result.blocked -> DomainError.Unauthenticated

            result.transient -> result.error ?: DomainError.Unavailable()

            // 429·5xx Retry-After를 기다리느라 아무것도 보내지 않았다.
            result.held && result.stopped -> state.value.lastError ?: DomainError.Unavailable()

            else -> null
        }

    private suspend fun pass(
        db: LearnRunDatabase,
        userId: Id,
        reason: SyncReason,
    ): PassResult {
        state.update { (if (it.userId == userId) it else AccountState(userId)).copy(running = true) }
        val result = PassResult()
        try {
            db.outboxDao().recoverSyncing()
            db.runDao().recoverSyncing()
            // 이전 버전은 등록 종류 행이 남은 run을 SYNCED로 바꾸지 않았다. run 영역 행이 모두 ack된 run을 되돌린다.
            db.runDao().markSyncedWithoutRunOutbox()
            // 차단이 풀려야 로그인할 수 있으므로 로그인·사용자 재시도 때만 차단 표시를 지우고 다시 보내 본다.
            if (reason == SyncReason.LOGIN || reason == SyncReason.MANUAL) db.outboxDao().clearBlocked()
            var rounds = 0
            while (sendRound(db, userId, reason, result) > 0 && !result.stopped && !result.awaitingPrerequisite) {
                if (++rounds >= MAX_ROUNDS) {
                    // 계속 쌓이면 끊고 다음 예약 작업에 넘긴다.
                    scheduler.enqueue(userId)
                    break
                }
            }
            if (!result.stopped) pullChanges(db, userId, result)
            if (!result.stopped) runAfterPassSteps(db, userId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // DB가 닫혔거나(로그아웃·계정 전환) 예상 못 한 오류. 다음 트리거에서 다시 보낸다.
            runCatching {
                db.outboxDao().recoverSyncing()
                db.runDao().recoverSyncing()
            }
            result.record(Failure(DomainError.Unavailable(), FailureKind.RETRY, LOCAL_ERROR))
        } finally {
            finishPass(db, userId, result)
        }
        return result
    }

    /** 한 바퀴 보낸다. 보낸(격리 포함) 행 수를 돌려준다. */
    private suspend fun sendRound(
        db: LearnRunDatabase,
        userId: Id,
        reason: SyncReason,
        result: PassResult,
    ): Int {
        // Phase 8 adapter 전까지 체중 mutation은 전송·격리·backoff 판단에서 제외한다.
        val queued = db.outboxDao().listHeaders().filter { it.kind != OutboxKind.WEIGHT && it.kind != OutboxKind.MILESTONE }
        if (queued.any { it.lastError?.startsWith(BLOCKED_PREFIX) == true }) {
            result.hold(blocked = true)
            return 0
        }
        if (backoffUntil(queued, reason) != null) {
            result.hold(blocked = false)
            return 0
        }
        var sent = 0
        result.awaitingPrerequisite = false
        for (slot in singleOrder) {
            if (slot == SingleSlot.RunBatch) {
                sent += sendRuns(db, result)
                if (result.stopped) return sent
                continue
            }
            // 004 사다리는 생성 당시 프로필을 검증한다. 뒤의 목표 patch가 앞선 사다리를 추월하지 않게 한다.
            if (stageSync != null && slot == SingleSlot.Builtin(OutboxKind.FOUNDATION)) continue
            val ordered =
                queued.filter {
                    if (stageSync != null && slot == SingleSlot.Builtin(OutboxKind.PROFILE)) {
                        it.kind == OutboxKind.PROFILE || it.kind == OutboxKind.FOUNDATION
                    } else {
                        slot.matches(it)
                    }
                }
            for (row in ordered) {
                if (stageSync != null && row.section == StageSyncHandler.PREPARATION) continue
                if (!opened(db, userId)) return sent
                // 앞선 ack가 행을 바꿨을 수 있어(동의 id 교체) 다시 읽는다.
                var current = db.outboxDao().get(row.mutationId) ?: continue
                while (stageSync != null && current.section == StageSyncHandler.CANONICAL_SOURCE) {
                    current = db.outboxDao().get(StageSyncHandler.canonicalRetryId(current.mutationId))
                        ?: return sent.also { result.awaitPrerequisite() }
                }
                if (!current.isSendable()) {
                    // 거절이 확정된 행은 다시 보내지 않으므로 기다리지 않고 다음 상태 전이로 넘어간다(T238).
                    if (stageSync != null && current.kind == OutboxKind.FOUNDATION && !current.isFinallyRejected()) {
                        return sent.also { result.awaitPrerequisite() }
                    }
                    continue
                }
                if (slot is SingleSlot.Registered) {
                    // 행 단위로 늦춘 행(DEFERRED)은 그 행의 시각까지만 건너뛴다. 다른 행 전송은 막지 않는다.
                    if (current.isDeferred(clock.now())) continue
                    if (slot.mutation.isObsolete(db, userId, current)) {
                        db.outboxDao().delete(current.mutationId)
                        continue
                    }
                    if (!slot.mutation.isReady(db, userId, current)) continue
                }
                if (stageSync != null && current.kind == OutboxKind.FOUNDATION) {
                    decodeOrIsolate(db, current, result) {
                        NetworkJson.json.decodeFromString(FoundationMutationDto.serializer(), current.payload)
                    } ?: continue
                    val prerequisites = stageSync.beforeFoundation(db, userId, current)
                    if (!sendPrerequisiteRuns(db, userId, prerequisites.runIds, result)) return sent.also { result.awaitPrerequisite() }
                    // 거절이 확정된 선행 행은 다시 보내지 않으므로 기다리지 않는다. 기다리면 이 바퀴가 매번 여기서 끝나
                    // 뒤의 run·등록 종류 행이 영영 안 올라간다. 기반 상태 행은 그대로 보내 서버 판단에 맡긴다(T238).
                    prerequisites.preparation?.takeUnless { it.isFinallyRejected() }?.let { prep ->
                        if (!prep.isSendable()) return sent.also { result.awaitPrerequisite() }
                        sendSingle(db, userId, prep, result)
                        if (result.stopped || isAwaited(db, prep.mutationId)) return sent.also { result.awaitPrerequisite() }
                    }
                    prerequisites.ladder?.takeUnless { it.isFinallyRejected() }?.let { ladder ->
                        if (!ladder.isSendable()) return sent.also { result.awaitPrerequisite() }
                        sendStage(db, userId, ladder, result)
                        if (result.stopped || isAwaited(db, ladder.mutationId)) return sent.also { result.awaitPrerequisite() }
                    }
                    if (!sendPrerequisiteRuns(
                            db,
                            userId,
                            prerequisites.promotionRunIds,
                            result,
                        )
                    ) {
                        return sent.also { result.awaitPrerequisite() }
                    }
                    current = db.outboxDao().get(current.mutationId) ?: continue
                    if (!current.isSendable()) return sent.also { result.awaitPrerequisite() }
                }
                when (slot) {
                    is SingleSlot.Builtin -> sendSingle(db, userId, current, result)
                    is SingleSlot.Registered -> sendRegistered(db, userId, current, slot.mutation, result)
                    SingleSlot.RunBatch -> Unit
                }
                sent++
                if (result.stopped) return sent
                if (stageSync != null && current.kind == OutboxKind.FOUNDATION) {
                    val remaining = db.outboxDao().get(current.mutationId)
                    // 새 요청도 원본 델타 자리에 보낸 뒤 다음 상태 전이로 넘어간다.
                    if (remaining?.section == StageSyncHandler.CANONICAL_SOURCE) return sent
                    if (remaining != null && !remaining.isFinallyRejected()) {
                        result.awaitPrerequisite()
                        return sent
                    }
                }
            }
        }
        if (!result.stopped && stageSync != null && opened(db, userId)) {
            for (row in stageSync.guides(db, userId)) {
                if (!row.isSendable()) continue
                // 서버는 guide가 인정한 run의 판정이 먼저 있어야 받는다. 이 전송 중에 판정이 커밋됐으면 그 run 행을 먼저 보낸다.
                // 못 보냈으면 guide를 다음 전송으로 미룬다. 먼저 보내면 422로 거절돼 다시 보내지 않는다.
                val runIds = decodeOrIsolate(db, row, result) { stageSync.guideRunIds(row) } ?: continue
                if (!sendPrerequisiteRuns(db, userId, runIds, result)) {
                    result.awaitPrerequisite()
                    break
                }
                sendStage(db, userId, row, result)
                sent++
                if (result.stopped) break
            }
        }
        return sent
    }

    private fun opened(
        db: LearnRunDatabase,
        userId: Id,
    ): Boolean = !space.transmissionBlocked() && databases.current.value?.let { it.database === db && it.userId == userId } == true

    private suspend fun sendPrerequisiteRuns(
        db: LearnRunDatabase,
        userId: Id,
        ids: Set<String>,
        result: PassResult,
    ): Boolean {
        if (!opened(db, userId)) return false
        // 기존 sender의 hold·진행 중 tracking·ACK·재시도 처리를 그대로 쓴다.
        for (section in listOf(OutboxSections.START, OutboxSections.TRACKING, OutboxSections.REPORT, OutboxSections.JUDGEMENT)) {
            sendRuns(db, result) { it.entityId in ids && it.section == section }
            if (result.stopped || !opened(db, userId)) return false
            // 거절이 확정된 run 행은 기다려도 오지 않는다. 뒤 행을 보내고 서버 판단에 맡긴다(T238).
            // start가 거절된 run은 서버에 없어서 tracking·report도 409로 남는다. 이 행들도 다시 오지 않으므로 기다리지 않는다.
            val headers = db.outboxDao().listHeaders()
            val rejectedStarts =
                headers
                    .filter { it.kind == OutboxKind.RUN && it.section == OutboxSections.START && it.isFinallyRejected() }
                    .map { it.entityId }
                    .toSet()
            val waiting =
                headers.any {
                    it.kind == OutboxKind.RUN &&
                        it.entityId in ids &&
                        it.section == section &&
                        !it.isFinallyRejected() &&
                        it.entityId !in rejectedStarts
                }
            if (waiting) return false
        }
        return true
    }

    private suspend fun sendStage(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        result: PassResult,
    ) {
        if (!opened(db, userId)) return
        val handler = stageSync ?: return
        val prepared = markSyncing(db, row)
        val outcome = call { handler.upload(prepared, api) }
        if (!opened(db, userId)) return
        handle(db, listOf(prepared), outcome, result) { handler.ack(db, userId, prepared, it) }
    }

    /**
     * 아직 안 지난 backoff 시각. 사용자가 직접 누른 재시도(MANUAL)와 연결 복구(CONNECTIVITY_RESTORED)는 네트워크 오류 행의
     * backoff만 건너뛴다. 서버 응답(429·5xx)으로 생긴 대기는 Retry-After가 섞여 있어 이때도 지킨다.
     */
    private fun backoffUntil(
        rows: List<OutboxRow>,
        reason: SyncReason,
    ): Instant? {
        val now = clock.now()
        return rows
            .filter { it.state == SyncState.RETRY }
            .filterNot { reason in SKIPS_OFFLINE_BACKOFF && it.lastError == OFFLINE_ERROR }
            .mapNotNull { it.nextAttemptAt }
            .filter { it.isAfter(now) }
            .maxOrNull()
    }

    private suspend fun finishPass(
        db: LearnRunDatabase,
        userId: Id,
        result: PassResult,
    ) {
        val now = clock.now()
        // 모든 RETRY 행의 대기가 끝나야 다시 보내므로 가장 늦은 시각에 예약한다.
        val retryAt =
            if (result.blocked) {
                null
            } else {
                runCatching { db.outboxDao().listHeaders() }
                    .getOrDefault(emptyList())
                    .filter { it.kind != OutboxKind.WEIGHT }
                    .filter { it.state == SyncState.RETRY }
                    .mapNotNull { it.nextAttemptAt }
                    .filter { it.isAfter(now) }
                    .maxOrNull()
            }
        state.update { previous ->
            val base = if (previous.userId == userId) previous else AccountState(userId)
            // 기다리기만 한 전송은 이전 결과 표시를 그대로 둔다.
            base.copy(
                running = false,
                blocked = result.blocked,
                actionRequired = if (result.held) base.actionRequired else result.actionRequired,
                retryAt = retryAt,
                lastSucceededAt = if (result.error == null && !result.held) now else base.lastSucceededAt,
                lastError = if (result.held) base.lastError else result.error,
            )
        }
        retryAt?.let { scheduler.enqueue(userId, Duration.between(now, it)) }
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
        if (!pulled.failed && !result.stopped) {
            if (stageSync == null) {
                if (pulled.resent) sendRuns(db, result)
            } else if (result.awaitingPrerequisite || pulled.resent) {
                // 병합이 새 행을 만들지 않고 충돌 행만 지울 수도 있다. 의존 순서를 다시 통과해 이어 보낸다.
                var rounds = 0
                while (sendRound(db, userId, SyncReason.APP_FOREGROUND, result) > 0 &&
                    !result.stopped && !result.awaitingPrerequisite
                ) {
                    if (++rounds >= MAX_ROUNDS) {
                        scheduler.enqueue(userId)
                        break
                    }
                }
            }
        }
        // 이번 전송에서 받은 409를 모두 병합해 보냈으면 더 확인할 것이 없다.
        if (db.outboxDao().listHeaders().none { it.state == SyncState.CONFLICT }) result.clearConflict()
    }

    private suspend fun runAfterPassSteps(
        db: LearnRunDatabase,
        userId: Id,
    ) {
        for (step in afterPassSteps) {
            try {
                step.run(db, userId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sync step failed: ${e.javaClass.simpleName}")
            }
        }
    }

    // 동의·profile·기반 상태: 한 행씩 보낸다.

    private suspend fun sendSingle(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        result: PassResult,
    ) {
        val json = NetworkJson.json
        // payload는 보내기 전에 먼저 읽는다. 못 읽으면 그 행만 격리한다.
        when (row.kind) {
            OutboxKind.CONSENT -> {
                val request: suspend () -> Response<ConsentRecordDto> =
                    decodeOrIsolate(db, row, result) {
                        if (row.section == OutboxSections.CONSENT_WITHDRAW) {
                            val consentId = UUID.fromString(row.entityId)
                            val body = json.decodeFromString(ConsentWithdrawDto.serializer(), row.payload)
                            suspend { api.withdrawConsent(consentId, body) }
                        } else {
                            val body = json.decodeFromString(ConsentCreateDto.serializer(), row.payload)
                            suspend { api.recordConsent(body) }
                        }
                    } ?: return
                val prepared = markSyncing(db, row)
                val outcome = call(request)
                if (row.section != OutboxSections.CONSENT_WITHDRAW && outcome.isConsentVersionChanged()) {
                    dropStaleConsent(db, prepared, result)
                    return
                }
                handle(db, listOf(prepared), outcome, result) { ackConsent(db, userId, prepared, it) }
            }

            OutboxKind.PROFILE -> {
                val body = decodeOrIsolate(db, row, result) { json.decodeFromString(ProfilePatchDto.serializer(), row.payload) } ?: return
                val prepared = markSyncing(db, row)
                handle(db, listOf(prepared), call { api.patchProfile(body) }, result) { ackProfile(db, userId, prepared, it) }
            }

            OutboxKind.FOUNDATION -> {
                val decoded =
                    decodeOrIsolate(db, row, result) { json.decodeFromString(FoundationMutationDto.serializer(), row.payload) } ?: return
                // 한 번이라도 보낸 행은 같은 본문으로 다시 보낸다. 처음 보내면 지금 아는 서버 revision을 쓴다.
                val known = db.syncCursorDao().get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)?.revision ?: 0
                val frozen = db.syncCursorDao().get(userId.toString(), StageSyncHandler.receipt(row.mutationId))?.revision
                val base = frozen ?: if (row.attempts > 0) row.baseRevision else known
                // 요청 전에 revision을 남긴다. ACK 유실 뒤 복원 조회가 revision을 바꿔도 본문은 같다.
                db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), StageSyncHandler.receipt(row.mutationId), null, base))
                val prepared = markSyncing(db, row, baseRevision = base)
                val body = decoded.copy(baseRevision = prepared.baseRevision)
                val outcome = call { api.syncFoundation(body) }
                if (!opened(db, userId)) return
                if (stageSync != null && outcome is Outcome.Failed && outcome.failure.code == "REVISION_CONFLICT") {
                    val remote = call { api.getFoundation() }
                    if (!opened(db, userId)) return
                    if (remote is Outcome.Failed) {
                        fail(db, listOf(prepared), remote.failure, result)
                        return
                    }
                    if (remote is Outcome.Ok && stageSync.reconcileLatePromotion(db, userId, prepared, remote.body)) return
                }
                handle(db, listOf(prepared), outcome, result) { ackFoundation(db, userId, prepared, it) }
            }

            OutboxKind.RUN, OutboxKind.WEIGHT, OutboxKind.MILESTONE, OutboxKind.REGISTERED -> {
                Unit
            }
        }
    }

    private suspend fun <T : Any> sendRegistered(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        mutation: RegisteredMutation<T>,
        result: PassResult,
    ) {
        val request =
            try {
                mutation.prepare(db, userId, row)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 다른 spec이 만든 prepare가 무엇을 던지든 이 행만 격리해 뒤 순서가 멈추지 않게 한다.
                fail(db, listOf(row), Failure(DomainError.Validation(LOCAL_INVALID_ROW), FailureKind.REJECTED, LOCAL_INVALID_ROW), result)
                return
            }
        val prepared = markSyncing(db, row)
        val outcome = call(request)
        if (outcome is Outcome.Failed && outcome.failure.code in mutation.deferredErrorCodes) {
            defer(db, prepared, outcome.failure.code, mutation.maxDeferredAttempts)
            return
        }
        handle(db, listOf(prepared), outcome, result) { body ->
            db.outboxDao().delete(prepared.mutationId)
            mutation.ack(db, userId, prepared, body)
        }
    }

    /** 그 행만 늦춘다. PENDING으로 두고 행 nextAttemptAt을 backoff로 정한다. 횟수를 넘으면 지운다. 전송 결과(result)에는 남기지 않는다. */
    private suspend fun defer(
        db: LearnRunDatabase,
        row: OutboxEntity,
        code: String,
        maxAttempts: Int,
    ) {
        val attempts = row.attempts + 1
        if (attempts >= maxAttempts) {
            db.outboxDao().delete(row.mutationId)
            return
        }
        db.outboxDao().updateState(
            mutationId = row.mutationId,
            state = SyncState.PENDING,
            attempts = attempts,
            nextAttemptAt = clock.now().plus(backoff.delayFor(attempts, retryAfter = null)),
            lastError = "$DEFERRED_PREFIX$code",
        )
    }

    private fun OutboxRow.isDeferred(now: Instant): Boolean =
        state == SyncState.PENDING && lastError?.startsWith(DEFERRED_PREFIX) == true && nextAttemptAt?.isAfter(now) == true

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
        // 동의 생성 요청에는 id가 없어 서버가 새 id를 준다. 남은 철회 요청과 아직 안 보낸 run start도 새 id로 옮긴다.
        if (server.id.toString() != row.entityId) {
            dao.delete(row.entityId)
            db.outboxDao().reassignEntity(row.entityId, server.id.toString())
            remapStartConsent(db, row.entityId, server.id)
        }
        // 서버가 아직 모르는 offline 철회 시각은 지킨다(보수적 차단).
        dao.upsert(server.copy(withdrawalObservedAt = server.withdrawalObservedAt ?: local?.withdrawalObservedAt).toEntity())
    }

    /**
     * 옛 문구에 한 동의(서버 409 CONSENT_VERSION_CHANGED)는 서버에 없는 동의라 로컬 행과 남은 철회 요청을 지운다(T124).
     * 다시 보내도 같은 결과라 CONFLICT로 남기지 않는다. 그 동의를 참조한 run start는 그대로 두고 서버가 불허로 판단한다.
     * 철회하지 않은 동의였으면 그 종류를 재동의 대상으로 남겨 재동의 화면이 현재 문구로 다시 묻게 한다(FR-015).
     * 지운 뒤 현재 문구를 다시 받아 재동의 화면이 새 버전을 보게 한다.
     */
    private suspend fun dropStaleConsent(
        db: LearnRunDatabase,
        row: OutboxEntity,
        result: PassResult,
    ) {
        var dropped: ConsentRecord? = null
        ack(db, listOf(row), result) {
            val local = db.consentRecordDao().get(row.entityId)?.toDomain()
            db.outboxDao().listByEntity(row.entityId).forEach { db.outboxDao().delete(it.mutationId) }
            db.consentRecordDao().delete(row.entityId)
            // 지우기까지 끝났을 때만 표시한다.
            dropped = local
        }
        dropped?.takeIf { !it.withdrawn }?.let { consentDocuments?.reconsent?.mark(it.userId, it.kind, it.agreedAt) }
        consentDocuments?.refresh()
    }

    private fun Outcome<*>.isConsentVersionChanged(): Boolean = this is Outcome.Failed && failure.code == CONSENT_VERSION_CHANGED

    /**
     * 한 번도 보내지 않은(PENDING·attempts 0) run start만 동의 id를 바꾼다. ack와 같은 트랜잭션이다.
     * 한 번이라도 보낸 start는 서버가 이미 받았을 수 있어 시작 조건(data-model 6절, 서버 409)을 바꾸지 않는다.
     * 그런 run이 서버에서 옛 id로 거절되면 REJECTED로 남는다.
     */
    private suspend fun remapStartConsent(
        db: LearnRunDatabase,
        oldId: String,
        newId: Id,
    ) {
        val json = NetworkJson.json
        val runs = db.runDao()
        val unsentStarts =
            db.outboxDao().listBySection(OutboxSections.START).filter {
                it.kind == OutboxKind.RUN && it.state == SyncState.PENDING && it.attempts == 0
            }
        for (row in unsentStarts) {
            // 못 읽는 start는 보낼 때 따로 격리하므로 여기서는 건너뛴다.
            val start = runCatching { json.decodeFromString(RunStartDto.serializer(), row.payload) }.getOrNull() ?: continue
            val ai = start.aiConsentId?.toString() == oldId
            val training = start.trainingConsentId?.toString() == oldId
            if (!ai && !training) continue
            val remapped =
                start.copy(
                    aiConsentId = if (ai) newId.value else start.aiConsentId,
                    trainingConsentId = if (training) newId.value else start.trainingConsentId,
                )
            db.outboxDao().update(row.copy(payload = json.encodeToString(RunStartDto.serializer(), remapped)))
            val run = runs.getRun(row.entityId) ?: continue
            val columns =
                run.start.copy(
                    aiConsentId = if (run.start.aiConsentId == oldId) newId.toString() else run.start.aiConsentId,
                    trainingConsentId = if (run.start.trainingConsentId == oldId) newId.toString() else run.start.trainingConsentId,
                )
            runs.upsertRun(run.copy(start = columns))
        }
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
            profiles.upsert(restored.profile.toEntity(restored.revision, restored.updatedAt).keepingUnsentNotification(db, stored))
            user?.let { db.userDao().upsert(it.copy(nickname = restored.user.nickname, avatarUrl = restored.user.avatarUrl)) }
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
        var child = row.mutationId
        while (true) {
            val parentKey = "stage-canonical-parent:$child"
            val source = cursors.get(userId.toString(), parentKey)?.cursor ?: break
            val original = db.outboxDao().get(source) ?: break
            check(original.userId == userId.toString() && original.section == StageSyncHandler.CANONICAL_SOURCE)
            if (cursors.get(userId.toString(), "stage-canonical-source:$source") == null) {
                cursors.upsert(SyncCursorEntity(userId.toString(), "stage-canonical-source:$source", original.payload, null))
            }
            db.outboxDao().delete(source)
            cursors.delete(userId.toString(), StageSyncHandler.receipt(source))
            cursors.delete(userId.toString(), parentKey)
            child = source
        }
        val cursor = cursors.get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)
        cursors.delete(userId.toString(), StageSyncHandler.receipt(row.mutationId))
        cursors.upsert(SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION, cursor?.cursor, body.revision))
        if (stageSync != null) {
            if (row.section == StageSyncHandler.PREPARATION) {
                cursors.upsert(SyncCursorEntity(userId.toString(), StageSyncHandler.acknowledged(row.mutationId), null, body.revision))
            }
            cursors.upsert(
                SyncCursorEntity(
                    userId.toString(),
                    StageSyncHandler.FOUNDATION_STATE,
                    NetworkJson.json.encodeToString(FoundationStateDto.serializer(), body),
                    body.revision,
                ),
            )
        }
        if (db.outboxDao().countByKind(OutboxKind.FOUNDATION) > 0) return
        // 남은 변경이 없으면 서버가 반영한 상태를 그대로 받는다. stage=null은 유지다.
        val snapshot = body.toDomain(userId).getOrNull() ?: return
        val stage = db.stageDao()
        db.journeyDao().upsertJourneys(snapshot.journeys.map { it.toEntity() })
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
        include: (OutboxRow) -> Boolean = { true },
    ): Int {
        // 고를 때는 본문 없이 읽고, 보낼 묶음만 본문까지 읽는다. run 본문은 기록 전체라 쌓인 행을 한꺼번에 읽지 않는다.
        val rows = db.outboxDao().listHeaders().filter { it.kind == OutboxKind.RUN && include(it) }
        // hold 행은 006 종료 tracking과 한 트랜잭션에 생기므로 outbox를 읽은 뒤에 읽어야 종료 tracking 행만 보이는 틈이 없다.
        val held = db.runUploadHoldDao().heldRunIds().toSet()
        // 충돌한 영역은 병합 전까지 그 뒤 변경도 보내지 않는다.
        val blocked = rows.filter { it.state == SyncState.CONFLICT }.map { it.entityId to it.section }.toSet()
        val endedAt = mutableMapOf<String, Instant?>()
        val sendable =
            rows.filter { row ->
                row.isSendable() &&
                    (row.entityId to row.section) !in blocked &&
                    // 사용자가 짧은 기록을 보관할지 답하기 전에는 start만 보낸다(009 FR-006).
                    !(row.entityId in held && row.section != OutboxSections.START) &&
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
            // 전송은 [mutex] 안에서만 돌아 고른 뒤 다른 전송이 행을 바꾸지 않는다. ack 반영 등으로 상태가 바뀐 행은 다시 걸러 낸다.
            val fresh = db.outboxDao().getAll(chunk.map { it.mutationId }).filter { it.isSendable() }
            if (fresh.isEmpty()) continue
            sendRunChunk(db, fresh, result)
            if (result.stopped) break
        }
        return sendable.size
    }

    private suspend fun sendRunChunk(
        db: LearnRunDatabase,
        chunk: List<OutboxEntity>,
        result: PassResult,
    ) {
        val owner = chunk.firstOrNull()?.userId?.let { Id(UUID.fromString(it)) } ?: return
        if (!opened(db, owner)) return
        // 못 읽는 행은 batch에서 빼고 그 행만 격리한다.
        val decoded =
            chunk.mapNotNull { row ->
                decodeOrIsolate(db, row, result) {
                    row to
                        RunMutationDto(
                            mutationId = UUID.fromString(row.mutationId),
                            runId = UUID.fromString(row.entityId),
                            section = requireNotNull(OutboxSections.runSection(row.section)),
                            baseRevision = 0,
                            payload = NetworkJson.json.parseToJsonElement(row.payload),
                        )
                }
            }
        if (decoded.isEmpty()) return
        // 같은 영역 행이 여럿이면 서버가 앞 행을 반영한 뒤의 revision을 이어서 쓴다.
        val next = mutableMapOf<Pair<String, String>, Long>()
        val mutations = mutableListOf<RunMutationDto>()
        val prepared =
            decoded.map { (row, mutation) ->
                val key = row.entityId to row.section
                val known = next[key] ?: serverRevision(db, row)
                val frozen = db.syncCursorDao().get(row.userId, StageSyncHandler.receipt(row.mutationId))?.revision
                val base =
                    when {
                        frozen != null -> frozen
                        row.section == OutboxSections.START -> 0
                        row.attempts > 0 -> row.baseRevision
                        else -> known
                    }
                next[key] = base + 1
                mutations += mutation.copy(baseRevision = base)
                markSyncing(db, row, base)
            }
        prepared.map { it.entityId }.distinct().forEach { db.runDao().updateSyncState(it, SyncState.SYNCING) }
        val body = RunBatchDto.of(mutations)
        val outcome = call { api.syncRuns(body) }
        if (!opened(db, owner)) return
        when (outcome) {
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
        db.syncCursorDao().delete(row.userId, StageSyncHandler.receipt(row.mutationId))
        // 009 "버리기"가 run을 지운 뒤 늦게 온 ack다. 서버 값을 반영할 run이 없으므로 행만 지우고 끝낸다.
        val run = dao.getRun(row.entityId) ?: return
        val section = requireNotNull(OutboxSections.runSection(row.section))
        // ack 받은 revision보다 로컬이 앞서면(남은 run 영역 행이 있으면) SYNCED가 아니다. 같은 run을 entityId로 쓰는 등록 종류 행
        // (010 반응)은 run 영역이 아니라 세지 않는다(ChangePuller와 같은 기준). 세면 반응이 run을 기다리고 run이 반응을 기다려 둘 다 멈춘다.
        val left = db.outboxDao().listByEntity(row.entityId).filter { it.kind == OutboxKind.RUN }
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
    ): OutboxEntity {
        val prepared = row.copy(state = SyncState.SYNCING, baseRevision = baseRevision)
        db.transact {
            if (row.kind == OutboxKind.RUN || row.kind == OutboxKind.FOUNDATION ||
                row.section in setOf(StageSyncHandler.GUIDE, StageSyncHandler.LADDER)
            ) {
                db.syncCursorDao().upsert(SyncCursorEntity(row.userId, StageSyncHandler.receipt(row.mutationId), null, baseRevision))
            }
            db.outboxDao().update(prepared)
            DomainResult.Success(Unit)
        }
        return prepared
    }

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

    /**
     * ack 반영을 한 트랜잭션으로 한다. DB 오류(닫힌 DB 포함)면 outbox를 지우지 않고 다시 보낸다.
     * 그 밖의 예외는 응답을 반영할 수 없는 행이라 격리한다. 같은 mutationId라 나중에 다시 보내도 서버는 중복으로 본다.
     */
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
        } catch (e: CancellationException) {
            throw e
        } catch (_: SQLiteException) {
            fail(db, rows, Failure(DomainError.Unavailable(), FailureKind.RETRY, LOCAL_ERROR), result)
        } catch (_: IllegalStateException) {
            fail(db, rows, Failure(DomainError.Unavailable(), FailureKind.RETRY, LOCAL_ERROR), result)
        } catch (_: Exception) {
            fail(db, rows, Failure(DomainError.Validation(ACK_REJECTED), FailureKind.REJECTED, ACK_REJECTED), result)
        }
    }

    /** 행을 요청으로 바꾼다. 형식이 깨졌으면(직렬화·UUID·section) 그 행만 REJECTED로 격리하고 null을 준다. */
    private suspend fun <T> decodeOrIsolate(
        db: LearnRunDatabase,
        row: OutboxEntity,
        result: PassResult,
        decode: () -> T,
    ): T? =
        try {
            decode()
        } catch (_: IllegalArgumentException) {
            fail(db, listOf(row), Failure(DomainError.Validation(LOCAL_INVALID_ROW), FailureKind.REJECTED, LOCAL_INVALID_ROW), result)
            null
        }

    private suspend fun fail(
        db: LearnRunDatabase,
        rows: List<OutboxEntity>,
        failure: Failure,
        result: PassResult,
    ) {
        val now = clock.now()
        if (failure.kind == FailureKind.DISCARDED) {
            rows.forEach { db.outboxDao().delete(it.mutationId) }
            result.record(failure)
            return
        }
        rows.forEach { row ->
            val attempts = row.attempts + 1
            val (state, runState) =
                when (failure.kind) {
                    FailureKind.RETRY -> SyncState.RETRY to SyncState.RETRY

                    // 서버에 닿지 않았으므로 시도 횟수를 늘리지 않고 다시 로그인한 뒤 보낸다.
                    FailureKind.AUTH, FailureKind.BLOCKED -> SyncState.PENDING to SyncState.PENDING

                    FailureKind.CONFLICT, FailureKind.REJECTED -> SyncState.CONFLICT to SyncState.CONFLICT

                    FailureKind.DISCARDED -> error("위에서 처리한다")
                }
            val next =
                if (failure.kind == FailureKind.RETRY) {
                    now.plus(backoff.delayFor(attempts, failure.retryAfter, offline = failure.code == OFFLINE_CODE))
                } else {
                    null
                }
            db.outboxDao().updateState(
                mutationId = row.mutationId,
                state = state,
                attempts = if (failure.kind == FailureKind.AUTH || failure.kind == FailureKind.BLOCKED) row.attempts else attempts,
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
        val retryAfter = retryAfterOf(response.headers()["Retry-After"], clock.now())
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
            status == HTTP_UNAUTHORIZED -> {
                Failure(DomainError.Unauthenticated, FailureKind.AUTH, code)
            }

            // 서버는 403을 계정 차단(ACCOUNT_BLOCKED)에만 쓴다(openapi, JwtAuthenticationFilter). 다시 로그인해도 같다.
            status == HTTP_FORBIDDEN -> {
                Failure(DomainError.Unauthenticated, FailureKind.BLOCKED, code)
            }

            // 기록 초기화 이전 상태로 만든 변경(001 US7 FR-036). 다시 보내도 같고 곧 지울 기록이라 행을 버린다.
            code == DATA_RESET_STALE -> {
                Failure(DomainError.Conflict(code), FailureKind.DISCARDED, code)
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

    // backoff(nextAttemptAt)는 행마다 보지 않고 sendRound 앞에서 전송 전체를 멈춘다.
    private fun OutboxRow.isSendable(): Boolean = state == SyncState.PENDING || state == SyncState.RETRY

    /** 보낸 선행 행이 아직 남아 기다려야 하는지. 방금 거절이 확정됐으면 기다리지 않는다. */
    private suspend fun isAwaited(
        db: LearnRunDatabase,
        mutationId: String,
    ): Boolean = db.outboxDao().get(mutationId)?.isFinallyRejected() == false

    /** 4xx(422 등)·로컬 격리로 거절이 확정된 행. 409 CONFLICT와 달리 병합이나 재시도로 다시 보내지 않는다. */
    private fun OutboxRow.isFinallyRejected(): Boolean = state == SyncState.CONFLICT && lastError?.startsWith(REJECTED_PREFIX) == true

    private enum class FailureKind {
        RETRY,
        AUTH,
        BLOCKED,
        CONFLICT,
        REJECTED,

        // 서버가 기록 초기화 이전 변경이라 거절했다(DATA_RESET_STALE). 행을 지우고 이번 전송을 멈춘다.
        DISCARDED,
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

    /** 이번 전송의 결과. 일시 장애·인증 실패·계정 차단은 뒤 순서를 멈춘다. */
    private class PassResult {
        var error: DomainError? = null
        var actionRequired = false
        var stopped = false
        var awaitingPrerequisite = false
        private var kind: FailureKind? = null
        var blocked = false

        // backoff·차단 때문에 아무것도 보내지 않고 기다렸다.
        var held = false

        /** 다시 보내면 올라갈 수 있는 실패(네트워크·서버 일시 장애, 세션 만료)로 멈췄다. */
        val transient: Boolean get() = kind == FailureKind.RETRY || kind == FailureKind.AUTH

        /** 기록 초기화 전 변경을 버리느라 멈췄다. 남은 행은 다음 전송에서 보낸다. */
        val discarded: Boolean get() = kind == FailureKind.DISCARDED

        fun hold(blocked: Boolean) {
            stopped = true
            held = true
            this.blocked = blocked
        }

        fun awaitPrerequisite() {
            awaitingPrerequisite = true
            if (error == null) held = true
        }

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

                FailureKind.BLOCKED -> {
                    stopped = true
                    blocked = true
                }

                FailureKind.CONFLICT, FailureKind.REJECTED -> {
                    actionRequired = true
                }

                FailureKind.DISCARDED -> {
                    stopped = true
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
        val blocked: Boolean = false,
        val actionRequired: Boolean = false,
        val retryAt: Instant? = null,
        val lastSucceededAt: Instant? = null,
        val lastError: DomainError? = null,
    )

    companion object {
        // 전송 중 새 행이 계속 생길 때 한 번에 도는 최대 횟수.
        const val MAX_ROUNDS = 5

        // 로그아웃 전 전송이 버린 행 때문에 멈췄을 때 이어서 도는 최대 횟수.
        private const val LOGOUT_PASSES = 3
        private val SINGLE_ORDER = listOf(OutboxKind.CONSENT, OutboxKind.PROFILE, OutboxKind.FOUNDATION)

        /**
         * 001 종류 순서에 등록한 종류를 기준 종류 바로 뒤로 끼운다. 같은 기준 뒤는 type 이름 순서다.
         * type이 겹치거나 기준에 닿지 못하는 종류(없는 기준·순환)가 있으면 만들 때 거절한다.
         */
        private fun singleOrder(registered: Set<RegisteredMutation<*>>): List<SingleSlot> {
            val duplicated = registered.groupBy { it.type }.filterValues { it.size > 1 }.keys
            require(duplicated.isEmpty()) { "같은 종류 이름을 두 번 등록했다: $duplicated" }
            val byAnchor = registered.groupBy { it.after }

            fun expand(
                slot: SingleSlot,
                anchor: SyncOrderAnchor,
            ): List<SingleSlot> =
                listOf(slot) +
                    byAnchor[anchor].orEmpty().sortedBy { it.type }.flatMap {
                        expand(SingleSlot.Registered(it), SyncOrderAnchor.Registered(it.type))
                    }

            val order =
                SINGLE_ORDER.flatMap { expand(SingleSlot.Builtin(it), SyncOrderAnchor.Kind(it)) } +
                    expand(SingleSlot.RunBatch, SyncOrderAnchor.Kind(OutboxKind.RUN))
            val unreachable = registered.map { it.type } - order.filterIsInstance<SingleSlot.Registered>().map { it.mutation.type }.toSet()
            require(unreachable.isEmpty()) { "보낼 순서를 정할 수 없는 종류: $unreachable" }
            return order
        }

        private const val TAG = "SyncCoordinator"
        private const val OFFLINE_CODE = "OFFLINE"
        private val OFFLINE = Outcome.Failed(Failure(DomainError.Offline, FailureKind.RETRY, OFFLINE_CODE))
        private const val OFFLINE_ERROR = "RETRY:$OFFLINE_CODE"
        private val SKIPS_OFFLINE_BACKOFF = setOf(SyncReason.MANUAL, SyncReason.CONNECTIVITY_RESTORED)
        private const val BLOCKED_PREFIX = "BLOCKED:"
        private const val REJECTED_PREFIX = "REJECTED:"
        private const val DEFERRED_PREFIX = "DEFERRED:"
        private const val LOCAL_ERROR = "LOCAL_APPLY_FAILED"
        private const val LOCAL_INVALID_ROW = "LOCAL_INVALID_ROW"
        private const val ACK_REJECTED = "ACK_APPLY_REJECTED"
        private const val DATA_RESET_STALE = "DATA_RESET_STALE"
        private const val CURSOR_EXPIRED = "CURSOR_EXPIRED"
        private const val CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED"
        private const val MAX_BATCH = 100
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_CONFLICT = 409
        private const val HTTP_UNPROCESSABLE = 422
        private const val HTTP_TOO_MANY = 429
        private const val HTTP_SERVER_ERROR = 500
    }
}

/** 한 행씩 보내는 순서의 한 칸. 001 종류이거나 다른 spec이 등록한 종류다. */
private sealed interface SingleSlot {
    fun matches(row: OutboxRow): Boolean

    /** run 행은 개별 전송하지 않고 기존 batch 전송을 이 위치에서 실행한다. */
    data object RunBatch : SingleSlot {
        override fun matches(row: OutboxRow) = false
    }

    data class Builtin(
        val kind: OutboxKind,
    ) : SingleSlot {
        override fun matches(row: OutboxRow) = row.kind == kind
    }

    data class Registered(
        val mutation: RegisteredMutation<*>,
    ) : SingleSlot {
        override fun matches(row: OutboxRow) = row.kind == OutboxKind.REGISTERED && row.section == mutation.type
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
            if (response.code() == HTTP_UNAUTHORIZED) tokenStore.replaceIfCurrent(current, null)
            return false
        }
        if (Id(tokens.userId) != current.userId) return false
        return tokenStore.replaceIfCurrent(
            current,
            StoredTokens(
                tokens.accessToken,
                tokens.refreshToken,
                Id(tokens.userId),
                tokens.accountHint ?: current.accountHint,
            ),
        )
    }

    private companion object {
        private const val HTTP_UNAUTHORIZED = 401
    }
}

/** Retry-After 헤더(openapi: 초 또는 HTTP date)를 대기 시간으로 읽는다. 못 읽으면 null. */
internal fun retryAfterOf(
    header: String?,
    now: Instant,
): Duration? {
    val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    value.toLongOrNull()?.let { return Duration.ofSeconds(it.coerceAtLeast(0)) }
    return try {
        Duration.between(now, ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).coerceAtLeast(Duration.ZERO)
    } catch (_: DateTimeParseException) {
        null
    }
}
