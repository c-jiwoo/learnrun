package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class StageModelValidationTest {
    private val id = Id(UUID(0, 1))
    private val at = Instant.parse("2026-11-06T00:00:00Z")

    // 30분 동안 4km에서 5km로 늘리는 첫 여정.
    private val extendJourney =
        StageLadder(
            id = id,
            userId = id,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            source = LadderSource.FIRST_ASSESSMENT,
            ladderReservationId = id,
            goalChangeReservationId = null,
            basisRunId = id,
            basisMeasurementId = id,
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4000.0),
            firstPaceRange = PaceRange(420.0, 480.0),
            maxStageNumber = 12,
            ruleVersion = "stage-2.0.0",
            createdAt = at,
            appliedAt = at,
            revision = 0L,
            updatedAt = at,
            journeyId = id,
            journeyIndex = 1,
            kind = JourneyKind.EXTEND,
            fixedDurationMs = 1_800_000L,
            finalTargetDistanceMeters = 5000.0,
            journeyGoal = Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 5000.0),
            intermediateGoal = false,
            startVdot = 30.5,
            firstGap = 0.5,
        )

    // 5km를 35분에서 30분으로 줄이는 두 번째 여정.
    private val reduceJourney =
        extendJourney.copy(
            axis = Axis.DISTANCE,
            targetDistanceMeters = 5000.0,
            source = LadderSource.GOAL_CHANGE,
            ladderReservationId = null,
            basisMeasurementId = null,
            profileChangeId = id,
            firstStageGoal = Goal(Axis.DISTANCE, distanceMeters = 5000.0, targetTimeMs = 2_100_000L),
            journeyIndex = 2,
            previousLadderId = Id(UUID(0, 2)),
            kind = JourneyKind.REDUCE,
            fixedDurationMs = null,
            finalTargetDistanceMeters = null,
            finalTargetRecordMs = 1_800_000L,
            journeyGoal = Goal(Axis.DISTANCE, distanceMeters = 5000.0, targetTimeMs = 1_800_000L),
        )

    // 쉬지 않고 10분에서 30분까지 버티는 여정.
    private val holdJourney =
        extendJourney.copy(
            firstStageGoal = Goal(Axis.DURATION, durationMs = 600_000L),
            kind = JourneyKind.HOLD,
            finalTargetDistanceMeters = null,
            journeyGoal = Goal(Axis.DURATION, durationMs = 1_800_000L),
            startVdot = null,
            firstGap = 0.08,
        )

    private fun StageLadder.isValid(): Boolean = validate() is DomainResult.Success

    @Test
    fun `stage-2 journeys accept duration and distance kinds`() {
        assertTrue(extendJourney.isValid())
        assertTrue(reduceJourney.isValid())
        assertTrue(holdJourney.isValid())
        assertTrue(holdJourney.copy(maxStageNumber = 1, firstGap = 0.0).isValid())
        assertTrue(extendJourney.copy(ruleVersion = "stage-2.1.0").isValid())
    }

    @Test
    fun `stage-2 journeys reject record axis, non-first stage numbers and wrong kind for axis`() {
        for (invalid in listOf(
            extendJourney.copy(
                axis = Axis.RECORD,
                targetDistanceMeters = 5000.0,
                firstStageGoal = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 2_100_000L),
            ),
            extendJourney.copy(firstStageNumber = 9, maxStageNumber = 20),
            extendJourney.copy(kind = JourneyKind.REDUCE),
            reduceJourney.copy(kind = JourneyKind.EXTEND),
        )) {
            assertFalse(invalid.isValid(), invalid.toString())
        }
    }

    @Test
    fun `stage-2 journeys require journey fields that match the axis and kind`() {
        for (invalid in listOf(
            extendJourney.copy(journeyId = null),
            extendJourney.copy(journeyIndex = null),
            extendJourney.copy(journeyIndex = 0),
            extendJourney.copy(previousLadderId = id),
            reduceJourney.copy(previousLadderId = null),
            extendJourney.copy(kind = null),
            extendJourney.copy(intermediateGoal = null),
            extendJourney.copy(journeyGoal = null),
            extendJourney.copy(journeyGoal = Goal(Axis.DISTANCE, distanceMeters = 5000.0)),
            extendJourney.copy(fixedDurationMs = null),
            extendJourney.copy(fixedDurationMs = 1_200_000L),
            extendJourney.copy(fixedDurationMs = 7_260_000L),
            extendJourney.copy(finalTargetRecordMs = 1_800_000L),
            extendJourney.copy(targetDistanceMeters = 5000.0),
            reduceJourney.copy(targetDistanceMeters = null),
            reduceJourney.copy(targetDistanceMeters = 10_000.0),
            reduceJourney.copy(fixedDurationMs = 1_800_000L),
            reduceJourney.copy(finalTargetDistanceMeters = 6000.0),
            extendJourney.copy(startVdot = null),
            holdJourney.copy(startVdot = 30.0),
            extendJourney.copy(firstGap = null),
            extendJourney.copy(firstGap = 0.0),
            extendJourney.copy(firstGap = 1.5),
            holdJourney.copy(firstGap = 0.2),
            holdJourney.copy(maxStageNumber = 1),
        )) {
            assertFalse(invalid.isValid(), invalid.toString())
        }
    }

    @Test
    fun `stage-1 ladders still load without journey fields`() {
        val legacy =
            StageLadder(
                id = id,
                userId = id,
                axis = Axis.RECORD,
                targetDistanceMeters = 5000.0,
                source = LadderSource.REASSESSMENT,
                ladderReservationId = id,
                goalChangeReservationId = null,
                basisRunId = null,
                basisMeasurementId = id,
                firstStageNumber = 9,
                firstStageGoal = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 2_100_000L),
                firstPaceRange = PaceRange(400.0, 440.0),
                maxStageNumber = 20,
                ruleVersion = "stage-1.0.0",
                createdAt = at,
                appliedAt = at,
                revision = 3L,
                updatedAt = at,
            )
        assertTrue(legacy.isValid())
        assertFalse(legacy.isJourney)
        assertTrue(extendJourney.isJourney)
        // stage-1.x에는 여정 source가 없다.
        assertFalse(legacy.copy(source = LadderSource.LEGACY_RESET).isValid())
        assertFalse(legacy.copy(source = LadderSource.NEXT_JOURNEY).isValid())
    }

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
    fun `next journey basis requires a profile change and the cleared run`() {
        val basis = LadderBasis(id, basisRunId = id, profileChangeId = id)
        assertTrue(basis.validate(LadderSource.NEXT_JOURNEY) is DomainResult.Success)
        // 긴 휴식 뒤 다시 쟀으면 측정 id도 함께 둔다.
        assertTrue(basis.copy(basisMeasurementId = id).validate(LadderSource.NEXT_JOURNEY) is DomainResult.Success)
        for (invalid in listOf(
            basis.copy(profileChangeId = null),
            basis.copy(basisRunId = null),
            basis.copy(ladderReservationId = id),
            basis.copy(goalChangeReservationId = id),
        )) {
            assertFalse(invalid.validate(LadderSource.NEXT_JOURNEY) is DomainResult.Success)
        }
    }

    @Test
    fun `legacy reset basis requires only the last applied measurement`() {
        val basis = LadderBasis(id, basisMeasurementId = id)
        assertTrue(basis.validate(LadderSource.LEGACY_RESET) is DomainResult.Success)
        assertTrue(basis.copy(basisRunId = id).validate(LadderSource.LEGACY_RESET) is DomainResult.Success)
        for (invalid in listOf(
            basis.copy(basisMeasurementId = null),
            basis.copy(ladderReservationId = id),
            basis.copy(goalChangeReservationId = id),
            basis.copy(profileChangeId = id),
        )) {
            assertFalse(invalid.validate(LadderSource.LEGACY_RESET) is DomainResult.Success)
        }
    }

    @Test
    fun `stage-2 ladders check the basis of every source`() {
        val nextJourney =
            extendJourney.copy(
                source = LadderSource.NEXT_JOURNEY,
                ladderReservationId = null,
                basisMeasurementId = null,
                profileChangeId = id,
                journeyIndex = 2,
                previousLadderId = Id(UUID(0, 2)),
            )
        val legacyReset = extendJourney.copy(source = LadderSource.LEGACY_RESET, ladderReservationId = null, basisRunId = null)
        assertTrue(nextJourney.isValid())
        assertTrue(legacyReset.isValid())
        assertFalse(nextJourney.copy(basisRunId = null).isValid())
        assertFalse(legacyReset.copy(basisMeasurementId = null).isValid())
        assertFalse(extendJourney.copy(ladderReservationId = null).isValid())
        assertFalse(reduceJourney.copy(basisRunId = null).isValid())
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
