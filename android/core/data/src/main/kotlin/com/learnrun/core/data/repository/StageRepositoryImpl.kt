package com.learnrun.core.data.repository

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartRequest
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
        // 시작 snapshot 조립(체중·동의 복사)은 005·004가 한다. 여기서는 받은 값을 확인한다.
        val snapshot = request.startSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "startSnapshot")
        val engine = ruleEngine ?: return snapshot.validate()
        return databases.write { db, userId ->
            db.transact {
                val dao = db.stageDao()
                val state = dao.getStage(userId.toString())?.toDomain()
                val reservations = dao.listReservations(userId.toString()).map { it.toDomain() }
                val decision = engine.prepare(state, reservations, clock)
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
                snapshot.validate()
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
                // runId 기준으로 한 번만 저장한다. 이미 최종 상태면 아무것도 하지 않는다.
                if (run.judgement.status != JudgementStatus.PENDING) return@transact DomainResult.Success(Unit)
                run.copy(judgement = result.judgement, syncState = SyncState.PENDING).validate().flatMap { updated ->
                    val sync = stored.run.sync.bump(RunSection.JUDGEMENT)
                    val aggregate = updated.toAggregate(sync)
                    // report가 아직 없으면 GAP 보충 gapSource 열을 지킨다.
                    db.runDao().upsertAggregate(
                        if (updated.report == null) {
                            aggregate.copy(run = aggregate.run.copy(report = stored.run.report))
                        } else {
                            aggregate
                        },
                    )
                    outbox.run(db, updated, RunSection.JUDGEMENT, sync.localRevision(RunSection.JUDGEMENT))
                    result.stageState?.let { state ->
                        state.validate().map {
                            db.stageDao().upsertStage(it.toEntity())
                            outbox.foundation(db, userId, it.ladderId, stage = it)
                        }
                    } ?: DomainResult.Success(Unit)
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
