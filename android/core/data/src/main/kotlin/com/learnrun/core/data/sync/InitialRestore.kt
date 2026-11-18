package com.learnrun.core.data.sync

import android.database.sqlite.SQLiteException
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.stage.remote.StageRestore
import com.learnrun.core.data.stage.remote.StageSyncHandler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import javax.inject.Inject

/**
 * 로그인 뒤 서버 상태를 계정 DB로 받는다(T095, FR-003, quickstart 1-3).
 * 순서는 프로필 → 동의 → 기반 상태 → run이다. run은 `GET /me/runs`를 페이지 끝까지 받고 페이지마다 cursor를 같이 저장해,
 * 중간에 끊겨도 다음 복원이 저장한 cursor부터 이어 받는다. 마지막 쪽까지 받으면 [SyncCursorEntity.STREAM_RUNS_RESTORED] 행을 남긴다.
 *
 * - 같은 계정으로 다시 로그인해 보관한 기록·outbox가 있으면(KEEP_LOCAL) 아직 안 보낸 쪽이 앞서 있으므로 그 항목은 덮어쓰지 않는다.
 *   병합은 변경분 수신(T115)이 맡는다.
 * - 서버가 만료로 표시한 미종료 run(T179)은 [dropExpiredRun]으로 정리하고 저장하지 않는다.
 * - 완료된 run(endedAt 있음)을 이 기기에서 처음 완료로 저장하면 커밋 뒤 `RunCompleted(SYNC_RESTORE)`를 낸다(data-model 16절).
 * - 동의 기록은 task 원문 목록에 없지만 달리기 시작 snapshot(ConsentRepository.snapshotAtStart)이 로컬 동의 id를 읽으므로 같이 받는다.
 */
