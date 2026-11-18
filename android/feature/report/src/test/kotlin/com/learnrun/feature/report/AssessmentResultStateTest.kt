package com.learnrun.feature.report

import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.report.AssessmentRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** 009 US7: 실력 측정 기록 상세의 측정 결과 카드 상태. 저장된 측정 결과·추천 기록만 옮기는지 본다. */
class AssessmentResultStateTest {
    private val summary = ResultSummary(2_600.0, 18 * MIN + 47_000, 433.0, 166, 3_150, 177)
    private val goal = Goal(axis = Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 3_970.0)
    private val selected = goal.copy(distanceMeters = 3_500.0)
    private val pace = PaceRange(435.0, 465.0)

    @Test
    fun `첫 실력 측정이 유효하고 첫 여정을 시작했으면 고른 1단계 목표와 목표 페이스를 보인다`() {
        val result = result(measurement(), reservation(LadderReservationStatus.APPLIED, selected = selected))!!

        assertTrue(result.valid)
        assertEquals(18 * MIN + 47_000, result.sustainedMs)
        assertTrue(result.checks.all { it.met })
        assertEquals(AssessmentOutcomeLine.FirstJourney(JourneyKind.EXTEND, selected, pace), result.outcome)
    }

    @Test
    fun `다시 잰 실력 측정으로 새 여정을 시작했으면 새 여정 상자를 보인다`() {
        val result = result(measurement(MeasurementType.REASSESSMENT), reservation(LadderReservationStatus.APPLIED))!!

        assertEquals(AssessmentOutcomeLine.NewJourney(JourneyKind.EXTEND, goal, pace), result.outcome)
    }

    @Test
    fun `다시 잰 뒤 지금 여정을 이어 갔으면 이어 간다고 보인다`() {
        val result = result(measurement(MeasurementType.REASSESSMENT), reservation(LadderReservationStatus.CANCELLED))!!

        assertEquals(AssessmentOutcomeLine.KeptJourney, result.outcome)
    }

    @Test
    fun `추천 기록이 없거나 답하기 전이면 상자를 두지 않는다`() {
        assertNull(result(measurement(MeasurementType.REASSESSMENT), null)!!.outcome)
        assertNull(result(measurement(), reservation(LadderReservationStatus.AWAITING_SELECTION))!!.outcome)
    }

    @Test
    fun `무효면 이유를 보이고 걸린 기준 줄은 못 채웠다고 표시한다`() {
        val short = summary.copy(movingMs = 6 * MIN + 12_000)
        val invalid =
            measurement().copy(
                valid = false,
                perceivedExertion = null,
                invalidReason = "SHORT_MOVING_TIME",
                distanceMeters = 840.0,
            )

        val result = ResultUiStateFactory.assessmentResult(AssessmentRecord(invalid, null), short)!!

        assertFalse(result.valid)
        assertFalse(result.checks.first { it.kind == AssessmentCheck.Kind.MOVING_TIME }.met)
        assertTrue(result.checks.first { it.kind == AssessmentCheck.Kind.DISTANCE }.met)
        assertEquals(AssessmentOutcomeLine.Invalid(InvalidReason.SHORT_MOVING_TIME), result.outcome)
    }

    @Test
    fun `측정 결과가 저장되지 않았으면 카드를 그리지 않는다`() {
        assertNull(result(null, null))
    }

    @Test
    fun `기록 상세 상태는 실력 측정 종류로 체감 강도를 읽기만 하고 추천은 없다`() {
        val state =
            ResultFixtures.ready(
                record = ResultFixtures.record(kind = RunKind.ASSESSMENT),
                assessment = AssessmentRecord(measurement(), reservation(LadderReservationStatus.APPLIED)),
            ) as ResultUiState.Assessment
        val detail = state.detail!!

        assertEquals(RunKind.ASSESSMENT, detail.hero?.kind)
        assertEquals(3, detail.perceivedExertion)
        assertFalse(detail.asksPerceivedExertion)
        assertNull(detail.recommendation)
        assertNull(detail.card)
        assertTrue(detail.assessment?.outcome is AssessmentOutcomeLine.FirstJourney)
    }

    private fun result(
        measurement: MeasurementResult?,
        reservation: LadderReservation?,
    ) = ResultUiStateFactory.assessmentResult(AssessmentRecord(measurement, reservation), summary)

    private fun measurement(type: MeasurementType = MeasurementType.FIRST) =
        MeasurementResult(
            id = MEASUREMENT_ID,
            userId = USER_ID,
            runId = ResultFixtures.RUN_ID,
            type = type,
            configuration = AssessmentConfiguration.COMFORTABLE,
            sustainedMs = 18 * MIN + 47_000,
            distanceMeters = 2_600.0,
            comfortablePaceSecPerKm = 433.0,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = 3,
            valid = true,
            invalidReason = null,
            measuredAt = Instant.parse("2026-10-05T00:00:00Z"),
            axis = Axis.DURATION,
            goal = null,
            estimatedTargetTimeMs = null,
        )

    private fun reservation(
        status: LadderReservationStatus,
        selected: Goal? = null,
    ) = LadderReservation(
        id = Id(UUID.fromString("00000000-0000-4000-8000-00000000a002")),
        userId = USER_ID,
        measurementId = MEASUREMENT_ID,
        axis = Axis.DURATION,
        goal = null,
        recommendedFirstGoal = goal,
        reason = "",
        recommendedPace = pace,
        choice = null,
        selectedFirstGoal = selected,
        selectedAt = null,
        boundary = ReservationBoundary.INITIAL_SELECTION,
        status = status,
        appliedLadderId = null,
        startStageNumber = 1,
        appliedAt = null,
        appliedWeek = null,
        journeyKind = JourneyKind.EXTEND,
    )

    private companion object {
        const val MIN = 60_000L
        val USER_ID = Id(UUID.fromString("00000000-0000-4000-8000-00000000a000"))
        val MEASUREMENT_ID = Id(UUID.fromString("00000000-0000-4000-8000-00000000a001"))
    }
}
