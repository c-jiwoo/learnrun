package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.assessment.ReservationPolicy
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * 003 측정 결과·첫 여정 추천 저장(data-model 2·3·4절). 001 Room 표와 outbox를 그대로 쓴다.
 *
 * - 측정 결과와 새 제안·이전 제안 취소는 한 Room 트랜잭션·한 foundation 변경으로 저장한다. 001 [StageRepository]에는 예약을 만드는 port가 없어
 *   같은 모듈의 StageDao·[OutboxWriter]로 직접 쓴다.
 * - 첫 여정 계산은 004 [journeyRules]가 한다. 003은 이유 한 줄만 붙여 추천 기록으로 남긴다.
 * - 첫 측정 "시작"은 001 [StageRepository.selectLadder]가 APPLIED·여정·첫 StageState를 한 트랜잭션에서 만든다.
 *   그 전에 추천 기록이 지금 적용 중인 축·고정값·목표 기록과 맞는지 다시 보고, 다르면 오래된 제안으로 거절한다.
 * - 재측정의 수준 판단·새 여정 시작은 U3(T112·T114)에서 붙인다. 그 전까지 재측정 유효 결과는 측정 결과만 저장한다.
 */
class AssessmentRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val stages: StageRepository,
    private val journeyRules: JourneyRules,
) : AssessmentRepository {
    // 결과 없는 종료 측정 run을 찾을 때 볼 최근 측정 run 수.
    private val pendingScanLimit = 20

    override fun observePending(): Flow<PendingAssessment?> =
        databases
            .observeAccount(flowOf(null)) { db, userId ->
                combine(
                    db.runDao().observePage(listOf(RunKind.ASSESSMENT), null, null, null, pendingScanLimit),
                    db.stageDao().observeMeasurements(userId.toString()),
                    db.stageDao().observeReservations(userId.toString()),
                ) { runs, measurements, reservations ->
                    val measured = measurements.map { it.runId }.toSet()
                    val unsaved =
                        runs.map { it.toDomain() }.firstOrNull {
                            it.endedAt != null && it.start.axis != Axis.WEIGHT && it.id.toString() !in measured
                        }
                    when {
                        unsaved != null -> {
                            PendingAssessment.AwaitingResult(unsaved.id)
                        }

                        else -> {
                            reservations
                                .map { it.toDomain() }
                                .lastOrNull { it.status == LadderReservationStatus.AWAITING_SELECTION }
                                ?.let { PendingAssessment.AwaitingSelection(it) }
                        }
                    }
                }
            }.distinctUntilChanged()

    override suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome> =
        databases.write { db, userId ->
            loadRun(db, userId, runId).map { run ->
                val saved = db.stageDao().getMeasurementByRun(runId.toString())?.toDomain()
                if (saved != null) {
                    AssessmentOutcome(runId, saved.type, saved.storedComputation(), saved)
                } else {
                    val type = typeNow(db, userId)
                    AssessmentOutcome(runId, type, compute(run, type), null)
                }
            }
        }

    override suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult> =
        databases.write { db, userId ->
            db.transact {
                loadRun(db, userId, runId).flatMap { run ->
                    db.stageDao().getMeasurementByRun(runId.toString())?.toDomain()?.let { saved ->
                        return@transact if (!saved.valid) DomainResult.Success(saved) else alreadySaved()
                    }
                    val type = typeNow(db, userId)
                    val computation = compute(run, type)
                    val reason = computation.invalidReason ?: return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "valid")
                    measurement(run, userId, type, computation, perceivedExertion = null, invalidReason = reason.name)
                        .validate()
                        .map { measurement ->
                            db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
                            outbox.foundation(db, userId, measurement.id, measurements = listOf(measurement))
                            measurement
                        }
                }
            }
        }

    override suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation?> {
        if (perceivedExertion !in AssessmentRules.EXERTION_SCALE) {
            return validationFailure(ValidationCodes.OUT_OF_RANGE, "perceivedExertion")
        }
        // 004가 첫 여정을 풀지 못해도 측정 결과는 남긴다. 남기지 않으면 앱을 열 때마다 같은 결과 화면으로 돌아온다.
        var journeyUnavailable = false
        val result =
            databases.write { db, userId ->
                db.transact {
                    loadRun(db, userId, runId).flatMap { run ->
                        if (run.start.axis == Axis.WEIGHT) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "axis")
                        val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                        db.stageDao().getMeasurementByRun(runId.toString())?.toDomain()?.let { saved ->
                            // 두 번 누른 저장은 처음 만든 제안을 돌려준다. 제안 없이 저장한 재측정은 null이다.
                            val proposal = reservations.lastOrNull { it.measurementId == saved.id }
                            return@transact when {
                                proposal != null -> DomainResult.Success(proposal)
                                saved.valid && saved.type == MeasurementType.REASSESSMENT -> DomainResult.Success(null)
                                saved.valid -> DomainResult.Failure(JOURNEY_UNAVAILABLE)
                                else -> alreadySaved()
                            }
                        }
                        val type = typeNow(db, userId)
                        val plan = AssessmentPlanFactory.fromRun(run, type)
                        val computation = MeasurementCalculator.compute(run, plan)
                        if (!computation.valid) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "valid")
                        val draft = measurement(run, userId, type, computation, perceivedExertion, invalidReason = null)
                        draft.validate().flatMap { measurement ->
                            if (type == MeasurementType.REASSESSMENT) {
                                // 재측정 수준 판단(ReassessmentEvaluator)은 U3에서 붙인다. 그 전까지는 측정 결과만 남긴다.
                                db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
                                outbox.foundation(db, userId, measurement.id, measurements = listOf(measurement))
                                return@flatMap DomainResult.Success(null)
                            }
                            // 측정값은 시작 당시 조건으로 계산하되, 첫 여정은 지금 적용 중인 목표로 제안한다.
                            val target = currentTarget(db, userId) ?: ProfileStageTarget.of(plan.axis, plan.goal, plan.targetDistanceMeters)
                            val writer = ProposalWriter(outbox, ids, journeyRules)
                            when (val created = writer.create(userId, measurement, computation, target)) {
                                is DomainResult.Success -> {
                                    val proposal = created.value
                                    writer.save(
                                        db,
                                        userId,
                                        measurement.id,
                                        ReservationPolicy.onNewProposal(reservations, proposal),
                                        measurement,
                                    )
                                    DomainResult.Success(proposal)
                                }

                                is DomainResult.Failure -> {
                                    if (created.error != JOURNEY_UNAVAILABLE) return@flatMap created
                                    db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
                                    outbox.foundation(db, userId, measurement.id, measurements = listOf(measurement))
                                    journeyUnavailable = true
                                    DomainResult.Success(null)
                                }
                            }
                        }
                    }
                }
            }
        return if (journeyUnavailable) DomainResult.Failure(JOURNEY_UNAVAILABLE) else result
    }

    override fun observeProposal(reservationId: Id): Flow<LadderProposal?> =
        databases
            .observeAccount(flowOf(null)) { db, userId ->
                combine(
                    db.stageDao().observeReservations(userId.toString()),
                    db.stageDao().observeMeasurements(userId.toString()),
                    db.stageDao().observeStage(userId.toString()),
                ) { reservations, measurements, stage ->
                    val reservation = reservations.map { it.toDomain() }.firstOrNull { it.id == reservationId } ?: return@combine null
                    val measurement =
                        measurements.firstOrNull { it.id == reservation.measurementId.toString() }?.toDomain() ?: return@combine null
                    LadderProposal(
                        reservation = reservation,
                        measurement = measurement,
                        recommendation = reservation.toRecommendation(journeyRules),
                        currentStage = stage?.toDomain()?.takeIf { measurement.type == MeasurementType.REASSESSMENT },
                    )
                }
            }.distinctUntilChanged()

    override suspend fun start(
        reservationId: Id,
        journeyGoal: Goal?,
    ): DomainResult<Unit> =
        databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                ReservationPolicy.onStart(reservations, reservationId).flatMap { reservation ->
                    val measurement =
                        db.stageDao().getMeasurement(reservation.measurementId.toString())?.toDomain()
                            ?: return@flatMap DomainResult.Failure(DomainError.Conflict(MEASUREMENT_NOT_FOUND))
                    // 재측정 "새 여정 시작"은 U3(T114)에서 004 ReassessmentJourneyRepository로 붙인다.
                    if (measurement.type == MeasurementType.REASSESSMENT) return@flatMap DomainResult.Failure(DomainError.Unavailable())
                    // 검사에 필요한 값이 없으면 시작하지 않는다. 추천 기록 값으로 대신하면 오래된 목표를 승인할 수 있다.
                    val target = currentTarget(db, userId) ?: return@flatMap validationFailure(ValidationCodes.REQUIRED, "axis")
                    // 측정 run이 없으면 가장 긴 연속 달리기를 다시 구할 수 없어 재계산 값이 달라진다. 그때는 추천 기록을 그대로 쓴다.
                    val computation =
                        computationOf(db, userId, measurement)
                            ?: return@flatMap if (journeyGoal != null &&
                                journeyGoal !in reservation.toRecommendation(journeyRules)?.intermediateOptions.orEmpty()
                            ) {
                                validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
                            } else {
                                startAsRecorded(reservation, journeyGoal, longest = null)
                            }
                    ProposalWriter(outbox, ids, journeyRules).recommend(measurement, computation, target).flatMap { current ->
                        when {
                            current.fixedValue.axis != reservation.axis || current.storedGoal() != reservation.goal -> {
                                DomainResult.Failure(DomainError.Conflict(ASSESSMENT_PROPOSAL_STALE))
                            }

                            // 중간 목표는 이 여정의 후보에서만 고른다. 후보가 없는 여정에는 넘기지 않는다(FR-024).
                            journeyGoal != null && journeyGoal !in current.intermediateOptions -> {
                                validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
                            }

                            // 목표 재검사와 첫 여정 생성을 같은 Room 트랜잭션에 묶는다.
                            else -> {
                                startAsRecorded(reservation, journeyGoal, LadderRecommender.longestContinuous(computation))
                            }
                        }
                    }
                }
            }
        }

    override suspend fun dismiss(reservationId: Id): DomainResult<Unit> =
        databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                ReservationPolicy.onCancel(reservations, reservationId).map { cancelled ->
                    saveFoundationRows(db, outbox, userId, cancelled.id, listOf(cancelled))
                }
            }
        }

    // 재측정 수준 판단은 U3(T112·T114)에서 붙인다.
    override fun observeReassessmentOutcome(runId: RunId): Flow<ReassessmentOutcome?> = flowOf(null)

    override fun observeHistory(): Flow<List<MeasurementResult>> =
        databases
            .observeAccount(flowOf(emptyList())) { db, userId ->
                db.stageDao().observeMeasurements(userId.toString()).map { rows -> rows.map { it.toDomain() } }
            }.distinctUntilChanged()

    private suspend fun loadRun(
        db: LearnRunDatabase,
        userId: Id,
        runId: RunId,
    ): DomainResult<RunRecord> {
        val run =
            db
                .runDao()
                .getAggregate(runId.toString())
                ?.toDomain()
                ?.takeIf { it.userId == userId }
                ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        if (run.kind != RunKind.ASSESSMENT) return validationFailure(ValidationCodes.MISMATCH, "kind")
        if (run.endedAt == null) return validationFailure(ValidationCodes.REQUIRED, "tracking.endedAt")
        return DomainResult.Success(run)
    }

    // 측정 구분은 측정 시작 때 StageState가 있었는지로 정한다(data-model 2절). 결과 저장 전에 stage가 바뀌는 일은 없다.
    private suspend fun typeNow(
        db: LearnRunDatabase,
        userId: Id,
    ): MeasurementType = if (db.stageDao().getStage(userId.toString()) == null) MeasurementType.FIRST else MeasurementType.REASSESSMENT

    private fun compute(
        run: RunRecord,
        type: MeasurementType,
    ): MeasurementComputation = MeasurementCalculator.compute(run, AssessmentPlanFactory.fromRun(run, type))

    private fun measurement(
        run: RunRecord,
        userId: Id,
        type: MeasurementType,
        computation: MeasurementComputation,
        perceivedExertion: Int?,
        invalidReason: String?,
    ): MeasurementResult {
        val plan = AssessmentPlanFactory.fromRun(run, type)
        return MeasurementResult(
            id = ids.newId(),
            userId = userId,
            runId = run.id,
            type = type,
            configuration = plan.configuration,
            sustainedMs = computation.sustainedMs,
            distanceMeters = computation.distanceMeters,
            comfortablePaceSecPerKm = computation.comfortablePaceSecPerKm,
            endReason = computation.endReason,
            perceivedExertion = perceivedExertion,
            valid = computation.valid,
            invalidReason = invalidReason,
            measuredAt = requireNotNull(run.endedAt),
            axis = plan.axis,
            goal = plan.goal,
            estimatedTargetTimeMs = computation.estimatedTargetTimeMs,
        )
    }

    // 지금 적용 중인 스테이지 축·목표. 체중 줄이기는 ProfileStageTarget대로 목표 없는 이어 달리는 시간이다.
    private suspend fun currentTarget(
        db: LearnRunDatabase,
        userId: Id,
    ): ProfileStageTarget? =
        db
            .userProfileDao()
            .get(userId.toString())
            ?.toDomain()
            ?.let { ProfileStageTarget.of(it) }

    // 측정 run으로 다시 계산해 처음 달려요의 가장 긴 연속 달리기까지 얻는다. run이 없으면 null이다.
    private suspend fun computationOf(
        db: LearnRunDatabase,
        userId: Id,
        measurement: MeasurementResult,
    ): MeasurementComputation? =
        when (val run = loadRun(db, userId, measurement.runId)) {
            is DomainResult.Success -> compute(run.value, measurement.type)
            is DomainResult.Failure -> null
        }

    private suspend fun startAsRecorded(
        reservation: LadderReservation,
        journeyGoal: Goal?,
        longest: ContinuousSegment?,
    ): DomainResult<Unit> = stages.selectLadder(reservation.id, LadderChoice.DEFAULT, journeyGoal, longest).map { }

    private fun alreadySaved(): DomainResult.Failure = DomainResult.Failure(DomainError.Conflict(ASSESSMENT_ALREADY_SAVED))

    companion object {
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
        const val ASSESSMENT_ALREADY_SAVED = "ASSESSMENT_ALREADY_SAVED"
        const val MEASUREMENT_NOT_FOUND = "MEASUREMENT_NOT_FOUND"
        const val ASSESSMENT_PROPOSAL_STALE = "ASSESSMENT_PROPOSAL_STALE"

        /** 004가 지금 측정값과 목표로 첫 여정을 풀지 못했다. 측정 결과만 남기고 다시 재게 한다. */
        val JOURNEY_UNAVAILABLE = DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "journeyGoal")
    }
}
