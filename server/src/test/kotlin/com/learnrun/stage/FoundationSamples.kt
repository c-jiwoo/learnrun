package com.learnrun.stage

import com.fasterxml.jackson.databind.node.IntNode
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** 기반 상태 테스트 표본. 날짜는 2026-10 기준이고 10-12·10-19가 월요일이다. */
object FoundationSamples {
    val recordGoal = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_800_000)
    val firstGoal = Goal(Axis.RECORD, distanceMeters = 3000.0)
    val pace = PaceRange(fastSecPerKm = 360.0, slowSecPerKm = 420.0)
    val measuredAt: Instant = Instant.parse("2026-10-12T01:00:00Z")
    val selectedAt: Instant = Instant.parse("2026-10-12T02:00:00Z")
    val monday: LocalDate = LocalDate.parse("2026-10-12")
    val nextMonday: LocalDate = LocalDate.parse("2026-10-19")

    fun measurement(
        runId: UUID,
        id: UUID = UUID.randomUUID(),
        type: MeasurementType = MeasurementType.FIRST,
        estimatedTargetTimeMs: Long? = 1_950_000,
    ) = MeasurementResult(
        id = id,
        runId = runId,
        type = type,
        configuration = MeasurementConfiguration.COMFORTABLE,
        sustainedMs = 1_200_000,
        distanceMeters = 3200.0,
        comfortablePaceSecPerKm = 390.0,
        endReason = MeasurementEndReason.USER,
        perceivedExertion = 3,
        valid = true,
        invalidReason = null,
        measuredAt = measuredAt,
        axis = Axis.RECORD,
        goal = recordGoal,
        estimatedTargetTimeMs = estimatedTargetTimeMs,
    )

    fun awaiting(
        measurementId: UUID,
        id: UUID = UUID.randomUUID(),
        boundary: LadderBoundary = LadderBoundary.INITIAL_SELECTION,
    ) = LadderReservation(
        id = id,
        measurementId = measurementId,
        axis = Axis.RECORD,
        goal = recordGoal,
        recommendedFirstGoal = firstGoal,
        reason = "COMFORTABLE_PACE",
        recommendedPace = pace,
        choice = null,
        selectedFirstGoal = null,
        selectedAt = null,
        boundary = boundary,
        status = LadderReservationStatus.AWAITING_SELECTION,
        appliedLadderId = null,
        startStageNumber = null,
        appliedAt = null,
        appliedWeek = null,
    )

    fun reserved(reservation: LadderReservation) =
        reservation.copy(
            choice = LadderChoice.DEFAULT,
            selectedFirstGoal = reservation.recommendedFirstGoal,
            selectedAt = selectedAt,
            status = LadderReservationStatus.RESERVED,
        )

    fun applied(
        reservation: LadderReservation,
        ladderId: UUID,
        startStageNumber: Int = 1,
        appliedAt: Instant = selectedAt,
    ) = reservation.copy(
        choice = LadderChoice.DEFAULT,
        selectedFirstGoal = reservation.recommendedFirstGoal,
        selectedAt = reservation.selectedAt ?: selectedAt,
        status = LadderReservationStatus.APPLIED,
        appliedLadderId = ladderId,
        startStageNumber = startStageNumber,
        appliedAt = appliedAt,
        appliedWeek = monday,
    )

    fun firstStage(
        ladderId: UUID,
        assessmentId: UUID,
        challengeGoal: Goal? = null,
    ) = StageState(
        currentStageNumber = 1,
        reachedAt = selectedAt,
        axis = Axis.RECORD,
        maintenanceGoal = firstGoal,
        challengeGoal = challengeGoal,
        targetPace = pace,
        ladderId = ladderId,
        firstStageNumber = 1,
        firstStageGoal = firstGoal,
        assessmentId = assessmentId,
        weeklyCompletedRuns = 0,
        belongingWeek = monday,
    )

    /** 2026-10-14(수) 서울에서 주간 빈도 3→[newValue] 변경. 적용일은 10-19(월). */
    fun weeklyFrequencyChange(
        id: UUID = UUID.randomUUID(),
        newValue: Int = 4,
    ) = GoalChange(
        id = id,
        field = GoalChangeField.WEEKLY_FREQUENCY,
        previousValue = IntNode(3),
        newValue = IntNode(newValue),
        changedAt = Instant.parse("2026-10-14T03:00:00Z"),
        effectiveOn = nextMonday,
        zoneId = "Asia/Seoul",
        status = GoalChangeStatus.PENDING,
        appliedAt = null,
        cancelledAt = null,
    )

    fun mutation(
        baseRevision: Long,
        stage: StageState? = null,
        goalChanges: List<GoalChange> = emptyList(),
        measurements: List<MeasurementResult> = emptyList(),
        ladderReservations: List<LadderReservation> = emptyList(),
        ladderHistory: List<LadderHistory> = emptyList(),
        mutationId: UUID = UUID.randomUUID(),
    ) = FoundationMutation(mutationId, baseRevision, stage, goalChanges, measurements, ladderReservations, ladderHistory)
}
