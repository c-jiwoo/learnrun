package com.learnrun.feature.assessment

import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** 화면·ViewModel 테스트용 [AssessmentRepository]. 결과를 미리 정해 두고 호출을 기록한다. */
class FakeAssessmentRepository : AssessmentRepository {
    var outcome: DomainResult<AssessmentOutcome> = DomainResult.Failure(DomainError.Conflict("RUN_NOT_FOUND"))
    var saveValidResult: DomainResult<LadderReservation> = DomainResult.Failure(DomainError.Unavailable())
    var saveInvalidResult: DomainResult<MeasurementResult> = DomainResult.Failure(DomainError.Unavailable())
    var chooseResult: DomainResult<Unit> = DomainResult.Success(Unit)
    var reproposeResult: DomainResult<LadderReservation> = DomainResult.Failure(DomainError.Unavailable())
    val pending = MutableStateFlow<PendingAssessment?>(null)
    val proposals = MutableStateFlow<Map<Id, LadderProposal>>(emptyMap())
    val history = MutableStateFlow<List<MeasurementResult>>(emptyList())

    val savedInvalid = mutableListOf<RunId>()
    val savedValid = mutableListOf<Pair<RunId, Int>>()
    val chosen = mutableListOf<Pair<Id, LadderChoice>>()
    val reproposed = mutableListOf<Id>()

    override fun observePending(): Flow<PendingAssessment?> = pending

    override suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome> = outcome

    override suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult> {
        savedInvalid += runId
        return saveInvalidResult
    }

    override suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation> {
        savedValid += runId to perceivedExertion
        return saveValidResult
    }

    override fun observeProposal(reservationId: Id): Flow<LadderProposal?> = proposals.map { it[reservationId] }

    override suspend fun choose(
        reservationId: Id,
        choice: LadderChoice,
    ): DomainResult<Unit> {
        chosen += reservationId to choice
        return chooseResult
    }

    override suspend fun repropose(cancelledReservationId: Id): DomainResult<LadderReservation> {
        reproposed += cancelledReservationId
        return reproposeResult
    }

    override fun observeHistory(): Flow<List<MeasurementResult>> = history
}
