package com.learnrun.core.data.stage

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.WeekCalendar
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
) {
    data class Prepared(
        val state: StageState,
        val ladder: StageLadder,
        val profile: UserProfile,
        val decision: StartDecision,
    )

    suspend fun prepare(
        userId: Id,
        applyReassessment: Boolean,
    ): DomainResult<Prepared> {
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
        // 현재 state가 가리키는 적용 측정을 우선한다. 미선택 측정은 근거로 쓰지 않는다.
        val measurements =
            (listOf(state.assessmentId) + reservations.map { it.measurementId })
                .distinct()
                .mapNotNull { db.stageDao().getMeasurement(it.toString())?.toDomain() }
                .filter { it.userId == userId }
        val appliedMeasurement =
            measurements.firstOrNull { measurement ->
                measurement.id == state.assessmentId && measurement.valid &&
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
            }
        val week = WeekCalendar.weekOf(now, zone)
        val guide = db.weeklyRunGuideDao().get(owner, week)?.toDomain()
        val cursor = db.stageRuleCursorDao().get(owner)
        val weekly =
            WeeklyPreparationContext(
                frequency,
                guide,
                cursor?.let { StageRuleCursor(userId, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId) },
                ReplacementPreparationContext(profile, ladder, changes, runs, measurements, applyReassessment),
            )
        var decision = engine.prepare(state, reservations, evaluationClock, weekly)
        // 복원된 이전 사다리에 근거가 없으면 장기 목표를 추측하지 않는다. 알려진 변경만 적용한다.
        if (decision.replacementFailure == ReplacementFailure.MISSING_APPLIED_PROFILE_GOAL &&
            profile.axis == ladder.axis &&
            (profile.axis != Axis.RECORD || profile.targetDistanceMeters == ladder.targetDistanceMeters) &&
            changes.none { it.status == GoalChangeStatus.PENDING && it.field != GoalChangeField.WEEKLY_FREQUENCY } &&
            reservations.none { it.status == LadderReservationStatus.RESERVED }
        ) {
            val settings = engine.prepare(null, reservations, evaluationClock, weekly)
            val weeklyOnly =
                engine.prepare(
                    state,
                    reservations,
                    evaluationClock,
                    weekly.copy(
                        weeklyFrequency = settings.effectiveProfile?.weeklyFrequency ?: frequency,
                        replacement = null,
                    ),
                )
            decision = weeklyOnly.copy(effectiveProfile = settings.effectiveProfile, appliedGoalChanges = settings.appliedGoalChanges)
        }
        decision.replacementFailure?.let { return validationFailure("STAGE_PREPARATION_${it.name}") }
        val prepared = decision.stageState ?: return validationFailure("STAGE_NOT_READY")
        val preparedLadder =
            decision.newLadder ?: if (prepared.ladderId == ladder.id) {
                ladder
            } else {
                db.stageLadderDao().get(prepared.ladderId.toString())?.toDomain()
                    ?: return validationFailure("STAGE_NOT_READY")
            }
        if (preparedLadder.userId != userId) return validationFailure("MISMATCH", "userId")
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
            }
        validations.filterIsInstance<DomainResult.Failure>().firstOrNull()?.let { return it }
        if (prepared.userId != userId || prepared.ladderId != preparedLadder.id ||
            decision.effectiveProfile?.userId?.let { it != userId } == true ||
            changedReservations.any { it.userId != userId } ||
            decision.appliedGoalChanges.any { it.userId != userId } ||
            decision.replacement?.userId?.let { it != userId } == true ||
            decision.weeklyGuide?.userId?.let { it != userId } == true ||
            decision.cursor?.userId?.let { it != userId } == true
        ) {
            return validationFailure("MISMATCH", "userId")
        }
        decision.newLadder?.let { db.stageLadderDao().insert(it.toEntity()) }
        decision.effectiveProfile?.let { db.userProfileDao().upsert(it.toEntity(profileRow.revision, profileRow.updatedAt)) }
        db.goalChangeReservationDao().upsertAll(decision.appliedGoalChanges.map { it.toEntity() })
        db.stageDao().upsertReservations(changedReservations.map { it.toEntity() })
        decision.replacement?.let { db.stageDao().insertHistory(listOf(it.toEntity())) }
        if (prepared != state) db.stageDao().upsertStage(prepared.toEntity())
        decision.weeklyGuide?.takeIf { it != guide }?.let { db.weeklyRunGuideDao().merge(it.toEntity()) }
        decision.cursor?.let {
            val updated = StageRuleCursorEntity(owner, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId)
            if (updated != cursor) db.stageRuleCursorDao().upsert(updated)
        }
        if (prepared != state || changedReservations.isNotEmpty() || decision.replacement != null ||
            decision.appliedGoalChanges.isNotEmpty()
        ) {
            outbox.foundation(
                db,
                userId,
                prepared.ladderId,
                stage = prepared.takeIf { it != state },
                goalChanges = decision.appliedGoalChanges,
                ladderReservations = changedReservations,
                ladderHistory = listOfNotNull(decision.replacement),
            )
        }
        return DomainResult.Success(Prepared(prepared, preparedLadder, decision.effectiveProfile ?: profile, decision))
    }
}
