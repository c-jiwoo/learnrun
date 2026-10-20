package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.LadderRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 003 측정 결과·사다리 추천 저장(data-model 2·3·4절). 001 [StageRepository]·[RunRepository] 위에서 저장한다.
 * 사다리 증가분·범위는 004 [ladderRules]에서 읽는다. 004 구현 전에는 없을 수 있고, 그때 추천이 필요한 저장은 Unavailable이다.
 */
class AssessmentRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val runs: RunRepository,
    private val stages: StageRepository,
    private val profiles: ProfileRepository,
    private val ladderRules: LadderRules?,
) : AssessmentRepository {
    override fun observePending(): Flow<PendingAssessment?> = flowOf(null)

    override suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome> = notYet()

    override suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult> = notYet()

    override suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation> = notYet()

    override fun observeProposal(reservationId: Id): Flow<LadderProposal?> = flowOf(null)

    override suspend fun choose(
        reservationId: Id,
        choice: LadderChoice,
    ): DomainResult<Unit> = notYet()

    override suspend fun repropose(cancelledReservationId: Id): DomainResult<LadderReservation> = notYet()

    override fun observeHistory(): Flow<List<MeasurementResult>> = flowOf(emptyList())

    // 각 User Story에서 채운다.
    private fun notYet(): DomainResult.Failure = DomainResult.Failure(DomainError.Unavailable())
}
