package com.learnrun.core.data.tracking

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunSessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * 006 중간 저장(research 13절, T014). 지난 저장 뒤 추가된 기록과 `run_sessions` 행을 001 [RunRepository.appendTracking]과 한 Room 트랜잭션으로 쓴다.
 * 이미 저장한 seq는 걸러 내고, 저장한 마지막 seq는 세션 행에 남긴다. 하나라도 실패하면 둘 다 되돌린다.
 */
class RunCheckpointWriter
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val runs: RunRepository,
        private val sync: SyncCoordinator,
    ) : RunSessionStore {
        override suspend fun active(): RunSessionRecord? =
            databases
                .currentOrNull()
                ?.runSessionDao()
                ?.active()
                ?.toDomain()

        override fun observeActive(): Flow<RunSessionRecord?> =
            databases.observeAccount(flowOf(null)) { db, _ -> db.runSessionDao().observeActive().map { it?.toDomain() } }

        override suspend fun checkpoint(
            session: RunSessionRecord,
            patch: TrackingPatch?,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val dao = db.runSessionDao()
                    val stored = dao.get(session.runId.toString())
                    val added = patch?.let { onlyAdded(it, stored) }
                    val appended = added?.let { runs.appendTracking(session.runId, it) } ?: DomainResult.Success(Unit)
                    appended.map { dao.upsert(session.withSavedSeq(stored, added).toEntity()) }
                }
            }

        override suspend fun finish(
            session: RunSessionRecord,
            result: TrackingResult,
            holdUpload: Boolean,
        ): DomainResult<Unit> {
            val opened = databases.current.value ?: return DomainResult.Failure(DomainError.Unauthenticated)
            val finished = runs.finish(session.runId, result, holdUpload = holdUpload)
            val error = (finished as? DomainResult.Failure)?.error
            // finish가 suspend한 사이 계정이 바뀌었으면 새 계정의 복구 행을 건드리지 않는다.
            if (databases.current.value !== opened) return DomainResult.Failure(DomainError.Unauthenticated)
            // 종료 tracking·outbox 커밋 뒤 요청한다. 저장 후 프로세스가 종료된 복구 경로도 남은 행을 전송한다.
            // 짧은 기록의 hold는 sync 쪽에서 계속 적용하며 세션 정리 실패가 전송 요청을 막지는 않는다.
            if (error == null || error.isAlreadyFinished()) sync.requestSync(SyncReason.RUN_FINISHED)
            // 이미 확정된 run(지난번에 확정 뒤 행 삭제 전에 죽은 경우)은 행만 지운다.
            if (error == null || error.isAlreadyFinished()) {
                val deleted =
                    databases.write { db, _ ->
                        if (db !== opened.database) return@write DomainResult.Failure(DomainError.Unauthenticated)
                        db.runSessionDao().delete(session.runId.toString())
                        DomainResult.Success(Unit)
                    }
                return deleted
            }
            // 검증 실패도 복구 대상을 지우지 않는다. 실제 저장한 진행분·seq를 유지하고 종료 의도만 남긴다.
            // 엔진이 종료 전에 시도한 checkpoint까지 실패했다면 그 전 저장 지점으로 복구한다.
            databases.write { db, _ ->
                if (db !== opened.database) return@write DomainResult.Failure(DomainError.Unauthenticated)
                db.transact {
                    val dao = db.runSessionDao()
                    dao.get(session.runId.toString())?.let { stored ->
                        dao.upsert(
                            stored
                                .toDomain()
                                .copy(state = RunSessionState.FINISHING, finishReason = stored.finishReason ?: session.finishReason)
                                .toEntity(),
                        )
                    }
                    DomainResult.Success(Unit)
                }
            }
            return finished
        }

        private fun DomainError.isAlreadyFinished(): Boolean =
            this is DomainError.Validation && code == ValidationCodes.NOT_ALLOWED && field == "tracking.endedAt"

        /** 저장된 seq 뒤의 항목만 남긴다. 일시정지·구간·음성 로그·split은 001이 키로 갱신하므로 그대로 넘긴다. */
        private fun onlyAdded(
            patch: TrackingPatch,
            stored: RunSessionEntity?,
        ): TrackingPatch {
            val pointSeq = stored?.lastPointSeq ?: NONE
            val cadenceSeq = stored?.lastCadenceSeq ?: NONE
            val heartRateSeq = stored?.lastHeartRateSeq ?: NONE
            return patch.copy(
                routePoints = patch.routePoints.filter { it.seq > pointSeq },
                cadenceSamples = patch.cadenceSamples.filter { it.seq > cadenceSeq },
                heartRateSamples = patch.heartRateSamples.filter { it.seq > heartRateSeq },
            )
        }

        private fun RunSessionRecord.withSavedSeq(
            stored: RunSessionEntity?,
            added: TrackingPatch?,
        ): RunSessionRecord =
            copy(
                lastPointSeq = maxOf(stored?.lastPointSeq ?: NONE, added?.routePoints?.maxOfOrNull { it.seq } ?: NONE),
                lastCadenceSeq = maxOf(stored?.lastCadenceSeq ?: NONE, added?.cadenceSamples?.maxOfOrNull { it.seq } ?: NONE),
                lastHeartRateSeq = maxOf(stored?.lastHeartRateSeq ?: NONE, added?.heartRateSamples?.maxOfOrNull { it.seq } ?: NONE),
                lastSegmentSeq = maxOf(stored?.lastSegmentSeq ?: NONE, added?.segments?.maxOfOrNull { it.seq } ?: NONE),
            )

        private companion object {
            const val NONE = -1
        }
    }
