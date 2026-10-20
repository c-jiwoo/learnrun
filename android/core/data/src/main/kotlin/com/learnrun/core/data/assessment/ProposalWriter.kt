package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.LadderRules

/** 측정값으로 사다리 제안(AWAITING_SELECTION)을 만들고 저장한다. 유효 측정 저장·목표 변경 뒤 다시 제안·재선택에서 같이 쓴다. */
internal class ProposalWriter(
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val rules: LadderRules,
) {
    /** [axis]·[goal]은 추천 계산에 쓴 축·목표다(data-model 3절). 첫 측정은 INITIAL_SELECTION, 재측정은 NEXT_STAGE_RUN이다. */
    fun create(
        userId: Id,
        measurement: MeasurementResult,
        axis: Axis,
        goal: Goal?,
        targetDistanceMeters: Double?,
    ): LadderReservation {
        val recommendation = LadderRecommender.recommend(measurement, axis, goal, targetDistanceMeters, rules)
        return LadderReservation(
            id = ids.newId(),
            userId = userId,
            measurementId = measurement.id,
            axis = axis,
            goal = goal,
            recommendedFirstGoal = recommendation.firstGoal,
            reason = recommendation.reason,
            recommendedPace = recommendation.pace,
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = boundaryOf(measurement.type),
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )
    }

    private fun boundaryOf(type: MeasurementType): ReservationBoundary =
        when (type) {
            MeasurementType.FIRST -> ReservationBoundary.INITIAL_SELECTION
            MeasurementType.REASSESSMENT -> ReservationBoundary.NEXT_STAGE_RUN
        }

    suspend fun save(
        db: LearnRunDatabase,
        userId: Id,
        entityId: Id,
        rows: List<LadderReservation>,
        measurement: MeasurementResult? = null,
    ) = saveFoundationRows(db, outbox, userId, entityId, rows, measurement)
}

/** 바뀐 예약 행과(있으면) 새 측정 결과를 Room에 쓰고 foundation 변경 하나로 outbox에 넣는다. 바깥 트랜잭션 안에서 부른다. */
internal suspend fun saveFoundationRows(
    db: LearnRunDatabase,
    outbox: OutboxWriter,
    userId: Id,
    entityId: Id,
    rows: List<LadderReservation>,
    measurement: MeasurementResult? = null,
) {
    measurement?.let { db.stageDao().upsertMeasurements(listOf(it.toEntity())) }
    db.stageDao().upsertReservations(rows.map { it.toEntity() })
    outbox.foundation(db, userId, entityId, measurements = listOfNotNull(measurement), ladderReservations = rows)
}
