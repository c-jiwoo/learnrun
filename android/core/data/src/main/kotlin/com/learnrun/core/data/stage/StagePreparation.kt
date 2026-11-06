package com.learnrun.core.data.stage

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext

/** 조회·출발의 공용 Room 연결. 호출 측의 transact 안에서만 사용해 뒤따르는 선택 실패도 함께 롤백한다. */
internal class StagePreparation(
    private val db: LearnRunDatabase,
    private val outbox: OutboxWriter,
    private val engine: StageRuleEngine,
    private val clock: Clock,
    private val stageOutbox: StageOutbox? = null,
) {
    data class Prepared(
        val state: StageState,
        val ladder: StageLadder,
        val profile: UserProfile,
        val decision: StartDecision,
    )

    suspend fun prepare(userId: Id): DomainResult<Prepared> {
        val now = clock.now()
        val zone = clock.zoneId()
        val evaluationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val owner = userId.toString()
        val profileRow = db.userProfileDao().get(owner) ?: return validationFailure("STAGE_NOT_READY")
        val profile = profileRow.toDomain()
        if (profile.userId != userId) return validationFailure("MISMATCH", "userId")
        val frequency =
            profile.weeklyFrequency?.takeIf { it in UserProfile.WEEKLY_FREQUENCY }
                ?: return validationFailure("STAGE_NOT_READY")
        val state = db.stageDao().getStage(owner)?.toDomain() ?: return validationFailure("STAGE_NOT_READY")
        val ladder =
            db.stageLadderDao().get(state.ladderId.toString())?.toDomain()
                ?: return validationFailure("STAGE_NOT_READY")
        if (state.userId != userId || ladder.userId != userId) return validationFailure("MISMATCH", "userId")
        val reservations = db.stageDao().listReservations(owner).map { it.toDomain() }
        val changes =
            buildList {
                for (row in db.goalChangeReservationDao().listAll(owner)) {
                    when (val decoded = row.toDomain()) {
                        is DomainResult.Failure -> return decoded
                        is DomainResult.Success -> add(decoded.value)
                    }
                }
            }
        // 근거 측정은 현재 state가 가리키는 적용 측정 하나뿐이다. 그 측정 run까지 이 계정에 있어야 하고,
        // 더 오래된 측정이나 미선택 측정으로 대신하지 않는다(research §9).
        val appliedMeasurement =
            db.stageDao().getMeasurement(state.assessmentId.toString())?.toDomain()?.takeIf { measurement ->
                measurement.userId == userId && measurement.valid &&
                    measurement.validate() is DomainResult.Success && !measurement.measuredAt.isAfter(now) &&
                    db.runDao().getAggregate(measurement.runId.toString())?.toDomain()?.let {
                        it.userId == userId && it.kind == RunKind.ASSESSMENT && it.endedAt?.isAfter(now) == false
                    } == true
            }
        val runs =
            buildList {
                db
                    .runDao()
                    .latestPassedChallenge(owner, now)
                    ?.toDomain()
                    ?.let { add(it) }
                appliedMeasurement?.let { measurement ->
                    db
                        .runDao()
                        .getAggregate(measurement.runId.toString())
                        ?.toDomain()
                        ?.let { add(it) }
                }
                // 새 고정값을 쉬지 않고 달려 본 적 있는지는 가장 길게 달린 기록 둘로 판단할 수 있다(research §9).
                db
                    .runDao()
                    .longestContinuousTime(owner, now)
                    ?.toDomain()
                    ?.let { add(it) }
                db
                    .runDao()
                    .longestContinuousDistance(owner, now)
                    ?.toDomain()
                    ?.let { add(it) }
            }.distinctBy { it.id }
        val week = WeekCalendar.weekOf(now, zone)
        val guide = db.weeklyRunGuideDao().get(owner, week)?.toDomain()
        val cursor = db.stageRuleCursorDao().get(owner)
        val weekly =
            WeeklyPreparationContext(
                frequency,
                guide,
                cursor?.let { StageRuleCursor(userId, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId) },
                ReplacementPreparationContext(profile, ladder, changes, runs, listOfNotNull(appliedMeasurement)),
            )
        var decision = engine.prepare(state, reservations, evaluationClock, weekly)
        decision.replacementFailure?.let {
            // stage-1.x 계정에 첫 여정을 만들 적용 측정이 없으면 첫 측정 전과 같다(FR-043).
            if (it == ReplacementFailure.NEEDS_FIRST_ASSESSMENT) return validationFailure("STAGE_NOT_READY", "assessmentId")
            return validationFailure("STAGE_PREPARATION_${it.name}")
        }
        val proposedLadder = decision.newLadder
        // 다른 기기가 먼저 만들어 복원된 같은 id의 여정은 다시 만들지 않고 그 값을 쓴다.
        val restoredLadder =
            proposedLadder
                ?.takeIf { it.source == LadderSource.GOAL_CHANGE || it.source == LadderSource.LEGACY_RESET }
                ?.let { db.stageLadderDao().get(it.id.toString())?.toDomain() }
        if (restoredLadder != null) {
            val proposed = checkNotNull(proposedLadder)
            // 복원 순서가 어긋나 불변 사다리만 먼저 도착한 경우 같은 내용을 다시 INSERT하지 않는다.
            // 시각·서버 revision 외의 값이 다르면 내용 충돌이므로 기존 행을 덮어쓰지 않는다.
            if (restoredLadder.copy(
                    createdAt = proposed.createdAt,
                    appliedAt = proposed.appliedAt,
                    revision = proposed.revision,
                    updatedAt = proposed.updatedAt,
                ) != proposed || restoredLadder.appliedAt.isAfter(now)
            ) {
                return validationFailure("STAGE_LADDER_CONFLICT")
            }
            val proposedHistory =
                decision.replacement ?: if (proposed.source == LadderSource.LEGACY_RESET) {
                    null
                } else {
                    return validationFailure("STAGE_LADDER_CONFLICT")
                }
            val restoredHistory = proposedHistory?.let { db.stageDao().getHistory(it.id.toString())?.toDomain() }
            if (proposedHistory != null && restoredHistory != null && restoredHistory.copy(
                    selectedAt = proposedHistory.selectedAt,
                    appliedAt = proposedHistory.appliedAt,
                    appliedWeek = proposedHistory.appliedWeek,
                ) != proposedHistory
            ) {
                return validationFailure("STAGE_LADDER_CONFLICT")
            }
            decision =
                decision.copy(
                    newLadder = restoredLadder,
                    stageState = decision.stageState?.copy(reachedAt = restoredLadder.appliedAt),
                    replacement =
                        restoredHistory ?: proposedHistory?.copy(
                            selectedAt = minOf(proposedHistory.selectedAt, restoredLadder.appliedAt),
                            appliedAt = restoredLadder.appliedAt,
                            appliedWeek = WeekCalendar.weekOf(restoredLadder.appliedAt, zone),
                        ),
                )
        }
        val prepared = decision.stageState ?: return validationFailure("STAGE_NOT_READY")
        val preparedLadder =
            decision.newLadder ?: if (prepared.ladderId == ladder.id) {
                ladder
            } else {
                db.stageLadderDao().get(prepared.ladderId.toString())?.toDomain()
                    ?: return validationFailure("STAGE_NOT_READY")
            }
        if (preparedLadder.userId != userId) return validationFailure("MISMATCH", "userId")
        val journeys =
            when (val result = journeyChanges(userId, decision)) {
                is DomainResult.Failure -> return result
                is DomainResult.Success -> result.value
            }
        val changedReservations = decision.reservations.filter { it !in reservations }
        // withTransaction은 Failure 반환만으로 롤백하지 않는다. 모든 쓰기 후보를 먼저 검증한다.
        val validations =
            buildList {
                add(prepared.validate())
                add(preparedLadder.validate())
                decision.effectiveProfile?.let { add(it.validate(now.atZone(zone).year)) }
                changedReservations.forEach { add(it.validate()) }
                decision.appliedGoalChanges.forEach { add(it.validate()) }
                decision.replacement?.let { add(it.validate()) }
                decision.weeklyGuide?.let { add(it.validate()) }
                journeys.forEach { add(it.validate()) }
            }
        validations.filterIsInstance<DomainResult.Failure>().firstOrNull()?.let { return it }
        if (prepared.userId != userId || prepared.ladderId != preparedLadder.id ||
            decision.effectiveProfile?.userId?.let { it != userId } == true ||
            changedReservations.any { it.userId != userId } ||
            decision.appliedGoalChanges.any { it.userId != userId } ||
            decision.replacement?.userId?.let { it != userId } == true ||
            decision.weeklyGuide?.userId?.let { it != userId } == true ||
            decision.cursor?.userId?.let { it != userId } == true ||
            journeys.any { it.userId != userId }
        ) {
            return validationFailure("MISMATCH", "userId")
        }
        decision.newLadder?.let {
            if (restoredLadder == null) {
                db.stageLadderDao().insert(it.toEntity())
                stageOutbox?.ladder(db, userId, it)
            }
        }
        // 직전 여정 종료와 새 여정 생성을 한 번에 넣어 진행 중 여정이 겹치지 않게 한다.
        if (journeys.isNotEmpty()) db.journeyDao().upsertJourneys(journeys.map { it.toEntity() })
        decision.effectiveProfile?.let { db.userProfileDao().upsert(it.toEntity(profileRow.revision, profileRow.updatedAt)) }
        db.goalChangeReservationDao().upsertAll(decision.appliedGoalChanges.map { it.toEntity() })
        db.stageDao().upsertReservations(changedReservations.map { it.toEntity() })
        decision.replacement?.let { db.stageDao().insertHistory(listOf(it.toEntity())) }
        if (prepared != state) db.stageDao().upsertStage(prepared.toEntity())
        decision.weeklyGuide?.takeIf { it != guide }?.let {
            db.weeklyRunGuideDao().merge(it.toEntity())
            stageOutbox?.guide(db, userId, it.weekStart)
        }
        decision.cursor?.let {
            val updated = StageRuleCursorEntity(owner, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId)
            if (updated != cursor) db.stageRuleCursorDao().upsert(updated)
        }
        if (prepared != state || changedReservations.isNotEmpty() || decision.replacement != null ||
            decision.appliedGoalChanges.isNotEmpty() || journeys.isNotEmpty()
        ) {
            outbox.foundation(
                db,
                userId,
                prepared.ladderId,
                stage = prepared.takeIf { it != state },
                goalChanges = decision.appliedGoalChanges,
                ladderReservations = changedReservations,
                ladderHistory = listOfNotNull(decision.replacement),
                journeys = journeys,
            )
        }
        return DomainResult.Success(Prepared(prepared, preparedLadder, decision.effectiveProfile ?: profile, decision))
    }

    /**
     * 새 여정의 001 Journey 쓰기(data-model §3 "새 여정 적용"). 직전 Journey는 저장된 행에 endedAt·endReason만 채우고,
     * 새 Journey 시작·직전 종료 시각은 실제 적용한 사다리의 appliedAt(복원한 사다리면 그 값)이다.
     * 이미 같은 내용으로 저장된 행은 다시 쓰지 않는다. 다르면 내용 충돌이라 아무것도 쓰지 않는다.
     */
    private suspend fun journeyChanges(
        userId: Id,
        decision: StartDecision,
    ): DomainResult<List<Journey>> {
        val proposed = decision.newJourney ?: return DomainResult.Success(emptyList())
        val ladder = decision.newLadder ?: return validationFailure("STAGE_LADDER_CONFLICT")
        if (proposed.ladderId != ladder.id || proposed.id != ladder.journeyId) return validationFailure("STAGE_LADDER_CONFLICT")
        val appliedAt = ladder.appliedAt
        val journey = proposed.copy(startedAt = appliedAt)
        val ended =
            decision.endedJourney?.let { ending ->
                val saved =
                    db.journeyDao().getJourney(ending.journeyId.toString())?.toDomain()
                        ?: return validationFailure("STAGE_PREPARATION_MISSING_JOURNEY")
                if (saved.userId != userId) return validationFailure("MISMATCH", "userId")
                when {
                    saved.endedAt == null -> saved.copy(endedAt = appliedAt, endReason = ending.reason)

                    // 다른 기기가 먼저 끝내 복원된 행이다.
                    saved.endReason == ending.reason -> null

                    else -> return validationFailure("STAGE_LADDER_CONFLICT")
                }
            }
        val restored = db.journeyDao().getJourney(journey.id.toString())?.toDomain()
        if (restored != null && restored.copy(startedAt = journey.startedAt) != journey) {
            return validationFailure("STAGE_LADDER_CONFLICT")
        }
        return DomainResult.Success(listOfNotNull(ended, journey.takeIf { restored == null }))
    }
}
