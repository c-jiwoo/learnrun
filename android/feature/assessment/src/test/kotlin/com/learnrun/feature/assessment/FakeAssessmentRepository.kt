package com.learnrun.feature.assessment

import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** 화면·ViewModel 테스트용 [AssessmentRepository]. 결과를 미리 정해 두고 호출을 기록한다. */
class FakeAssessmentRepository : AssessmentRepository {
    var outcome: DomainResult<AssessmentOutcome> = DomainResult.Failure(DomainError.Conflict("RUN_NOT_FOUND"))
    var saveValidResult: DomainResult<LadderReservation?> = DomainResult.Failure(DomainError.Unavailable())
    var saveInvalidResult: DomainResult<MeasurementResult> = DomainResult.Failure(DomainError.Unavailable())
    var startResult: DomainResult<Unit> = DomainResult.Success(Unit)
    var dismissResult: DomainResult<Unit> = DomainResult.Success(Unit)
    val pending = MutableStateFlow<PendingAssessment?>(null)
    val proposals = MutableStateFlow<Map<Id, LadderProposal>>(emptyMap())
    val reassessmentOutcomes = MutableStateFlow<Map<RunId, ReassessmentOutcome>>(emptyMap())
    val history = MutableStateFlow<List<MeasurementResult>>(emptyList())

    val savedInvalid = mutableListOf<RunId>()
    val savedValid = mutableListOf<Pair<RunId, Int>>()
    val started = mutableListOf<Pair<Id, Goal?>>()
    val dismissed = mutableListOf<Id>()

    override fun observePending(): Flow<PendingAssessment?> = pending

    override suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome> = outcome

    override suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult> {
        savedInvalid += runId
        return saveInvalidResult
    }

    override suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation?> {
        savedValid += runId to perceivedExertion
        return saveValidResult
    }

    override fun observeProposal(reservationId: Id): Flow<LadderProposal?> = proposals.map { it[reservationId] }

    override suspend fun start(
        reservationId: Id,
        journeyGoal: Goal?,
    ): DomainResult<Unit> {
        started += reservationId to journeyGoal
        return startResult
    }

    override suspend fun dismiss(reservationId: Id): DomainResult<Unit> {
        dismissed += reservationId
        return dismissResult
    }

    override fun observeReassessmentOutcome(runId: RunId): Flow<ReassessmentOutcome?> = reassessmentOutcomes.map { it[runId] }

    override fun observeHistory(): Flow<List<MeasurementResult>> = history
}
