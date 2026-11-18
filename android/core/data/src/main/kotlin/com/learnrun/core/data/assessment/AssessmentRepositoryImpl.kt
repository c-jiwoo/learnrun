package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.assessment.ReassessmentEvaluator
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
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalProfileMapper
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.DefaultReassessmentLevelRule
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.NextJourneyRule
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReassessmentJourneyRepository
import com.learnrun.core.domain.stage.ReassessmentLevelRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

/**
 * 003 측정 결과·첫 여정 추천 저장(data-model 2·3·4절). 001 Room 표와 outbox를 그대로 쓴다.
 *
 * - 측정 결과와 새 제안·이전 제안 취소는 한 Room 트랜잭션·한 foundation 변경으로 저장한다. 001 [StageRepository]에는 예약을 만드는 port가 없어
 *   같은 모듈의 StageDao·[OutboxWriter]로 직접 쓴다.
 * - 첫 여정 계산은 004 [journeyRules]가 한다. 003은 이유 한 줄만 붙여 추천 기록으로 남긴다.
 * - 첫 측정 "시작"은 001 [StageRepository.selectLadder]가 APPLIED·여정·첫 StageState를 한 트랜잭션에서 만든다.
 *   그 전에 추천 기록이 지금 적용 중인 축·고정값·목표 기록과 맞는지 다시 보고, 다르면 오래된 제안으로 거절한다.
 * - 재측정은 004 [levelRule]로 지금 여정 수준을 받는다. 1단계 이상이면 측정 결과만 남기고, 1단계보다 낮으면 새 여정 제안을 같이 남긴다.
 *   "새 여정 시작"은 004 [reassessmentJourneys]가 APPLIED·지금 여정 종료·새 여정·StageState를 한 트랜잭션에서 만든다.
 * - 늘리기·줄이기 여정을 시작하면 확정한 여정 목표를 [profiles]로 프로필 최종 목표에 같이 저장한다(목표 하나로 합치기, 002 FR-029, 003 FR-024).
 *   여정 생성과 같은 Room 트랜잭션이라 한쪽이 실패하면 둘 다 되돌린다. 버티기 중간 목표는 프로필에 쓰지 않는다.
 */
class AssessmentRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val stages: StageRepository,
    private val journeyRules: JourneyRules,
    private val reassessmentJourneys: ReassessmentJourneyRepository? = null,
    private val levelRule: ReassessmentLevelRule = DefaultReassessmentLevelRule(),
    private val nextJourneyRule: NextJourneyRule = NextJourneyRule(),
    // 측정 결과를 저장한 트랜잭션 안에서 012 XP·연속 기록이 이어서 쓴다(012 T021). 판정 확정 때는 측정 결과가 아직 없어 여기서 불러야 한다.
    private val finalizedHooks: Set<RunFinalizedHook> = emptySet(),
    // 늘리기·줄이기 여정 목표를 프로필 최종 목표로 저장할 때 쓴다(002 FR-029). 빠지면 목표 하나로 합치기가 조용히 꺼지므로 필수다.
    private val profiles: ProfileRepository,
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
                val earnsXp = earnsAssessmentXp(db, run)
                if (saved != null) {
                    AssessmentOutcome(runId, saved.type, saved.storedComputation(), saved, earnsXp)
                } else {
                    val type = typeNow(db, userId)
                    AssessmentOutcome(runId, type, compute(run, type), null, earnsXp)
                }
            }
        }

    // 유효 측정 XP는 체감 강도를 저장할 때 적립돼 결과 화면을 그릴 때는 아직 행이 없다. 이 run 행이 있으면 그 값을 보고,
    // 없으면 XpAwardWriter와 같은 하루 1회 규칙으로 적립될지 본다(S15P31E104-588).
    private suspend fun earnsAssessmentXp(
        db: LearnRunDatabase,
        run: RunRecord,
    ): Boolean {
        val userId = run.userId.toString()
        db.xpAwardDao().byRun(userId, run.id.toString())?.let { return it.amount > 0 }
        return !db.xpAwardDao().hasAssessmentAwardOn(userId, run.start.localDate, run.id.toString())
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
                            notifyMeasurementSaved(db, run, measurement)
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
                                return@flatMap saveReassessment(db, userId, run, reservations, measurement) {
                                    journeyUnavailable = true
                                }
                            }
                            // 측정값은 시작 당시 조건으로 계산하되, 첫 여정은 지금 적용 중인 목표로 제안한다.
                            val target = currentTarget(db, userId) ?: ProfileStageTarget.of(plan.axis, plan.goal, plan.targetDistanceMeters)
                            val writer = ProposalWriter(outbox, ids, journeyRules)
                            when (val created = writer.create(userId, measurement, target)) {
                                is DomainResult.Success -> {
                                    val proposal = created.value
                                    writer.save(
                                        db,
                                        userId,
                                        measurement.id,
                                        ReservationPolicy.onNewProposal(reservations, proposal),
                                        measurement,
                                    )
                                    notifyMeasurementSaved(db, run, measurement)
                                    DomainResult.Success(proposal)
                                }

                                is DomainResult.Failure -> {
                                    if (created.error != JOURNEY_UNAVAILABLE) return@flatMap created
                                    db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
                                    outbox.foundation(db, userId, measurement.id, measurements = listOf(measurement))
                                    notifyMeasurementSaved(db, run, measurement)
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
    ): DomainResult<Unit> {
        // 재측정 새 여정은 004가 자기 트랜잭션에서 수준을 다시 판단하고 만든다. 첫 측정 트랜잭션 안에서 부르지 않는다.
        val reassessment =
            when (val found = databases.write { db, userId -> DomainResult.Success(reassessmentStart(db, userId, reservationId)) }) {
                is DomainResult.Failure -> return found
                is DomainResult.Success -> found.value
            }
        if (reassessment != null) return startReassessment(reservationId, journeyGoal, reassessment)
        return startFirst(reservationId, journeyGoal)
    }

    private suspend fun startFirst(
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
                    // 검사에 필요한 값이 없으면 시작하지 않는다. 추천 기록 값으로 대신하면 오래된 목표를 승인할 수 있다.
                    val target = currentTarget(db, userId) ?: return@flatMap validationFailure(ValidationCodes.REQUIRED, "axis")
                    // 같은 측정 결과를 지금 목표로 004에 다시 넣는다. 측정 run은 다시 읽지 않는다(2026-11-09, 003 T139).
                    ProposalWriter(outbox, ids, journeyRules).recommend(measurement, target).flatMap { current ->
                        when {
                            current.fixedValue.axis != reservation.axis || current.storedGoal() != reservation.goal -> {
                                DomainResult.Failure(DomainError.Conflict(ASSESSMENT_PROPOSAL_STALE))
                            }

                            // 여정 목표는 후보나 직접 입력 범위 안의 값만 받는다. 범위 검사는 004 selectJourneyGoal이 한다(FR-024).
                            journeyGoal != null && !accepts(reservation, journeyGoal) -> {
                                validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
                            }

                            // 목표 재검사, 첫 여정 생성, 프로필 최종 목표 저장을 같은 Room 트랜잭션에 묶는다.
                            else -> {
                                startAsRecorded(reservation, journeyGoal).flatMap {
                                    saveJourneyGoalAsProfileGoal(db, userId, reservation.toPreview(journeyRules), journeyGoal)
                                }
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
                // "지금 여정 계속"은 재측정 제안에만 있다. 첫 측정 제안을 닫으면 스테이지 없이 시작할 길이 없어진다.
                val target = reservations.firstOrNull { it.id == reservationId }
                val type =
                    target?.let {
                        db
                            .stageDao()
                            .getMeasurement(it.measurementId.toString())
                            ?.toDomain()
                            ?.type
                    }
                if (target != null && type != MeasurementType.REASSESSMENT) {
                    return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "measurement.type")
                }
                ReservationPolicy.onCancel(reservations, reservationId).map { cancelled ->
                    saveFoundationRows(db, outbox, userId, cancelled.id, listOf(cancelled))
                }
            }
        }

    /**
     * 재측정 결과. 새 여정 제안을 남겼으면 그 제안, 아니면 지금 여정으로 004 수준을 다시 받은 [ReassessmentOutcome.Level]이다.
     * 여정 마지막 단계에서 다음 목표를 기다리는 중이면 수준 대신 [ReassessmentOutcome.AwaitingNextGoal]이다.
     * 첫 측정·무효 측정이거나 아직 저장 전, 수준을 낼 여정이 없으면 null이다.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeReassessmentOutcome(runId: RunId): Flow<ReassessmentOutcome?> =
        databases
            .observeAccount(flowOf(null)) { db, userId ->
                combine(
                    db.stageDao().observeMeasurements(userId.toString()),
                    db.stageDao().observeReservations(userId.toString()),
                    db.stageDao().observeStage(userId.toString()),
                ) { measurements, reservations, _ -> measurements to reservations }
                    .mapLatest { (measurements, reservations) ->
                        val measurement =
                            measurements
                                .firstOrNull { it.runId == runId.toString() }
                                ?.toDomain()
                                ?.takeIf { it.valid && it.type == MeasurementType.REASSESSMENT }
                                ?: return@mapLatest null
                        val proposal = reservations.map { it.toDomain() }.lastOrNull { it.measurementId == measurement.id }
                        if (proposal != null) {
                            return@mapLatest proposal.toRecommendation(journeyRules)?.let { ReassessmentOutcome.ProposeNewJourney(it) }
                        }
                        reassessmentOutcome(db, userId, measurement)?.takeIf { it !is ReassessmentOutcome.ProposeNewJourney }
                    }
            }.distinctUntilChanged()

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

    // 재측정 유효 결과 저장. 1단계 이상이면 측정 결과만, 1단계보다 낮으면 새 여정 제안까지 한 foundation 변경으로 남긴다(FR-019).
    // 004 규칙이 지금 여정과 측정값을 받지 못하면 측정 결과만 남기고 [onUnavailable]을 불러 첫 측정과 같이 "다시 재기"를 안내한다.
    private suspend fun saveReassessment(
        db: LearnRunDatabase,
        userId: Id,
        run: RunRecord,
        reservations: List<LadderReservation>,
        measurement: MeasurementResult,
        onUnavailable: () -> Unit,
    ): DomainResult<LadderReservation?> {
        val judged = judgeReassessment(db, userId, measurement)
        if (judged is Judged.RuleFailed) onUnavailable()
        val recommendation = ((judged as? Judged.Outcome)?.value as? ReassessmentOutcome.ProposeNewJourney)?.recommendation
        if (recommendation == null) {
            db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
            outbox.foundation(db, userId, measurement.id, measurements = listOf(measurement))
            notifyMeasurementSaved(db, run, measurement)
            return DomainResult.Success(null)
        }
        val writer = ProposalWriter(outbox, ids, journeyRules)
        val proposal = writer.reservation(userId, measurement, recommendation)
        writer.save(db, userId, measurement.id, ReservationPolicy.onNewProposal(reservations, proposal), measurement)
        notifyMeasurementSaved(db, run, measurement)
        return DomainResult.Success(proposal)
    }

    // 004 판정 확정은 측정 결과 저장보다 먼저 끝나 그때는 측정 결과 없이 불린다. 결과를 처음 저장한 지금 다시 불러 XP를 남긴다.
    // hook은 같은 run으로 여러 번 불려도 멱등이다(RunFinalizedHook).
    private suspend fun notifyMeasurementSaved(
        db: LearnRunDatabase,
        run: RunRecord,
        measurement: MeasurementResult,
    ) {
        finalizedHooks.forEach { it.onFinalized(db, run, measurement) }
    }

    /** 재측정 판단 결과. 여정이 없는 것(스테이지 1.x 사다리 등)과 004 규칙이 입력을 받지 못한 것을 나눈다. */
    private sealed interface Judged {
        data class Outcome(
            val value: ReassessmentOutcome,
        ) : Judged

        data object NoJourney : Judged

        data object RuleFailed : Judged
    }

    // 지금 스테이지와 여정으로 004 수준 규칙을 돌린다.
    private suspend fun judgeReassessment(
        db: LearnRunDatabase,
        userId: Id,
        measurement: MeasurementResult,
    ): Judged {
        val state = db.stageDao().getStage(userId.toString())?.toDomain() ?: return Judged.NoJourney
        val ladder =
            db
                .stageLadderDao()
                .get(state.ladderId.toString())
                ?.toDomain()
                ?.takeIf { it.isJourney } ?: return Judged.NoJourney
        // 여정 마지막 단계에서 다음 목표를 기다리는 중이면 수준을 판단하지 않는다. 004 다음 목표 정하기가 이 측정을 쓴다.
        if (nextJourneyRule.awaiting(state, ladder)) return Judged.Outcome(ReassessmentOutcome.AwaitingNextGoal(measurement.id))
        return try {
            Judged.Outcome(ReassessmentEvaluator.evaluate(measurement, ladder, state, levelRule))
        } catch (_: JourneyValidationException) {
            Judged.RuleFailed
        } catch (_: JourneyGoalUnreachableException) {
            Judged.RuleFailed
        }
    }

    private suspend fun reassessmentOutcome(
        db: LearnRunDatabase,
        userId: Id,
        measurement: MeasurementResult,
    ): ReassessmentOutcome? = (judgeReassessment(db, userId, measurement) as? Judged.Outcome)?.value

    /** 재측정 제안을 "시작"할 때 쓸 값. 첫 측정 제안이거나 찾지 못하면 null이라 첫 측정 경로가 처리한다. */
    private fun accepts(
        reservation: LadderReservation,
        journeyGoal: Goal,
    ): Boolean = reservation.toPreview(journeyRules)?.let { journeyRules.acceptsJourneyGoal(it, journeyGoal) } == true

    private class ReassessmentStart(
        val preview: JourneyPreview?,
    )

    private suspend fun reassessmentStart(
        db: LearnRunDatabase,
        userId: Id,
        reservationId: Id,
    ): ReassessmentStart? {
        val reservation =
            db
                .stageDao()
                .getReservation(reservationId.toString())
                ?.toDomain()
                ?.takeIf { it.userId == userId } ?: return null
        val measurement =
            db
                .stageDao()
                .getMeasurement(reservation.measurementId.toString())
                ?.toDomain()
                ?.takeIf { it.type == MeasurementType.REASSESSMENT } ?: return null
        return ReassessmentStart(preview = reservation.toPreview(journeyRules))
    }

    // 004가 수준을 다시 판단해 여전히 1단계보다 낮고 보여 준 제안과 같을 때만 새 여정을 만든다. 아니면 004 Validation을 그대로 돌려준다.
    private suspend fun startReassessment(
        reservationId: Id,
        journeyGoal: Goal?,
        start: ReassessmentStart,
    ): DomainResult<Unit> {
        val journeys = reassessmentJourneys ?: return DomainResult.Failure(DomainError.Unavailable())
        // 여정 목표는 후보나 직접 입력 범위 안의 값만 받는다. 범위 검사는 004 selectJourneyGoal이 한다(FR-024).
        if (journeyGoal != null &&
            start.preview?.let { journeyRules.acceptsJourneyGoal(it, journeyGoal) } != true
        ) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
        }
        // 새 여정 생성과 프로필 최종 목표 저장을 한 트랜잭션에 묶는다. 004 저장소도 같은 계정 DB 트랜잭션에 들어온다.
        return databases.write { db, userId ->
            db.transact {
                journeys.acceptReassessmentJourney(reservationId, journeyGoal).flatMap {
                    saveJourneyGoalAsProfileGoal(db, userId, start.preview, journeyGoal)
                }
            }
        }
    }

    /**
     * 늘리기·줄이기 여정의 확정 목표를 프로필 최종 목표로 저장한다(목표 하나로 합치기, 002 FR-029, 003 FR-024).
     * 시간 고정은 `goal.distanceMeters`, 거리 고정은 `goal.targetTimeMs`를 바꾸고 고정값은 그대로 둔다. 예전 기록 줄이기(RECORD)
     * 프로필은 거리 고정으로 저장한다(002 FR-005). 버티기나 여정을 다시 풀 수 없는 예전 제안, 이미 같은 값이면 쓰지 않는다.
     * 프로필 저장은 002 [ProfileRepository.patch]라 PATCH outbox로 서버에 보낸다. 바깥 트랜잭션 안에서 부른다.
     */
    private suspend fun saveJourneyGoalAsProfileGoal(
        db: LearnRunDatabase,
        userId: Id,
        preview: JourneyPreview?,
        journeyGoal: Goal?,
    ): DomainResult<Unit> {
        if (preview == null || preview.kind == JourneyKind.HOLD) return DomainResult.Success(Unit)
        val confirmed =
            try {
                journeyRules.selectJourneyGoal(preview, journeyGoal).journeyGoal
            } catch (_: JourneyValidationException) {
                return validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
            } catch (_: JourneyGoalUnreachableException) {
                return validationFailure(ValidationCodes.NOT_ALLOWED, "journeyGoal")
            }
        val patch =
            if (preview.axis == Axis.DURATION) {
                val fixed = preview.fixedDurationMs ?: return DomainResult.Success(Unit)
                GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(durationMs = fixed, distanceMeters = confirmed.distanceMeters))
            } else {
                val fixed = preview.targetDistanceMeters ?: return DomainResult.Success(Unit)
                GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput(distanceMeters = fixed, targetTimeMs = confirmed.targetTimeMs))
            }
        val current = db.userProfileDao().get(userId.toString())?.toDomain()
        val newGoal = (patch.goal as? Patch.Set)?.value
        if (current != null &&
            current.axis == (patch.axis as? Patch.Set)?.value &&
            current.goal == newGoal &&
            current.targetDistanceMeters == null
        ) {
            return DomainResult.Success(Unit)
        }
        return profiles.patch(patch).map { }
    }

    private suspend fun startAsRecorded(
        reservation: LadderReservation,
        journeyGoal: Goal?,
    ): DomainResult<Unit> = stages.selectLadder(reservation.id, LadderChoice.DEFAULT, journeyGoal).map { }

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
