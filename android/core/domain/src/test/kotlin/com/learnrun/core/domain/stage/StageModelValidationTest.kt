package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class StageModelValidationTest {
    private val id = Id(UUID(0, 1))

    @Test
    fun `goal change basis requires exactly one identity and a reference run`() {
        val basis = LadderBasis(id, basisRunId = id, profileChangeId = id)
        assertTrue(basis.validate(LadderSource.GOAL_CHANGE) is DomainResult.Success)
        assertTrue(
            basis.copy(profileChangeId = null, goalChangeReservationId = id).validate(LadderSource.GOAL_CHANGE) is DomainResult.Success,
        )
        for (invalid in listOf(
            basis.copy(basisRunId = null),
            basis.copy(profileChangeId = null),
            basis.copy(goalChangeReservationId = id),
            basis.copy(ladderReservationId = id),
        )) {
            assertFalse(invalid.validate(LadderSource.GOAL_CHANGE) is DomainResult.Success)
        }
        for (source in listOf(LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT)) {
            val assessment = LadderBasis(id, ladderReservationId = id, basisMeasurementId = id)
            assertTrue(assessment.validate(source) is DomainResult.Success)
            assertFalse(assessment.copy(profileChangeId = id).validate(source) is DomainResult.Success)
        }
    }

    @Test
    fun `profile snapshot validates nullable goals without stage clamps`() {
        assertTrue(AppliedProfileGoal(Axis.DURATION, null, null).validate() is DomainResult.Success)
        for (invalid in listOf(
            AppliedProfileGoal(Axis.WEIGHT, null, null),
            AppliedProfileGoal(Axis.DURATION, Goal(Axis.DISTANCE, distanceMeters = 100.0), null),
            AppliedProfileGoal(Axis.DISTANCE, null, 5000.0),
            AppliedProfileGoal(Axis.RECORD, null, null),
            AppliedProfileGoal(Axis.RECORD, null, Double.NaN),
            AppliedProfileGoal(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 5000.0), 3000.0),
        )) {
            assertFalse(invalid.validate() is DomainResult.Success)
        }
    }

    @Test
    fun `history keeps legacy constructor and validates direct profile basis`() {
        val at = Instant.parse("2026-10-19T00:00:00Z")
        val legacy =
            LadderReplacementHistory(
                id,
                id,
                id,
                id,
                LadderReplacementReason.GOAL_CHANGE,
                null,
                id,
                at,
                at,
                LocalDate.parse("2026-10-19"),
                8,
                9,
                Axis.DURATION,
                Goal(Axis.DURATION, durationMs = 1200000),
            )
        assertTrue(legacy.validate() is DomainResult.Success)
        val direct = legacy.copy(goalChangeReservationId = null, profileChangeId = id, referenceRunId = id)
        assertTrue(direct.validate() is DomainResult.Success)
        for (invalid in listOf(
            direct.copy(goalChangeReservationId = id),
            direct.copy(profileChangeId = null),
            direct.copy(referenceRunId = null),
            direct.copy(reason = LadderReplacementReason.REASSESSMENT),
        )) {
            assertFalse(invalid.validate() is DomainResult.Success)
        }
    }

    @Test
    fun `only reassessment KEEP skips selected first goal axis check`() {
        val durationGoal = Goal(Axis.DURATION, durationMs = 1200000)
        val kept =
            LadderReservation(
                id = id,
                userId = id,
                measurementId = id,
                axis = Axis.RECORD,
                goal = null,
                recommendedFirstGoal = Goal(Axis.RECORD, distanceMeters = 3000.0),
                reason = "COMFORTABLE_PACE",
                recommendedPace = PaceRange(360.0, 420.0),
                choice = LadderChoice.KEEP,
                selectedFirstGoal = durationGoal,
                selectedAt = Instant.parse("2026-10-19T00:00:00Z"),
                boundary = ReservationBoundary.NEXT_STAGE_RUN,
                status = LadderReservationStatus.KEPT,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
            )
        assertTrue(kept.validate() is DomainResult.Success)
        for (choice in listOf(LadderChoice.DEFAULT, LadderChoice.EASIER)) {
            val reserved = kept.copy(choice = choice, status = LadderReservationStatus.RESERVED)
            assertFalse(reserved.validate() is DomainResult.Success)
            assertTrue(reserved.copy(selectedFirstGoal = reserved.recommendedFirstGoal).validate() is DomainResult.Success)
        }
    }
}
