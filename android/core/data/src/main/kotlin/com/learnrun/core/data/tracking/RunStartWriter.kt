package com.learnrun.core.data.tracking

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.tracking.RecordSupplement
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunStartStore
import javax.inject.Inject

/**
 * 시작 저장(006 research 13절, T040). 001 [RunRepository.start]가 발급한 runId·시작 조건·outbox, 정책 보충값([RecordSupplement]),
 * 첫 `run_sessions` 행을 한 Room 트랜잭션으로 쓴다. 하나라도 실패하면 run도 남지 않는다.
 */
class RunStartWriter
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val runs: RunRepository,
    ) : RunStartStore {
        override suspend fun start(
            request: StartRequest,
            supplement: RecordSupplement?,
            session: (RunRecord) -> RunSessionRecord,
        ): DomainResult<RunRecord> =
            databases.write { db, _ ->
                db.transact {
                    // 휴대폰에 진행 중 run은 하나다(data-model 1절).
                    if (db.runSessionDao().active() != null) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
                    runs.start(request).flatMap { runId ->
                        val supplemented =
                            supplement?.takeIf { it.hasValues }?.let { runs.appendTracking(runId, it.toPatch()) }
                                ?: DomainResult.Success(Unit)
                        supplemented.flatMap {
                            val record =
                                db.runDao().getAggregate(runId.toString())?.toDomain()
                                    ?: return@flatMap DomainResult.Failure(DomainError.Conflict(RUN_NOT_SAVED))
                            db.runSessionDao().insert(session(record).toEntity())
                            DomainResult.Success(record)
                        }
                    }
                }
            }

        private val RecordSupplement.hasValues: Boolean get() = intervals.isNotEmpty() || intervalSummary != null

        private fun RecordSupplement.toPatch(): TrackingPatch =
            TrackingPatch(
                elapsedMs = 0,
                movingMs = 0,
                maxContinuousMovingMs = null,
                durationGoalAchieved = null,
                distanceMeters = 0.0,
                averagePaceSecPerKm = null,
                stepCount = null,
                intervals = intervals,
                intervalSummary = intervalSummary,
            )

        private companion object {
            const val RUN_NOT_SAVED = "RUN_NOT_SAVED"
        }
    }
