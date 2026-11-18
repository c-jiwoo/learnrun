package com.learnrun.core.data.report

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.feedback.FeedbackReactionMutation
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxSections
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.UploadHoldRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * Room `run_upload_holds` 저장소(T087, data-model 5절, research 15절). hold 행을 지우면 남은 outbox 행이 평소처럼 나가도록 sync를 깨운다.
 * hold 행 만들기는 006 종료 저장이 001 `RunRepository.finish(holdUpload = true)`로 한다. [hold]는 이미 끝난 run에 거는 경로다.
 */
class UploadHoldRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val sync: SyncCoordinator,
    ) : UploadHoldRepository {
        override fun observeHeld(runId: RunId): Flow<Boolean> =
            databases
                .observeAccount(flowOf(false)) { db, _ -> db.runUploadHoldDao().observeExists(runId.toString()) }
                .distinctUntilChanged()

        override suspend fun isHeld(runId: RunId): DomainResult<Boolean> =
            databases.write { db, _ -> DomainResult.Success(db.runUploadHoldDao().exists(runId.toString())) }

        override suspend fun hold(runId: RunId): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val run = db.runDao().getRun(runId.toString()) ?: return@transact validationFailure(ValidationCodes.REQUIRED, "runId")
                    if (run.tracking.endedAt == null) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                    db.runUploadHoldDao().insert(RunUploadHoldEntity(runId.toString(), clock.now()))
                    DomainResult.Success(Unit)
                }
            }

        override suspend fun release(runId: RunId): DomainResult<Unit> {
            val released = databases.write { db, _ -> DomainResult.Success(db.runUploadHoldDao().delete(runId.toString())) }
            return when (released) {
                is DomainResult.Failure -> {
                    released
                }

                is DomainResult.Success -> {
                    if (released.value > 0) wake()
                    DomainResult.Success(Unit)
                }
            }
        }

        override suspend fun discard(runId: RunId): DomainResult<DiscardOutcome> {
            val outcome =
                databases.write { db, _ ->
                    db.transact {
                        val holds = db.runUploadHoldDao()
                        val id = runId.toString()
                        // hold가 없으면 이미 풀려 보냈을 수 있다. 지우지 않고 판정 없이 보관한다(FR-006).
                        if (!holds.exists(id)) return@transact DomainResult.Success(DiscardOutcome.KEPT)
                        if (reachedServer(db, id)) {
                            holds.delete(id)
                            return@transact DomainResult.Success(DiscardOutcome.KEPT)
                        }
                        // data-model 16절 outbox 삭제 규칙의 예외. 남은 행은 모두 PENDING이다.
                        db.outboxDao().deletePendingRunRows(id)
                        db.outboxDao().deleteUnsentRegisteredRows(id, FeedbackReactionMutation.TYPE)
                        db.runReportDetailDao().delete(id)
                        holds.delete(id)
                        // 경로·구간 등 하위 표와 run_sessions는 runs FK CASCADE로 같이 지워진다.
                        db.runDao().deleteRun(id)
                        DomainResult.Success(DiscardOutcome.DISCARDED)
                    }
                }
            if (outcome is DomainResult.Success && outcome.value == DiscardOutcome.KEPT) wake()
            return outcome
        }

        override suspend fun releaseAll(): DomainResult<Int> {
            val released = databases.write { db, _ -> DomainResult.Success(db.runUploadHoldDao().deleteAll()) }
            if (released is DomainResult.Success && released.value > 0) wake()
            return released
        }

        /**
         * 서버에 이미 반영됐거나 반영 중일 수 있으면 true다. tracking 서버 revision이 있거나, start를 뺀 영역 행이 한 번이라도
         * 나갔으면(PENDING이 아니거나 시도 횟수가 있으면) 지우지 않는다. START 행이 PENDING이 아니면(SYNCING·RETRY 등) 서버에
         * START만 있는 run이 남을 수 있어 지우지 않는다. 서버 run 삭제(T090)가 정해지기 전까지는 보관하는 쪽을 택한다.
         */
        private suspend fun reachedServer(
            db: LearnRunDatabase,
            runId: String,
        ): Boolean {
            val trackingRevision =
                db
                    .runDao()
                    .getRun(runId)
                    ?.sync
                    ?.trackingRevision ?: 0
            if (trackingRevision > 0) return true
            return db
                .outboxDao()
                .listByEntity(runId)
                .filter { it.kind == OutboxKind.RUN }
                .any { row ->
                    if (row.section ==
                        OutboxSections.START
                    ) {
                        row.state != SyncState.PENDING
                    } else {
                        row.state != SyncState.PENDING || row.attempts > 0
                    }
                }
        }

        private fun wake() = sync.requestSync(SyncReason.RUN_FINISHED)
    }
