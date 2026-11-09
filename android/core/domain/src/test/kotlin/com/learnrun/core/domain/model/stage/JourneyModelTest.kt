package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class JourneyModelTest {
    private val id = Id(UUID.fromString("00000000-0000-4000-8000-000000000001"))
    private val at = Instant.parse("2026-11-06T00:00:00Z")
    private val week = LocalDate.parse("2026-11-02")
    private val fixed = Goal(Axis.DURATION, durationMs = 1_800_000)
    private val target = fixed.copy(distanceMeters = 5000.0)

    private fun journey() =
        Journey(
            id = id,
            userId = id,
            kind = JourneyKind.EXTEND,
            axis = Axis.DURATION,
            fixedGoal = fixed,
            finalGoal = target,
            ladderId = id,
            stageCount = 17,
            startBasis = JourneyStartBasis.MEASUREMENT,
            startBasisId = id,
            startedAt = at,
            endedAt = null,
            endReason = null,
        )

    private fun stage() =
        StageState(
            userId = id,
            currentStageNumber = 1,
            reachedAt = at,
            axis = Axis.DURATION,
            maintenanceGoal = target,
            challengeGoal = target,
            targetPace = PaceRange(400.0, 500.0),
            ladderId = id,
            firstStageNumber = 1,
            firstStageGoal = target,
            assessmentId = id,
            weeklyCompletedRuns = 0,
            belongingWeek = week,
            journeyId = id,
            journeyKind = JourneyKind.EXTEND,
        )

    private fun reservation() =
        LadderReservation(
            id,
            id,
            id,
            Axis.DURATION,
            fixed,
            target,
            "첫 여정",
            PaceRange(400.0, 500.0),
            LadderChoice.DEFAULT,
            target,
            at,
            ReservationBoundary.INITIAL_SELECTION,
            LadderReservationStatus.APPLIED,
            id,
            1,
            at,
            week,
            appliedJourneyId = id,
            journeyKind = JourneyKind.EXTEND,
        )

    @Test
    fun `여정 종류에 맞는 두 축만 받는다`() {
        for (kind in JourneyKind.entries) {
            for (axis in Axis.entries) {
                val goal = if (axis == Axis.DURATION) fixed else Goal(axis, distanceMeters = 5000.0)
                val allowed =
                    mapOf(
                        JourneyKind.EXTEND to setOf(Axis.DURATION),
                        JourneyKind.REDUCE to setOf(Axis.DISTANCE),
                        JourneyKind.HOLD to setOf(Axis.DURATION, Axis.DISTANCE),
                    )
                val valid = axis in allowed.getValue(kind)
                val final =
                    when (kind) {
                        JourneyKind.EXTEND -> goal.copy(distanceMeters = 6000.0)
                        JourneyKind.REDUCE -> goal.copy(targetTimeMs = 1_800_000)
                        JourneyKind.HOLD -> goal
                    }
                assertEquals(
                    valid,
                    journey().copy(kind = kind, axis = axis, fixedGoal = goal, finalGoal = final).validate() is DomainResult.Success<*>,
                )
            }
        }
    }

    @Test
    fun `단계는 1에서 30 사이이고 종료 시각과 이유를 함께 채운다`() {
        listOf(1, 30).forEach { assertInstanceOf(DomainResult.Success::class.java, journey().copy(stageCount = it).validate()) }
        listOf(0, 31).forEach { assertInstanceOf(DomainResult.Failure::class.java, journey().copy(stageCount = it).validate()) }
        assertInstanceOf(DomainResult.Failure::class.java, journey().copy(endedAt = at).validate())
        assertInstanceOf(DomainResult.Failure::class.java, journey().copy(endReason = JourneyEndReason.NEXT_JOURNEY).validate())
        assertInstanceOf(
            DomainResult.Success::class.java,
            journey().copy(endedAt = at, endReason = JourneyEndReason.GOAL_CHANGE).validate(),
        )
        assertInstanceOf(
            DomainResult.Failure::class.java,
            journey().copy(endedAt = at.minusSeconds(1), endReason = JourneyEndReason.REASSESSMENT).validate(),
        )
    }

    @Test
    fun `새 여정 상태는 종류와 id가 짝이고 번호를 이어 붙이지 않는다`() {
        assertInstanceOf(DomainResult.Success::class.java, stage().validate())
        assertInstanceOf(DomainResult.Failure::class.java, stage().copy(journeyId = null).validate())
        assertInstanceOf(DomainResult.Failure::class.java, stage().copy(journeyKind = null).validate())
        assertInstanceOf(DomainResult.Failure::class.java, stage().copy(journeyKind = JourneyKind.REDUCE).validate())
        assertInstanceOf(DomainResult.Failure::class.java, stage().copy(currentStageNumber = 31).validate())
        assertInstanceOf(DomainResult.Failure::class.java, stage().copy(firstStageNumber = 2, currentStageNumber = 2).validate())
        assertInstanceOf(
            DomainResult.Success::class.java,
            stage().copy(journeyId = null, journeyKind = null, currentStageNumber = 40, firstStageNumber = 31).validate(),
        )
    }

    @Test
    fun `새 예약은 기본 선택 확인과 취소만 쓰고 과거 enum은 읽을 수 있다`() {
        assertInstanceOf(DomainResult.Success::class.java, reservation().validate())
        listOf(LadderChoice.EASIER, LadderChoice.KEEP).forEach {
            assertInstanceOf(DomainResult.Failure::class.java, reservation().copy(choice = it).validate())
        }
        listOf(LadderReservationStatus.RESERVED, LadderReservationStatus.KEPT).forEach {
            assertInstanceOf(DomainResult.Failure::class.java, reservation().copy(status = it).validate())
        }
        assertInstanceOf(DomainResult.Failure::class.java, reservation().copy(boundary = ReservationBoundary.NEXT_STAGE_RUN).validate())
        assertInstanceOf(DomainResult.Failure::class.java, reservation().copy(appliedJourneyId = null).validate())
        assertInstanceOf(DomainResult.Failure::class.java, reservation().copy(startStageNumber = 2).validate())
        assertTrue(LadderReservationStatus.AWAITING_SELECTION.canMoveTo(LadderReservationStatus.APPLIED))
        assertTrue(LadderReservationStatus.AWAITING_SELECTION.canMoveTo(LadderReservationStatus.CANCELLED))
        assertFalse(LadderReservationStatus.AWAITING_SELECTION.canMoveTo(LadderReservationStatus.RESERVED))
        assertFalse(LadderReservationStatus.AWAITING_SELECTION.canMoveTo(LadderReservationStatus.KEPT))
        assertEquals(LadderChoice.EASIER, LadderChoice.valueOf("EASIER"))
        assertEquals(LadderChoice.KEEP, LadderChoice.valueOf("KEEP"))
        assertEquals(LadderReservationStatus.RESERVED, LadderReservationStatus.valueOf("RESERVED"))
        assertEquals(LadderReservationStatus.KEPT, LadderReservationStatus.valueOf("KEPT"))
        assertEquals(ReservationBoundary.NEXT_STAGE_RUN, ReservationBoundary.valueOf("NEXT_STAGE_RUN"))
    }

    @Test
    fun `전환 이력에 다음 여정과 측정 근거를 남긴다`() {
        val history =
            LadderReplacementHistory(
                id,
                id,
                id,
                id,
                LadderReplacementReason.NEXT_JOURNEY,
                id,
                null,
                at,
                at,
                week,
                30,
                1,
                Axis.DURATION,
                target,
                previousJourneyId = id,
                newJourneyId = id,
                newJourneyKind = JourneyKind.EXTEND,
                referenceMeasurementId = id,
            )
        assertEquals(id, history.previousJourneyId)
        assertEquals(id, history.newJourneyId)
        assertEquals(JourneyKind.EXTEND, history.newJourneyKind)
        assertEquals(id, history.referenceMeasurementId)
    }

    @Test
    fun `새 전환 이력은 1에서 시작하고 이전 이력만 번호를 이어 붙인다`() {
        val history =
            LadderReplacementHistory(
                id,
                id,
                id,
                id,
                LadderReplacementReason.NEXT_JOURNEY,
                id,
                null,
                at,
                at,
                week,
                30,
                1,
                Axis.DURATION,
                target,
                previousJourneyId = id,
                newJourneyId = Id(UUID.fromString("00000000-0000-4000-8000-000000000002")),
                newJourneyKind = JourneyKind.EXTEND,
            )
        assertInstanceOf(DomainResult.Success::class.java, history.validate())
        assertInstanceOf(DomainResult.Failure::class.java, history.copy(newStartStageNumber = 31).validate())
        assertInstanceOf(DomainResult.Failure::class.java, history.copy(newJourneyKind = null).validate())
        assertInstanceOf(DomainResult.Failure::class.java, history.copy(referenceRunId = null, referenceMeasurementId = id).validate())
        val legacy =
            history.copy(
                reason = LadderReplacementReason.REASSESSMENT,
                previousJourneyId = null,
                newJourneyId = null,
                newJourneyKind = null,
                newStartStageNumber = 31,
            )
        assertInstanceOf(DomainResult.Success::class.java, legacy.validate())
        val goalChange =
            history.copy(
                reason = LadderReplacementReason.GOAL_CHANGE,
                profileChangeId = id,
                referenceRunId = null,
                referenceMeasurementId = id,
            )
        assertInstanceOf(DomainResult.Success::class.java, goalChange.validate())
        assertInstanceOf(DomainResult.Failure::class.java, goalChange.copy(referenceMeasurementId = null).validate())
    }

    @Test
    fun `거리 고정 측정에도 예상 기록을 저장한다`() {
        val measurement =
            MeasurementResult(
                id,
                id,
                id,
                MeasurementType.FIRST,
                AssessmentConfiguration.COMFORTABLE,
                1_560_000,
                4000.0,
                390.0,
                MeasurementEndReason.USER,
                3,
                true,
                null,
                at,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                4_103_000,
            )
        assertInstanceOf(DomainResult.Success::class.java, measurement.validate())
        assertInstanceOf(DomainResult.Failure::class.java, measurement.copy(axis = Axis.DURATION, goal = fixed).validate())
    }
}
