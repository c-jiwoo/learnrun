package com.learnrun.core.data.repository

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.JudgementColumns
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.stage.StagePreparation
import com.learnrun.core.data.stage.recomputeJudgement
import com.learnrun.core.data.stage.remote.StageOutbox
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
import com.learnrun.core.domain.model.Goal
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
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import com.learnrun.core.domain.stage.NextJourneyRule
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReassessmentJourneyRepository
import com.learnrun.core.domain.stage.ReassessmentJourneyRule
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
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
    // 판정 확정·측정 저장과 같은 트랜잭션에서 이어 쓰는 다른 spec(012 XP 등)의 자리.
    private val finalizedHooks: Set<RunFinalizedHook> = emptySet(),
    private val stageOutbox: StageOutbox? = null,
    // 다음 목표 정하기에서 바뀐 축·목표를 저장하는 002 프로필 저장소. 같은 Room 트랜잭션 안에서 부른다.
    private val profiles: ProfileRepository? = null,
    private val nextJourneyRule: NextJourneyRule = NextJourneyRule(),
    private val reassessmentJourneyRule: ReassessmentJourneyRule = ReassessmentJourneyRule(),
) : StageRepository,
    NextJourneyRepository,
    ReassessmentJourneyRepository {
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
                            db.runDao().getAggregate(valid.runId.toString())?.toDomain()?.let { run ->
                                finalizedHooks.forEach { it.onFinalized(db, run, valid) }
                            }
                            DomainResult.Success(Unit)
                        }
                    }
                }
            }
        }

    override suspend fun selectLadder(
        reservationId: Id,
        choice: LadderChoice,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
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
                // 1.6.0부터 재측정 예약을 RESERVED·KEPT로 바꾸지 않는다. 재측정 결과의 새 여정은 004가 따로 만든다(data-model 10절).
                if (reservation.boundary != ReservationBoundary.INITIAL_SELECTION) {
                    return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "boundary")
                }
                if (choice != LadderChoice.DEFAULT) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "choice")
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
                firstSelection(userId, reservation, choice, frequency, journeyGoal, longestContinuous).flatMap { selection ->
                    val initial = selection.initial
                    // 사다리·여정·첫 guide·예약 APPLIED·StageState·outbox를 한 트랜잭션에 저장한다.
                    db.stageLadderDao().insert(initial.ladder.toEntity())
                    initial.journey?.let { db.journeyDao().upsertJourneys(listOf(it.toEntity())) }
                    db.stageDao().upsertReservations(listOf(selection.applied.toEntity()))
                    db.stageDao().upsertStage(selection.state.toEntity())
                    db.weeklyRunGuideDao().merge(initial.firstGuide.toEntity())
                    stageOutbox?.ladder(db, userId, initial.ladder)
                    stageOutbox?.guide(db, userId, initial.firstGuide.weekStart)
                    outbox.foundation(
                        db,
                        userId,
                        selection.state.ladderId,
                        stage = selection.state,
                        ladderReservations = listOf(selection.applied),
                        journeys = listOfNotNull(initial.journey),
                    )
                    DomainResult.Success(selection.state)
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
                        RunKind.ASSESSMENT -> null
                    }
                val explicitSelection = request.selection
                if (kind != null && explicitSelection != null && explicitSelection.kind != kind) {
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
                val profile = db.userProfileDao().get(userId.toString())?.toDomain()
                val base =
                    request.startSnapshot ?: run {
                        val input = profile ?: return@transact validationFailure("STAGE_NOT_READY")
                        // 체중 줄이기 프로필은 목표 없는 이어 달리는 시간으로 시작한다(ProfileStageTarget).
                        val target = ProfileStageTarget.of(input) ?: return@transact validationFailure("STAGE_NOT_READY")
                        val axis = target.axis
                        val consent = consents?.snapshotAtStart() ?: return@transact DomainResult.Failure(DomainError.Unavailable())
                        RunStartSnapshot(
                            runId = request.runId ?: idGenerator.newId(),
                            axis = axis,
                            targetDistanceMeters = if (axis == Axis.RECORD) target.targetDistanceMeters else null,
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
                        )
                    }
                val snapshot =
                    base.copy(
                        zoneId = zone,
                        localDate = date,
                        belongingWeek = RunCalendar.belongingWeekOf(date),
                        preparedGoalSnapshot = null,
                    )
                // 측정은 스테이지·선택·예약에 의존하지 않으며 주간 평가나 목표 변경 여정을 적용하지 않는다.
                if (request.kind == RunKind.ASSESSMENT) {
                    return@transact snapshot
                        .copy(
                            journeyId = null,
                            journeyKind = null,
                            stageRuleVersion = null,
                            ladderId = null,
                            currentStageNumber = null,
                            selectedStageNumber = null,
                            challengeStageNumber = null,
                            challengeGoal = null,
                            targetPace = null,
                        ).validate()
                }
                val engine = ruleEngine ?: return@transact validationFailure("STAGE_NOT_READY")
                val preparation =
                    when (
                        val result =
                            StagePreparation(
                                db,
                                outbox,
                                engine,
                                evaluationClock,
                                stageOutbox,
                            ).prepare(userId)
                    ) {
                        is DomainResult.Failure -> return@transact result
                        is DomainResult.Success -> result.value
                    }
                val prepared = preparation.state
                val ladder = preparation.ladder
                val selection = explicitSelection ?: RunSelection(requireNotNull(kind))
                val lower = selection.stage as? StageSelection.Lower
                if (kind != RunSlotKind.CHALLENGE && lower != null &&
                    (lower.stageNumber < prepared.firstStageNumber || lower.stageNumber >= prepared.currentStageNumber)
                ) {
                    return@transact validationFailure("SELECTION_STALE")
                }
                SelectionPolicy().resolve(prepared, ladder, selection, preparation.profile).flatMap { target ->
                    snapshot
                        .copy(
                            axis = target.axis,
                            targetDistanceMeters = target.targetDistanceMeters,
                            ladderId = target.ladderId,
                            // 001 1.6.0 RunStart 여정. 목표 변경 여정을 적용한 뒤의 현재 여정이다(stage-1.x 상태면 둘 다 null).
                            journeyId = prepared.journeyId,
                            journeyKind = prepared.journeyKind,
                            stageRuleVersion = if (prepared.journeyId != null) ladder.ruleVersion else snapshot.stageRuleVersion,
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
                    db.validateJudgementDecision(userId, run, decision, allowLegacyJudgementOnly = ruleEngine == null).map {
                        // 004가 쓰는 판정만 검증한다. 옛 tracking·report는 수정하거나 다시 검증하지 않는다.
                        val updated = run.copy(judgement = decision.judgement, syncState = SyncState.PENDING)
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
                        decision.weeklyGuide?.let {
                            db.weeklyRunGuideDao().merge(it.toEntity())
                            stageOutbox?.guide(db, userId, it.weekStart)
                        }
                        decision.stageState?.let { state ->
                            db.stageDao().upsertStage(state.toEntity())
                            outbox.foundation(db, userId, state.ladderId, stage = state)
                        }
                        if (finalizedHooks.isNotEmpty()) {
                            val measurement =
                                if (run.kind ==
                                    RunKind.ASSESSMENT
                                ) {
                                    db.stageDao().getMeasurementByRun(run.id.toString())?.toDomain()
                                } else {
                                    null
                                }
                            finalizedHooks.forEach { it.onFinalized(db, updated, measurement) }
                        }
                        Unit
                    }
                }
            }
        }

    override suspend fun defaultNextGoal(): DomainResult<NextGoalInput> =
        databases.write { db, userId ->
            awaitingNextGoal(db, userId).map { nextJourneyRule.defaultInput(it.ladder, it.profile) }
        }

    override suspend fun previewNextJourney(input: NextGoalInput): DomainResult<JourneyPreview> =
        databases.write { db, userId ->
            awaitingNextGoal(db, userId).flatMap { awaiting ->
                nextJourneyBasis(db, userId, awaiting, input).flatMap { basis ->
                    journeyRule { nextJourneyRule.preview(awaiting.ladder, basis, input) }
                }
            }
        }

    override suspend fun startNextJourney(
        input: NextGoalInput,
        journeyGoal: Goal?,
    ): DomainResult<Unit> =
        databases.write { db, userId ->
            db.transact {
                val awaiting =
                    when (val result = awaitingNextGoal(db, userId)) {
                        is DomainResult.Failure -> return@transact result
                        is DomainResult.Success -> result.value
                    }
                val basis =
                    when (val result = nextJourneyBasis(db, userId, awaiting, input)) {
                        is DomainResult.Failure -> return@transact result
                        is DomainResult.Success -> result.value
                    }
                val start =
                    when (
                        val result =
                            journeyRule {
                                nextJourneyRule.start(
                                    awaiting.state,
                                    awaiting.ladder,
                                    awaiting.journey,
                                    basis,
                                    input,
                                    journeyGoal,
                                    awaiting.profile,
                                    clock,
                                )
                            }
                    ) {
                        is DomainResult.Failure -> return@transact result
                        is DomainResult.Success -> result.value
                    }
                val previous = awaiting.journey
                if (start.ending != null && (previous == null || previous.endedAt != null)) {
                    return@transact validationFailure("STAGE_PREPARATION_MISSING_JOURNEY")
                }
                if (db.stageLadderDao().get(start.ladder.id.toString()) != null) {
                    return@transact validationFailure("STAGE_LADDER_CONFLICT")
                }
                val ended = start.ending?.let { checkNotNull(previous).copy(endedAt = it.endedAt, endReason = it.reason) }
                val journeys = listOfNotNull(ended, start.journey)
                // Failure 반환 전에 모든 쓰기 후보를 검증한다.
                (listOf(start.state.validate(), start.ladder.validate(), start.history.validate()) + journeys.map { it.validate() })
                    .filterIsInstance<DomainResult.Failure>()
                    .firstOrNull()
                    ?.let { return@transact it }
                // 바뀐 축·고정값·최종 목표는 002 프로필 저장소로 같은 트랜잭션에 저장한다. 실패하면 모두 되돌린다.
                start.profileGoal?.let { goal ->
                    val repository = profiles ?: return@transact DomainResult.Failure(DomainError.Unavailable())
                    val saved =
                        repository.patch(
                            ProfilePatch(
                                axis = Patch.Set(goal.axis),
                                goal = Patch.Set(goal.goal),
                                targetDistanceMeters = Patch.Set(null),
                            ),
                        )
                    if (saved is DomainResult.Failure) return@transact saved
                }
                db.stageLadderDao().insert(start.ladder.toEntity())
                stageOutbox?.ladder(db, userId, start.ladder)
                db.journeyDao().upsertJourneys(journeys.map { it.toEntity() })
                db.stageDao().insertHistory(listOf(start.history.toEntity()))
                db.stageDao().upsertStage(start.state.toEntity())
                outbox.foundation(
                    db,
                    userId,
                    start.state.ladderId,
                    stage = start.state,
                    ladderHistory = listOf(start.history),
                    journeys = journeys,
                )
                DomainResult.Success(Unit)
            }
        }

    override suspend fun acceptReassessmentJourney(
        reservationId: Id,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): DomainResult<StageState> =
        databases.write { db, userId ->
            db.transact {
                val owner = userId.toString()
                val reservation =
                    db
                        .stageDao()
                        .getReservation(reservationId.toString())
                        ?.toDomain()
                        ?.takeIf { it.userId == userId }
                        ?: return@transact DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
                val measurement =
                    db
                        .stageDao()
                        .getMeasurement(reservation.measurementId.toString())
                        ?.toDomain()
                        ?.takeIf { it.userId == userId }
                        ?: return@transact validationFailure(ValidationCodes.REQUIRED, "measurementId")
                val state = db.stageDao().getStage(owner)?.toDomain() ?: return@transact validationFailure("STAGE_NOT_READY")
                val ladder =
                    db.stageLadderDao().get(state.ladderId.toString())?.toDomain()
                        ?: return@transact validationFailure("STAGE_NOT_READY")
                val start =
                    when (
                        val result =
                            journeyRule {
                                reassessmentJourneyRule.accept(
                                    state,
                                    ladder,
                                    reservation,
                                    measurement,
                                    journeyGoal,
                                    longestContinuous,
                                    clock,
                                )
                            }
                    ) {
                        is DomainResult.Failure -> return@transact result
                        is DomainResult.Success -> result.value
                    }
                val previous = state.journeyId?.let { db.journeyDao().getJourney(it.toString())?.toDomain() }
                if (start.ending != null && (previous == null || previous.endedAt != null)) {
                    return@transact validationFailure("STAGE_PREPARATION_MISSING_JOURNEY")
                }
                if (db.stageLadderDao().get(start.ladder.id.toString()) != null) {
                    return@transact validationFailure("STAGE_LADDER_CONFLICT")
                }
                val ended = start.ending?.let { checkNotNull(previous).copy(endedAt = it.endedAt, endReason = it.reason) }
                val journeys = listOfNotNull(ended, start.journey)
                (
                    listOf(start.state.validate(), start.ladder.validate(), start.history.validate(), start.reservation.validate()) +
                        journeys.map { it.validate() }
                ).filterIsInstance<DomainResult.Failure>()
                    .firstOrNull()
                    ?.let { return@transact it }
                // 예약 APPLIED, 여정, Journey 종료·생성, 이력, StageState를 한 트랜잭션에 저장한다(T159).
                db.stageLadderDao().insert(start.ladder.toEntity())
                stageOutbox?.ladder(db, userId, start.ladder)
                db.journeyDao().upsertJourneys(journeys.map { it.toEntity() })
                db.stageDao().upsertReservations(listOf(start.reservation.toEntity()))
                db.stageDao().insertHistory(listOf(start.history.toEntity()))
                db.stageDao().upsertStage(start.state.toEntity())
                outbox.foundation(
                    db,
                    userId,
                    start.state.ladderId,
                    stage = start.state,
                    ladderReservations = listOf(start.reservation),
                    ladderHistory = listOf(start.history),
                    journeys = journeys,
                )
                DomainResult.Success(start.state)
            }
        }

    private class AwaitingNextGoal(
        val state: StageState,
        val ladder: StageLadder,
        val profile: UserProfile,
        val journey: Journey?,
    )

    /** 다음 목표 대기(지금 여정의 마지막 단계)인 계정 값. 아니면 `Validation(NOT_AWAITING_NEXT_GOAL)`이다(FR-039). */
    private suspend fun awaitingNextGoal(
        db: LearnRunDatabase,
        userId: Id,
    ): DomainResult<AwaitingNextGoal> {
        val owner = userId.toString()
        val state = db.stageDao().getStage(owner)?.toDomain() ?: return validationFailure("STAGE_NOT_READY")
        val ladder = db.stageLadderDao().get(state.ladderId.toString())?.toDomain() ?: return validationFailure("STAGE_NOT_READY")
        val profile = db.userProfileDao().get(owner)?.toDomain() ?: return validationFailure("STAGE_NOT_READY")
        if (state.userId != userId || ladder.userId != userId) return validationFailure(ValidationCodes.MISMATCH, "userId")
        if (!nextJourneyRule.awaiting(state, ladder)) return validationFailure(NOT_AWAITING_NEXT_GOAL)
        val journey = state.journeyId?.let { db.journeyDao().getJourney(it.toString())?.toDomain() }
        return DomainResult.Success(AwaitingNextGoal(state, ladder, profile, journey))
    }

    /**
     * 다음 여정 근거(research §9). 지금 여정 마지막 단계를 깬 도전이고, 입력에 측정이 있으면(긴 휴식 뒤 다시 잼) 그 측정이다.
     * 깬 도전이 없으면(단계가 하나인 여정) 지금 적용 측정을 쓴다.
     */
    private suspend fun nextJourneyBasis(
        db: LearnRunDatabase,
        userId: Id,
        awaiting: AwaitingNextGoal,
        input: NextGoalInput,
    ): DomainResult<NextJourneyRule.Basis> {
        val owner = userId.toString()
        val cleared =
            db
                .runDao()
                .clearedStage(owner, awaiting.ladder.id.toString(), awaiting.ladder.maxStageNumber)
                ?.toDomain()
                ?.takeIf { it.userId == userId }
        val measurementId = input.measurementId ?: awaiting.state.assessmentId.takeIf { cleared == null }
        val measurement =
            measurementId?.let { id ->
                db.stageDao().getMeasurement(id.toString())?.toDomain()?.takeIf {
                    it.userId == userId && it.valid && it.validate() is DomainResult.Success && !it.measuredAt.isAfter(clock.now())
                } ?: return validationFailure(ValidationCodes.NOT_ALLOWED, "measurementId")
            }
        val measurementRun = measurement?.let { db.runDao().getAggregate(it.runId.toString())?.toDomain() }?.takeIf { it.userId == userId }
        return DomainResult.Success(NextJourneyRule.Basis(cleared, measurement, measurementRun))
    }

    private inline fun <T> journeyRule(block: () -> T): DomainResult<T> =
        try {
            DomainResult.Success(block())
        } catch (failure: JourneyValidationException) {
            DomainResult.Failure(failure.error)
        }

    private class FirstSelection(
        val state: StageState,
        val applied: LadderReservation,
        val initial: InitialLadder,
    )

    private fun firstSelection(
        userId: Id,
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): DomainResult<FirstSelection> {
        val engine = ruleEngine ?: return DomainResult.Failure(DomainError.Unavailable())
        val ladder = engine.createInitialLadder(reservation, choice, weeklyFrequency, clock, journeyGoal, longestContinuous)
        val journey = ladder.journey
        if (journey != null) {
            val checked = journey.validate().flatMap { it.checkFirstOf(userId, ladder, reservation) }
            if (checked is DomainResult.Failure) return checked
        }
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
                journeyId = journey?.id,
                journeyKind = journey?.kind,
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
                appliedJourneyId = journey?.id,
                journeyKind = journey?.kind,
            )
        return state.validate().flatMap { validState ->
            applied.validate().map { FirstSelection(validState, it, ladder) }
        }
    }

    /** 첫 여정은 이 계정·이 사다리·예약 축의 진행 중 여정이어야 한다(data-model 4-1절). */
    private fun Journey.checkFirstOf(
        userId: Id,
        ladder: InitialLadder,
        reservation: LadderReservation,
    ): DomainResult<Journey> =
        when {
            this.userId != userId -> validationFailure(ValidationCodes.MISMATCH, "journey.userId")
            ladderId != ladder.ladderId -> validationFailure(ValidationCodes.MISMATCH, "journey.ladderId")
            axis != reservation.axis -> validationFailure(ValidationCodes.MISMATCH, "journey.axis")
            endedAt != null -> validationFailure(ValidationCodes.INVALID_TRANSITION, "journey.endedAt")
            else -> DomainResult.Success(this)
        }

    companion object {
        const val ASSESSMENT_ALREADY_SAVED = "ASSESSMENT_ALREADY_SAVED"
        const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
        const val NOT_AWAITING_NEXT_GOAL = "NOT_AWAITING_NEXT_GOAL"
    }
}
