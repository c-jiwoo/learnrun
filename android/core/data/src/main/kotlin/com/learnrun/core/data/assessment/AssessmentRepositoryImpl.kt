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
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.common.Clock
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
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReservationCheck
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * 003 측정 결과·사다리 추천 저장(data-model 2·3·4절). 001 Room 표와 outbox를 그대로 쓴다.
 *
 * - 측정 결과와 새 제안·이전 제안 취소는 한 Room 트랜잭션·한 foundation 변경으로 저장한다. 001 [StageRepository]에는 예약을 만드는 port가 없어
 *   같은 모듈의 StageDao·[OutboxWriter]로 직접 쓴다.
 * - 첫 측정 선택은 001 [StageRepository.selectLadder]가 APPLIED와 첫 StageState를 한 트랜잭션에서 만든다.
 * - 사다리 증가분·범위는 004 [ladderRules]에서 읽는다. 004 구현 전에는 없을 수 있고, 그때 추천이 필요한 저장은 Unavailable이다.
 * - 선택은 현재 프로필·축과 004 [replacementRule]로 목표를 재검사한 뒤에만 허용한다. 규칙 누락은 Unavailable, 프로필·축 누락은 필수 값 오류다.
 */
class AssessmentRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val stages: StageRepository,
    private val profiles: ProfileRepository,
    private val ladderRules: LadderRules?,
    private val replacementRule: LadderReplacementRule? = null,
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
                    AssessmentOutcome(runId, saved.type, saved.toComputation(), saved)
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
    ): DomainResult<LadderReservation> {
        val rules = ladderRules ?: return DomainResult.Failure(DomainError.Unavailable())
        if (perceivedExertion !in AssessmentRules.EXERTION_SCALE) {
            return validationFailure(ValidationCodes.OUT_OF_RANGE, "perceivedExertion")
        }
        return databases.write { db, userId ->
            db.transact {
                loadRun(db, userId, runId).flatMap { run ->
                    if (run.start.axis == Axis.WEIGHT) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "axis")
                    val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                    db.stageDao().getMeasurementByRun(runId.toString())?.toDomain()?.let { saved ->
                        // 두 번 누른 저장은 처음 만든 제안을 돌려준다.
                        val proposal = reservations.lastOrNull { it.measurementId == saved.id }
                        return@transact if (proposal != null) DomainResult.Success(proposal) else alreadySaved()
                    }
                    val type = typeNow(db, userId)
                    val plan = AssessmentPlanFactory.fromRun(run, type)
                    val computation = MeasurementCalculator.compute(run, plan)
                    if (!computation.valid) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "valid")
                    // 측정값은 시작 당시 조건으로 계산하되, 선택할 사다리는 지금 적용 중인 목표로 제안한다.
                    // 체중 줄이기 프로필은 ProfileStageTarget대로 목표 없는 이어 달리는 시간 사다리를 제안한다.
                    val profile = db.userProfileDao().get(userId.toString())?.toDomain()
                    val stageTarget = profile?.let { ProfileStageTarget.of(it) }
                    val axis = stageTarget?.axis ?: plan.axis
                    val goal = if (profile != null && stageTarget != null) AssessmentPlanFactory.goalOf(profile) else plan.goal
                    val target = if (stageTarget != null) stageTarget.targetDistanceMeters else plan.targetDistanceMeters
                    val writer = ProposalWriter(outbox, ids, rules)
                    measurement(run, userId, type, computation, perceivedExertion, invalidReason = null).validate().flatMap { measurement ->
                        writer.create(userId, measurement, axis, goal, target).validate().map { proposal ->
                            writer.save(db, userId, measurement.id, ReservationPolicy.onNewProposal(reservations, proposal), measurement)
                            proposal
                        }
                    }
                }
            }
        }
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
                        easierGoal = easierGoal(reservation) ?: reservation.recommendedFirstGoal,
                        currentStage = stage?.toDomain()?.takeIf { reservation.boundary == ReservationBoundary.NEXT_STAGE_RUN },
                    )
                }
            }.distinctUntilChanged()

    override suspend fun choose(
        reservationId: Id,
        choice: LadderChoice,
    ): DomainResult<Unit> {
        // 재측정은 예약 행만 바꿔 여기서 저장하고, 첫 측정은 001 selectLadder로 넘긴다.
        return databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                val reservation =
                    reservations.firstOrNull { it.id == reservationId }
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(ReservationPolicy.RESERVATION_NOT_FOUND))
                val stage = db.stageDao().getStage(userId.toString())?.toDomain()
                // 검사에 필요한 값이 없으면 선택을 허용하지 않는다. 예약 값으로 대체하면 오래된 목표를 승인할 수 있다.
                val rule = replacementRule ?: return@transact DomainResult.Failure(DomainError.Unavailable())
                val profile =
                    db.userProfileDao().get(userId.toString())?.toDomain()
                        ?: return@transact validationFailure(ValidationCodes.REQUIRED, "profile")
                val stageTarget = ProfileStageTarget.of(profile) ?: return@transact validationFailure(ValidationCodes.REQUIRED, "axis")
                val check =
                    rule.checkReservation(
                        reservation,
                        stageTarget.axis,
                        AssessmentPlanFactory.goalOf(profile),
                        stageTarget.targetDistanceMeters,
                    )
                if (check == ReservationCheck.Cancel) {
                    return@transact DomainResult.Failure(DomainError.Conflict(ASSESSMENT_PROPOSAL_STALE))
                }
                selectedGoal(reservation, choice, stage?.maintenanceGoal).flatMap { goal ->
                    ReservationPolicy
                        .onNewSelection(reservations, ReservationPolicy.Selection(reservationId, choice, goal, clock.now()))
                        .flatMap { rows ->
                            if (reservation.boundary == ReservationBoundary.INITIAL_SELECTION) {
                                // 목표 재검사와 첫 사다리 생성을 같은 Room 트랜잭션에 묶는다.
                                stages.selectLadder(reservationId, choice).map { }
                            } else {
                                if (rows.isNotEmpty()) saveFoundationRows(db, outbox, userId, reservationId, rows)
                                DomainResult.Success(Unit)
                            }
                        }
                }
            }
        }
    }

    override suspend fun repropose(cancelledReservationId: Id): DomainResult<LadderReservation> {
        val rules = ladderRules ?: return DomainResult.Failure(DomainError.Unavailable())
        val profile = profiles.observe().first()
        val writer = ProposalWriter(outbox, ids, rules)
        return databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                val cancelled =
                    reservations.firstOrNull { it.id == cancelledReservationId }
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(ReservationPolicy.RESERVATION_NOT_FOUND))
                if (cancelled.status != LadderReservationStatus.CANCELLED) {
                    return@transact validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
                }
                val measurement =
                    db.stageDao().getMeasurement(cancelled.measurementId.toString())?.toDomain()
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(MEASUREMENT_NOT_FOUND))
                // 지금 적용 중인 축·목표로 다시 계산한다. 프로필에 축이 없으면 취소된 제안의 값을 그대로 쓴다.
                val stageTarget = ProfileStageTarget.of(profile)
                val axis = stageTarget?.axis ?: cancelled.axis
                val goal = if (stageTarget != null) AssessmentPlanFactory.goalOf(profile) else cancelled.goal
                val target = if (stageTarget != null) stageTarget.targetDistanceMeters else cancelled.goal?.distanceMeters
                writer.create(userId, measurement, axis, goal, target).validate().map { proposal ->
                    writer.save(db, userId, proposal.id, ReservationPolicy.onNewProposal(reservations, proposal))
                    proposal
                }
            }
        }
    }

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

    // DEFAULT는 추천 목표, EASIER는 한 칸 더 쉬운 목표, KEEP은 지금 스테이지 목표다(data-model 3절). KEEP은 재측정에서만 고른다.
    private fun selectedGoal(
        reservation: LadderReservation,
        choice: LadderChoice,
        currentGoal: Goal?,
    ): DomainResult<Goal> =
        when (choice) {
            LadderChoice.DEFAULT -> {
                DomainResult.Success(reservation.recommendedFirstGoal)
            }

            LadderChoice.EASIER -> {
                easierGoal(reservation)?.let { DomainResult.Success(it) }
                    ?: DomainResult.Failure(DomainError.Unavailable())
            }

            LadderChoice.KEEP -> {
                // 첫 측정의 KEEP은 ReservationPolicy가 거절한다. 그때는 지금 목표가 없어 추천 목표를 넘긴다.
                DomainResult.Success(currentGoal ?: reservation.recommendedFirstGoal)
            }
        }

    private fun easierGoal(reservation: LadderReservation): Goal? =
        ladderRules?.let { rules ->
            val target = reservation.goal?.distanceMeters?.takeIf { reservation.axis == Axis.RECORD }
            LadderRecommender.easier(reservation.recommendedFirstGoal, reservation.axis, target, rules)
        }

    private fun alreadySaved(): DomainResult.Failure = DomainResult.Failure(DomainError.Conflict(ASSESSMENT_ALREADY_SAVED))

    private fun MeasurementResult.toComputation() =
        MeasurementComputation(
            sustainedMs = sustainedMs,
            distanceMeters = distanceMeters,
            comfortablePaceSecPerKm = comfortablePaceSecPerKm,
            endReason = endReason,
            valid = valid,
            invalidReason = InvalidReason.parse(invalidReason),
            estimatedTargetTimeMs = estimatedTargetTimeMs,
        )

    companion object {
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
        const val ASSESSMENT_ALREADY_SAVED = "ASSESSMENT_ALREADY_SAVED"
        const val MEASUREMENT_NOT_FOUND = "MEASUREMENT_NOT_FOUND"
        const val ASSESSMENT_PROPOSAL_STALE = "ASSESSMENT_PROPOSAL_STALE"
    }
}