class InitialRestore
    @Inject
    constructor(
        private val api: FoundationApi,
        private val databases: UserDatabaseProvider,
        private val runs: RunRepositoryImpl,
        private val clock: Clock,
        private val stageRestore: StageRestore? = null,
    ) {
        data class Summary(
            val runsStored: Int,
            val restoredCompleted: List<RunId>,
        )

        /** [userId] 계정 DB가 열려 있어야 한다. 한 단계라도 실패하면 그 결과를 돌려주고, 이미 저장한 단계는 남긴다. */
        suspend fun restore(
            userId: Id,
            accountHint: String?,
        ): DomainResult<Summary> {
            val opened = databases.current.value?.takeIf { it.userId == userId } ?: return DomainResult.Failure(DomainError.Unauthenticated)
            val db = opened.database
            return try {
                restoreProfile(db, userId, accountHint).ifFailed { return it }
                restoreConsents(db, userId).ifFailed { return it }
                stageRestore?.ladders(db, userId)?.ifFailed { return it }
                restoreFoundation(db, userId).ifFailed { return it }
                val restored = restoreRuns(db, userId)
                restored.ifFailed { return it }
                stageRestore?.guides(db, userId)?.ifFailed { return it }
                if (!opened(db, userId)) return DomainResult.Failure(DomainError.Unauthenticated)
                restored
            } catch (_: SQLiteException) {
                DomainResult.Failure(DomainError.Unavailable())
            }
        }

        /** run 복원을 마지막 쪽까지 끝내지 못한 계정인지. 앱을 다시 열 때 복원을 이어 할지 정한다. */
        suspend fun needsRestore(userId: Id): Boolean {
            val db =
                databases.current.value
                    ?.takeIf { it.userId == userId }
                    ?.database ?: return false
            return db.syncCursorDao().get(userId.toString(), SyncCursorEntity.STREAM_RUNS_RESTORED) == null ||
                (stageRestore != null && db.syncCursorDao().get(userId.toString(), StageRestore.STREAM_RESTORED) == null)
        }

        private suspend fun restoreProfile(
            db: LearnRunDatabase,
            userId: Id,
            accountHint: String?,
        ): DomainResult<Unit> {
            val body =
                when (val result = apiCall { api.getProfile() }) {
                    is DomainResult.Failure -> return result
                    is DomainResult.Success -> result.value
                }
            val currentYear = RunCalendar.localDateOf(clock.now(), clock.zoneId()).year
            val restored =
                when (val decoded = body.toDomain(accountHint, currentYear)) {
                    is DomainResult.Failure -> return decoded
                    is DomainResult.Success -> decoded.value
                }
            return db.transact {
                if (!opened(db, userId)) return@transact DomainResult.Failure(DomainError.Unauthenticated)
                val pendingProfile = db.outboxDao().countByKind(OutboxKind.PROFILE) > 0
                val storedUser = db.userDao().get(userId.toString())
                // 보내지 않은 닉네임 변경이 있으면 로컬 닉네임을 지킨다.
                val nickname = if (pendingProfile && storedUser != null) storedUser.nickname else restored.user.nickname
                db.userDao().upsert(restored.user.copy(nickname = nickname).toEntity())
                if (!pendingProfile) {
                    val local = db.userProfileDao().get(userId.toString())
                    db.userProfileDao().upsert(
                        restored.profile.toEntity(restored.revision, restored.updatedAt).keepingUnsentNotification(db, local),
                    )
                }
                DomainResult.Success(Unit)
            }
        }

        private suspend fun restoreConsents(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Unit> {
            val body =
                when (val result = apiCall { api.getConsents() }) {
                    is DomainResult.Failure -> return result
                    is DomainResult.Success -> result.value
                }
            val restored =
                when (val decoded = body.toDomain(userId)) {
                    is DomainResult.Failure -> return decoded
                    is DomainResult.Success -> decoded.value
                }
            return db.transact {
                if (!opened(db, userId)) return@transact DomainResult.Failure(DomainError.Unauthenticated)
                val dao = db.consentRecordDao()
                restored.records.forEach { server ->
                    if (db.outboxDao().listByEntity(server.id.toString()).isNotEmpty()) return@forEach
                    val local = dao.get(server.id.toString())?.toDomain()
                    // 서버가 아직 모르는 offline 철회 시각은 지킨다(보수적 차단).
                    dao.upsert(server.copy(withdrawalObservedAt = server.withdrawalObservedAt ?: local?.withdrawalObservedAt).toEntity())
                }
                DomainResult.Success(Unit)
            }
        }

        private suspend fun restoreFoundation(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Unit> {
            val body =
                when (val result = apiCall { api.getFoundation() }) {
                    is DomainResult.Failure -> return result
                    is DomainResult.Success -> result.value
                }
            val snapshot =
                when (val decoded = body.toDomain(userId)) {
                    is DomainResult.Failure -> return decoded
                    is DomainResult.Success -> decoded.value
                }
            return db.transact {
                if (!opened(db, userId)) return@transact DomainResult.Failure(DomainError.Unauthenticated)
                if (stageRestore != null) {
                    db.syncCursorDao().upsert(
                        SyncCursorEntity(
                            userId.toString(),
                            StageSyncHandler.FOUNDATION_STATE,
                            NetworkJson.json.encodeToString(FoundationStateDto.serializer(), body),
                            body.revision,
                        ),
                    )
                }
                // 보내지 않은 기반 상태 변경이 있으면 서버 값을 덮지 않고 revision도 그대로 둔다(SyncCoordinator가 보낼 때 정한다).
                if (db.outboxDao().countByKind(OutboxKind.FOUNDATION) > 0) return@transact DomainResult.Success(Unit)
                val cursors = db.syncCursorDao()
                val cursor = cursors.get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)
                cursors.upsert(SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION, cursor?.cursor, snapshot.revision))
                val stage = db.stageDao()
                // 여정을 먼저 저장한다. stage·예약·이력이 가리키는 journeyId가 같은 트랜잭션에 있어야 한다.
                db.journeyDao().upsertJourneys(snapshot.journeys.map { it.toEntity() })
                snapshot.stage?.let { stage.upsertStage(it.toEntity()) }
                db.goalChangeReservationDao().upsertAll(snapshot.goalChanges.map { it.toEntity() })
                stage.upsertMeasurements(snapshot.measurements.map { it.toEntity() })
                stage.upsertReservations(snapshot.ladderReservations.map { it.toEntity() })
                stage.insertHistory(snapshot.ladderHistory.map { it.toEntity() })
                DomainResult.Success(Unit)
            }
        }

        private suspend fun restoreRuns(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Summary> {
            val cursors = db.syncCursorDao()
            var cursor = cursors.get(userId.toString(), SyncCursorEntity.STREAM_RUNS)?.cursor
            var restarted = false
            var stored = 0
            val completed = mutableListOf<RunId>()
            while (true) {
                val page =
                    when (val result = apiCall { api.listRuns(cursor, PAGE_SIZE) }) {
                        is DomainResult.Success -> {
                            result.value
                        }

                        is DomainResult.Failure -> {
                            // 410 CURSOR_EXPIRED면 처음부터 한 번만 다시 받는다.
                            val error = result.error
                            if (error is DomainError.Conflict && error.code == CURSOR_EXPIRED && !restarted) {
                                restarted = true
                                cursor = null
                                continue
                            }
                            return result
                        }
                    }
                val newlyCompleted = mutableListOf<RunId>()
                val last = !page.hasMore || page.items.isEmpty()
                val committed =
                    db.transact {
                        if (!opened(db, userId)) return@transact DomainResult.Failure(DomainError.Unauthenticated)
                        page.items.forEach { dto -> if (storeRun(db, userId, dto, newlyCompleted)) stored += 1 }
                        cursors.upsert(SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_RUNS, page.nextCursor, null))
                        // 마지막 쪽을 저장한 트랜잭션에서만 완료로 표시한다. 중간에 끊기면 needsRestore가 계속 true다.
                        if (last) cursors.upsert(SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_RUNS_RESTORED, null, null))
                        DomainResult.Success(Unit)
                    }
                if (committed is DomainResult.Failure) return committed
                // 커밋이 끝난 뒤에만 낸다.
                newlyCompleted.forEach { runs.notifyRestoredCompleted(it) }
                completed += newlyCompleted
                cursor = page.nextCursor
                if (last) break
            }
            return DomainResult.Success(Summary(stored, completed))
        }

        /** 저장했으면 true. 처음 완료로 저장한 run은 [newlyCompleted]에 더한다. */
        private suspend fun storeRun(
            db: LearnRunDatabase,
            userId: Id,
            dto: RunDto,
            newlyCompleted: MutableList<RunId>,
        ): Boolean {
            if (dto.userId != userId.value) return false
            // 해석할 수 없는 run은 건너뛴다. 다음 변경분 수신이 다시 받는다.
            val record = dto.toDomain().getOrNull() ?: return false
            val runId = record.id.toString()
            if (db.outboxDao().listByEntity(runId).isNotEmpty()) return false
            // 서버가 만료로 표시한 미종료 run은 저장하지 않고, 남길 이유가 없으면 로컬 run도 지운다(T180).
            if (db.dropExpiredRun(dto) != ExpiredRun.NOT_EXPIRED) return false
            val local = db.runDao().getRun(runId)
            db.runDao().upsertAggregate(record.toAggregate(dto.syncColumns()))
            if (record.endedAt != null && local?.tracking?.endedAt == null) newlyCompleted += record.id
            return true
        }

        private fun RunDto.syncColumns(): RunSyncColumns =
            RunSyncColumns(
                contractVersion = contractVersion,
                revision = revision,
                updatedAt = updatedAt,
                startRevision = sectionRevisions.start,
                trackingRevision = sectionRevisions.tracking,
                reportRevision = sectionRevisions.report,
                judgementRevision = sectionRevisions.judgement,
                // 받은 그대로라 로컬 revision이 서버 값과 같다(SYNCED).
                startLocalRevision = sectionRevisions.start,
                trackingLocalRevision = sectionRevisions.tracking,
                reportLocalRevision = sectionRevisions.report,
                judgementLocalRevision = sectionRevisions.judgement,
            )

        private inline fun DomainResult<*>.ifFailed(block: (DomainResult.Failure) -> Nothing) {
            if (this is DomainResult.Failure) block(this)
        }

        private fun opened(
            db: LearnRunDatabase,
            userId: Id,
        ): Boolean = databases.current.value?.let { it.database === db && it.userId == userId } == true

        private companion object {
            const val PAGE_SIZE = 100
            const val CURSOR_EXPIRED = "CURSOR_EXPIRED"
        }
    }
