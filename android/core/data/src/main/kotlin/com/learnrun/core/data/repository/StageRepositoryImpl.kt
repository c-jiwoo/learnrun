package com.learnrun.core.data.repository

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.JudgementColumns
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.stage.recomputeJudgement
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.validateJudgementDecision
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Room 스테이지 저장소(T050·T051). 저장·관찰과 트랜잭션만 맡고 사다리·판정 규칙은 [ruleEngine](004)에 맡긴다.
 * 004 구현 전에는 [ruleEngine]이 없을 수 있다. 그때 첫 측정 선택은 Unavailable이다.
 */
class StageRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val clock: Clock,
    private val ruleEngine: StageRuleEngine?,
    private val idGenerator: IdGenerator = RandomIdGenerator,
    private val consents: ConsentRepository? = null,
) : StageRepository {
    override fun observe(): Flow<StageState?> =
        databases
            .observeAccount(flowOf(null)) { db, userId ->
                db.stageDao().observeStage(userId.toString()).map { it?.toDomain() }
            }.distinctUntilChanged()

    override fun observeReservations(): Flow<List<LadderReservation>> =
        databases
            .observeAccount(flowOf(emptyList())) { db, userId ->
                db.stageDao().observeReservations(userId.toString()).map { rows -> rows.map { it.toDomain() } }
            }.distinctUntilChanged()

    override suspend fun saveAssessment(result: MeasurementResult): DomainResult<Unit> =
        databases.write { db, userId ->
            result.validate().flatMap { valid ->
                db.transact {
                    val existing = db.stageDao().getMeasurementByRun(valid.runId.toString())?.toDomain()
                    when {
                        // 같은 run의 측정 결과는 하나뿐이다(data-model 9절). 같은 값 재저장은 성공으로 본다.
                        existing == valid -> {
                            DomainResult.Success(Unit)
                        }

                        existing != null -> {
                            DomainResult.Failure(DomainError.Conflict(ASSESSMENT_ALREADY_SAVED))
                        }

                        else -> {
                            db.stageDao().upsertMeasurements(listOf(valid.toEntity()))
                            outbox.foundation(db, userId, valid.id, measurements = listOf(valid))
                            DomainResult.Success(Unit)
                        }
                    }
                }
            }
        }

    override suspend fun selectLadder(
        reservationId: Id,
        choice: LadderChoice,
    ): DomainResult<StageState?> =
        databases.write { db, userId ->
            db.transact {
                val reservation =
                    db
                        .stageDao()
                        .getReservation(reservationId.toString())
                        ?.toDomain()
                        ?.takeIf { it.userId == userId }
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
                if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) {
                    return@transact validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
                }
                val current = db.stageDao().getStage(userId.toString())?.toDomain()
                if (reservation.boundary == ReservationBoundary.NEXT_STAGE_RUN) {
                    return@transact reselect(reservation, choice, current).flatMap { selected ->
                        db.stageDao().upsertReservations(listOf(selected.toEntity()))
                        outbox.foundation(db, userId, selected.id, ladderReservations = listOf(selected))
                        DomainResult.Success(null)
                    }
                }
                if (choice == LadderChoice.KEEP) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "choice")
                val frequency =
                    db
                        .userProfileDao()
                        .get(userId.toString())
                        ?.toDomain()
                        ?.weeklyFrequency
                        ?: return@transact validationFailure(ValidationCodes.REQUIRED, "weeklyFrequency")
                if (frequency !in UserProfile.WEEKLY_FREQUENCY) {
                    return@transact validationFailure(ValidationCodes.OUT_OF_RANGE, "weeklyFrequency")
                }
                firstSelection(userId, reservation, choice, frequency).flatMap { (state, applied, initial) ->
                    // 사다리·첫 guide·예약 APPLIED·StageState·outbox를 한 트랜잭션에 저장한다.
                    db.stageDao().upsertReservations(listOf(applied.toEntity()))
                    db.stageDao().upsertStage(state.toEntity())
                    db.stageLadderDao().insert(initial.ladder.toEntity())
                    db.weeklyRunGuideDao().merge(initial.firstGuide.toEntity())
                    outbox.foundation(db, userId, state.ladderId, stage = state, ladderReservations = listOf(applied))
                    DomainResult.Success(state)
                }
            }
        }

    override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> {
        return databases.write { db, userId ->
            db.transact {
                val kind =
                    when (request.kind) {
                        RunKind.MAINTENANCE -> RunSlotKind.MAINTENANCE
                        RunKind.CHALLENGE -> RunSlotKind.CHALLENGE
                        RunKind.INTERVAL -> RunSlotKind.INTERVAL
                        RunKind.ASSESSMENT -> null
                    }
                val explicitSelection = request.selection
                if (explicitSelection != null && explicitSelection.kind != kind) {
                    return@transact validationFailure("SELECTION_STALE")
                }
                val now = clock.now()
                val zone = clock.zoneId()
                val evaluationClock =
                    object : Clock {
                        override fun now() = now

                        override fun zoneId() = zone
                    }
                val startedAt = request.startedAt ?: now
                val date = RunCalendar.localDateOf(startedAt, zone)
                // 명시적 선택이 없는 기존 007 출발은 전달받은 시작 조건을 보존한다.
                if (request.kind == RunKind.INTERVAL && explicitSelection == null) {
                    val supplied = request.startSnapshot ?: return@transact validationFailure(ValidationCodes.REQUIRED, "startSnapshot")
                    return@transact supplied
                        .copy(
                            zoneId = zone,
                            localDate = date,
                            belongingWeek = RunCalendar.belongingWeekOf(date),
                            autoPause = request.autoPause,
                        ).validate()
                }
                val profile = db.userProfileDao().get(userId.toString())?.toDomain()
                val base =
                    request.startSnapshot ?: run {
                        val input = profile ?: return@transact validationFailure("STAGE_NOT_READY")
                        val axis = input.axis ?: return@transact validationFailure("STAGE_NOT_READY")
                        val consent = consents?.snapshotAtStart() ?: return@transact DomainResult.Failure(DomainError.Unavailable())
                        RunStartSnapshot(
                            runId = request.runId ?: idGenerator.newId(),
                            axis = axis,
                            targetDistanceMeters = if (axis == Axis.RECORD) input.targetDistanceMeters else null,
                            ladderId = null,
                            currentStageNumber = null,
                            selectedStageNumber = null,
                            challengeStageNumber = null,
                            challengeGoal = null,
                            targetPace = null,
                            zoneId = zone,
                            localDate = date,
                            belongingWeek = RunCalendar.belongingWeekOf(date),
                            weightKg = input.currentWeightKg ?: RunStartSnapshot.DEFAULT_WEIGHT_KG,
                            weightSource = if (input.currentWeightKg == null) WeightSource.DEFAULT else WeightSource.PROFILE,
                            aiConsentId = consent.aiConsentId,
                            trainingConsentId = consent.trainingConsentId,
                            autoPause = request.autoPause,
                        )
                    }
                val snapshot =
                    base.copy(
                        zoneId = zone,
                        localDate = date,
                        belongingWeek = RunCalendar.belongingWeekOf(date),
                        autoPause = request.autoPause,
                        preparedGoalSnapshot = null,
                    )
                // 측정은 스테이지·선택·예약에 의존하지 않으며 주간 평가로 교체를 적용하지 않는다.
                if (request.kind == RunKind.ASSESSMENT) {
                    return@transact snapshot
                        .copy(
                            ladderId = null,
                            currentStageNumber = null,
                            selectedStageNumber = null,
                            challengeStageNumber = null,
                            challengeGoal = null,
                            targetPace = null,
                        ).validate()
                }
                val engine = ruleEngine ?: return@transact validationFailure("STAGE_NOT_READY")
                val input = profile ?: return@transact validationFailure("STAGE_NOT_READY")
                val frequency =
                    input.weeklyFrequency?.takeIf { it in UserProfile.WEEKLY_FREQUENCY }
                        ?: return@transact validationFailure("STAGE_NOT_READY")
                val dao = db.stageDao()
                val state =
                    dao.getStage(userId.toString())?.toDomain()
                        ?: return@transact validationFailure("STAGE_NOT_READY")
                val reservations = dao.listReservations(userId.toString()).map { it.toDomain() }
                val week = WeekCalendar.weekOf(now, zone)
                val guide = db.weeklyRunGuideDao().get(userId.toString(), week)?.toDomain()
                val cursor = db.stageRuleCursorDao().get(userId.toString())
                val decision =
                    engine.prepare(
                        state,
                        reservations,
                        evaluationClock,
                        WeeklyPreparationContext(
                            weeklyFrequency = frequency,
                            guide = guide,
                            cursor = cursor?.let { StageRuleCursor(userId, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId) },
                        ),
                    )
                decision.weeklyGuide?.takeIf { it != guide }?.let { db.weeklyRunGuideDao().merge(it.toEntity()) }
                decision.cursor?.let {
                    val updated = StageRuleCursorEntity(userId.toString(), it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId)
                    if (updated != cursor) db.stageRuleCursorDao().upsert(updated)
                }
                val changed = decision.reservations.filter { it !in reservations }
                decision.stageState?.takeIf { it != state }?.let { dao.upsertStage(it.toEntity()) }
                dao.upsertReservations(changed.map { it.toEntity() })
                decision.replacement?.let { dao.insertHistory(listOf(it.toEntity())) }
                if (decision.stageState != state || changed.isNotEmpty() || decision.replacement != null) {
                    outbox.foundation(
                        db,
                        userId,
                        decision.stageState?.ladderId ?: userId,
                        stage = decision.stageState?.takeIf { it != state },
                        ladderReservations = changed,
                        ladderHistory = listOfNotNull(decision.replacement),
                    )
                }
                val prepared = decision.stageState ?: return@transact validationFailure("STAGE_NOT_READY")
                val ladder =
                    db.stageLadderDao().get(prepared.ladderId.toString())?.toDomain()
                        ?: return@transact validationFailure("STAGE_NOT_READY")
                val selection = explicitSelection ?: RunSelection(requireNotNull(kind))
                val lower = selection.stage as? StageSelection.Lower
                if (kind != RunSlotKind.CHALLENGE && lower != null &&
                    (lower.stageNumber < prepared.firstStageNumber || lower.stageNumber >= prepared.currentStageNumber)
                ) {
                    return@transact validationFailure("SELECTION_STALE")
                }
                SelectionPolicy().resolve(prepared, ladder, selection, input).flatMap { target ->
                    snapshot
                        .copy(
                            axis = target.axis,
                            targetDistanceMeters = target.targetDistanceMeters,
                            ladderId = target.ladderId,
                            currentStageNumber = target.currentStageNumber,
                            selectedStageNumber = target.selectedStageNumber,
                            challengeStageNumber = target.challengeStageNumber,
                            challengeGoal = target.challengeGoal,
                            targetPace = target.paceRange,
                            preparedGoalSnapshot =
                                GoalSnapshot(
                                    kind = GoalSnapshotKind.STAGE,
                                    goal = target.goal,
                                    ladderId = target.ladderId,
                                    stageNumber = target.challengeStageNumber ?: target.selectedStageNumber,
                                    assessmentConfiguration = null,
                                    safetyLimitMs = null,
                                ),
                        ).validate()
                }
            }
        }
    }

    override suspend fun finalizeJudgement(
        runId: RunId,
        result: StageDecision,
    ): DomainResult<Unit> =
        databases.write { db, userId ->
            db.transact {
                val stored =
                    db.runDao().getAggregate(runId.toString())
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(RunRepositoryImpl.RUN_NOT_FOUND))
                val run = stored.toDomain()
                if (run.userId != userId) return@transact validationFailure(ValidationCodes.MISMATCH, "userId")
                // runId 기준으로 한 번만 저장한다. 이미 최종 상태면 아무것도 하지 않는다.
                if (run.judgement.status != JudgementStatus.PENDING) return@transact DomainResult.Success(Unit)
                if (run.endedAt == null || (run.kind == RunKind.CHALLENGE && run.report == null)) {
                    return@transact DomainResult.Success(Unit)
                }
                // Room 트랜잭션이 중복 호출과 서로 다른 run의 승급·인정 반영을 직렬화한다.
                // 엔진이 없는 기존 fixture만 전달받은 결과를 사용한다.
                val evaluated = ruleEngine?.let { db.recomputeJudgement(userId, run, it, clock) } ?: DomainResult.Success(result)
                evaluated.flatMap { decision ->
                    if (decision.judgement.status == JudgementStatus.PENDING) return@flatMap DomainResult.Success(Unit)
                    db.validateJudgementDecision(userId, run, decision, allowLegacyJudgementOnly = ruleEngine == null).flatMap {
                        run.copy(judgement = decision.judgement, syncState = SyncState.PENDING).validate().map { updated ->
                            val sync = stored.run.sync.bump(RunSection.JUDGEMENT)
                            // 판정 열만 교체한다. 시작·tracking·report 원본과 모든 하위 표는 그대로 둔다.
                            db.runDao().upsertRun(
                                stored.run.copy(
                                    judgement =
                                        JudgementColumns(
                                            decision.judgement.status,
                                            decision.judgement.finalizedAt,
                                            decision.judgement.promotionApplied,
                                            decision.judgement.stageRunRecognized,
                                        ),
                                    syncState = SyncState.PENDING,
                                    sync = sync,
                                ),
                            )
                            outbox.run(db, updated, RunSection.JUDGEMENT, sync.localRevision(RunSection.JUDGEMENT))
                            decision.weeklyGuide?.let { db.weeklyRunGuideDao().merge(it.toEntity()) }
                            decision.stageState?.let { state ->
                                db.stageDao().upsertStage(state.toEntity())
                                outbox.foundation(db, userId, state.ladderId, stage = state)
                            }
                            Unit
                        }
                    }
                }
            }
        }

    /** 재측정 선택은 예약 상태만 바꾸고 StageState는 그대로 둔다(data-model 10절). */
    private fun reselect(
        reservation: LadderReservation,
        choice: LadderChoice,
        current: StageState?,
    ): DomainResult<LadderReservation> {
        val keep = choice == LadderChoice.KEEP
        // KEEP은 현재 목표를 복사한다. 쉬운 목표 계산은 004 몫이라 그 전에는 추천 목표를 그대로 둔다.
        val selectedGoal = if (keep) current?.maintenanceGoal ?: reservation.recommendedFirstGoal else reservation.recommendedFirstGoal
        return reservation
            .copy(
                choice = choice,
                selectedFirstGoal = selectedGoal,
                selectedAt = clock.now(),
                status = if (keep) LadderReservationStatus.KEPT else LadderReservationStatus.RESERVED,
            ).validate()
    }

    private fun firstSelection(
        userId: Id,
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
    ): DomainResult<Triple<StageState, LadderReservation, InitialLadder>> {
        if (choice == LadderChoice.KEEP) return validationFailure(ValidationCodes.NOT_ALLOWED, "choice")
        val engine = ruleEngine ?: return DomainResult.Failure(DomainError.Unavailable())
        val ladder = engine.createInitialLadder(reservation, choice, weeklyFrequency, clock)
        val now = ladder.ladder.appliedAt
        val week = ladder.firstGuide.weekStart
        val state =
            StageState(
                userId = userId,
                currentStageNumber = ladder.firstStageNumber,
                reachedAt = now,
                axis = reservation.axis,
                maintenanceGoal = ladder.firstStageGoal,
                challengeGoal = ladder.challengeGoal,
                targetPace = ladder.targetPace,
                ladderId = ladder.ladderId,
                firstStageNumber = ladder.firstStageNumber,
                firstStageGoal = ladder.firstStageGoal,
                assessmentId = reservation.measurementId,
                weeklyCompletedRuns = 0,
                belongingWeek = week,
            )
        val applied =
            reservation.copy(
                choice = choice,
                selectedFirstGoal = ladder.firstStageGoal,
                selectedAt = now,
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = ladder.ladderId,
                startStageNumber = ladder.firstStageNumber,
                appliedAt = now,
                appliedWeek = week,
            )
        return state.validate().flatMap { validState -> applied.validate().map { Triple(validState, it, ladder) } }
    }

    companion object {
        const val ASSESSMENT_ALREADY_SAVED = "ASSESSMENT_ALREADY_SAVED"
        const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
    }
}
