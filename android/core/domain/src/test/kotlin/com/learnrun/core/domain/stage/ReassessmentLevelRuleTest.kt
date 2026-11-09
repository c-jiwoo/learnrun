package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T158 여정 중간 재측정 수준(FR-041, US6-8). 수준만 계산하고 현재 스테이지·여정은 바꾸지 않는다. */
class ReassessmentLevelRuleTest {
    private val rule: ReassessmentLevelRule = DefaultReassessmentLevelRule()
    private val journeyRules = DefaultJourneyRules()
    private val calculator = LadderCalculator()
    private val owner = Id(UUID(0, 1))
    private val now = Instant.parse("2026-11-07T00:00:00Z")
    private val thirtyToFive =
        ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), null)

    @Test
    fun `현재 스테이지 5에서 7단계 목표를 채우는 측정이면 지금은 7단계 수준이고 상태는 그대로다`() {
        val ladder = journey(measurement(3_000.0, 1_200_000), thirtyToFive)
        val state = state(ladder, 5)
        val seventh = goalAt(ladder, 7)
        val eighth = goalAt(ladder, 8)
        // 30분 동안 7단계 목표 거리를 달렸고 8단계 목표에는 못 미친다.
        val distance = requireNotNull(seventh.distanceMeters) + 1.0
        assertTrue(distance < requireNotNull(eighth.distanceMeters))
        val before = state.copy()

        assertEquals(ReassessmentLevel.AtStage(7), rule.evaluate(ladder, state, measurement(distance, 1_800_000), null))
        assertEquals(before, state)
    }

    @Test
    fun `단계 목표와 정확히 같으면 그 단계를 채운 것이고 다른 시간으로 잰 측정은 VDOT로 견준다`() {
        val ladder = journey(measurement(3_000.0, 1_200_000), thirtyToFive)
        val sixth = goalAt(ladder, 6)
        assertEquals(
            ReassessmentLevel.AtStage(6),
            rule.evaluate(ladder, state(ladder, 3), measurement(requireNotNull(sixth.distanceMeters), 1_800_000), null),
        )

        // 20분 측정은 30분 예상 거리로 바꿔 견준다. 첫 여정을 만든 3km/20분은 0.9를 곱하지 않은 예상 4.41km라 1단계(3.97km)보다 높다.
        val level = rule.evaluate(ladder, state(ladder, 1), measurement(3_000.0, 1_200_000), null) as ReassessmentLevel.AtStage
        val predicted = Vdot.distanceMeters(Vdot.of(3_000.0, 1_200_000.0), 1_800_000.0)
        assertTrue(requireNotNull(goalAt(ladder, level.stageNumber).distanceMeters) <= predicted)
        if (level.stageNumber < ladder.maxStageNumber) {
            assertTrue(requireNotNull(goalAt(ladder, level.stageNumber + 1).distanceMeters) > predicted)
        }
    }

    @Test
    fun `수준은 여정 마지막 단계보다 높게 내지 않는다`() {
        val ladder = journey(measurement(3_000.0, 1_200_000), thirtyToFive)
        assertEquals(
            ReassessmentLevel.AtStage(ladder.maxStageNumber),
            rule.evaluate(ladder, state(ladder, 2), measurement(7_000.0, 1_800_000), null),
        )
    }

    @Test
    fun `측정값이 1단계보다 낮을 때만 측정 기준 새 여정을 제안한다`() {
        val ladder = journey(measurement(3_000.0, 1_200_000), thirtyToFive)
        val low = measurement(2_400.0, 1_200_000)
        val result = rule.evaluate(ladder, state(ladder, 4), low, null)

        val proposal = (result as ReassessmentLevel.BelowFirstStage).proposal
        assertEquals(journeyRules.firstJourney(low, thirtyToFive), proposal)
        // 첫 여정 규칙 그대로라 2.4km/20분은 30분 1단계 페이스가 걷기 기준보다 느려 버티기 여정을 제안한다(FR-036).
        assertEquals(JourneyKind.HOLD, proposal.kind)
        // 2.68km/20분은 30분 예상 3.95km로 1단계(3.97km)보다 낮지만 1단계 페이스(× 0.9 = 3.55km)는 걷기 기준보다 빠르다.
        val slightlyLow = measurement(2_680.0, 1_200_000)
        val extend = (rule.evaluate(ladder, state(ladder, 4), slightlyLow, null) as ReassessmentLevel.BelowFirstStage).proposal
        assertEquals(JourneyKind.EXTEND, extend.kind)
        assertTrue(requireNotNull(extend.firstStageGoal.distanceMeters) < requireNotNull(ladder.firstStageGoal.distanceMeters))
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), proposal.finalTarget)
    }

    @Test
    fun `줄이기 여정은 고정 거리 예상 기록과 단계 목표 기록을 견준다`() {
        val target = ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0), null)
        val ladder = journey(measurement(4_000.0, 1_560_000), target)
        assertEquals(JourneyKind.REDUCE, ladder.kind)
        val third = goalAt(ladder, 3)
        // 10km를 3단계 목표 기록에 달렸다.
        assertEquals(
            ReassessmentLevel.AtStage(3),
            rule.evaluate(ladder, state(ladder, 1), measurement(10_000.0, requireNotNull(third.targetTimeMs)), null),
        )
        val slower = measurement(10_000.0, requireNotNull(ladder.firstStageGoal.targetTimeMs) + 60_000)
        val below = rule.evaluate(ladder, state(ladder, 1), slower, null) as ReassessmentLevel.BelowFirstStage
        assertEquals(journeyRules.firstJourney(slower, target), below.proposal)
    }

    @Test
    fun `버티기 여정은 쉬지 않고 달린 시간으로 견주고 처음 달려요는 가장 긴 연속 구간을 쓴다`() {
        // 1.1km/10분 측정 → 버티기 9분 → 30분(spec US1-3).
        val ladder =
            journey(measurement(1_100.0, 600_000), ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000), null))
        assertEquals(JourneyKind.HOLD, ladder.kind)
        val fourth = requireNotNull(goalAt(ladder, 4).durationMs)
        val fifth = requireNotNull(goalAt(ladder, 5).durationMs)
        assertTrue(fourth < fifth)
        assertEquals(ReassessmentLevel.AtStage(4), rule.evaluate(ladder, state(ladder, 2), measurement(1_300.0, fourth), null))

        val walkRun = measurement(2_000.0, 1_200_000, AssessmentConfiguration.WALK_RUN)
        val segment = ContinuousSegment(durationMs = fifth, distanceMeters = 900.0)
        assertEquals(ReassessmentLevel.AtStage(5), rule.evaluate(ladder, state(ladder, 2), walkRun, segment))
        val short = ContinuousSegment(durationMs = 180_000, distanceMeters = 400.0)
        val below = rule.evaluate(ladder, state(ladder, 2), walkRun, short) as ReassessmentLevel.BelowFirstStage
        assertEquals(
            journeyRules.firstJourney(walkRun, ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000), null), short),
            below.proposal,
        )
        assertEquals(JourneyKind.HOLD, below.proposal.kind)
    }

    @Test
    fun `처음 달려요 연속 구간이 없거나 측정이 무효이거나 다른 여정이면 Validation이다`() {
        val ladder = journey(measurement(3_000.0, 1_200_000), thirtyToFive)
        val state = state(ladder, 3)
        val cases =
            listOf(
                Triple(ladder, state, measurement(3_000.0, 1_200_000, AssessmentConfiguration.WALK_RUN)) to
                    (ValidationCodes.REQUIRED to "longestContinuous"),
                Triple(ladder, state, measurement(3_000.0, 1_200_000).copy(valid = false)) to
                    (ValidationCodes.NOT_ALLOWED to "measurement.valid"),
                Triple(ladder, state.copy(ladderId = Id(UUID(0, 77))), measurement(3_000.0, 1_200_000)) to
                    (ValidationCodes.MISMATCH to "state.ladderId"),
                Triple(ladder, state, measurement(3_000.0, 1_200_000).copy(userId = Id(UUID(0, 99)))) to
                    (ValidationCodes.MISMATCH to "measurement.userId"),
                Triple(ladder, state, measurement(0.0, 1_200_000)) to (ValidationCodes.OUT_OF_RANGE to "measurement.distanceMeters"),
            )
        for ((input, expected) in cases) {
            val error = assertThrows(JourneyValidationException::class.java) { rule.evaluate(input.first, input.second, input.third, null) }
            assertEquals(expected.first, error.error.code)
            assertEquals(expected.second, error.error.field)
        }
    }

    private fun journey(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
    ): StageLadder {
        val preview = journeyRules.firstJourney(measurement, target)
        val clock =
            object : Clock {
                override fun now(): Instant = now.minusSeconds(86_400)

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
        return calculator.createJourney(
            plan = preview.plan,
            source = LadderSource.FIRST_ASSESSMENT,
            previous = null,
            finalTarget = preview.finalTarget,
            intermediateGoal = preview.intermediateGoal,
            basis = LadderBasis(owner, ladderReservationId = Id(UUID(0, 2)), basisMeasurementId = measurement.id),
            clock = clock,
        )
    }

    private fun goalAt(
        ladder: StageLadder,
        n: Int,
    ): Goal = requireNotNull(calculator.stepAt(ladder, n)).maintenanceGoal

    private fun state(
        ladder: StageLadder,
        current: Int,
    ): StageState {
        val step = requireNotNull(calculator.stepAt(ladder, current))
        return StageState(
            owner,
            current,
            now.minusSeconds(3_600),
            ladder.axis,
            step.maintenanceGoal,
            step.challengeGoal,
            step.paceRange,
            ladder.id,
            1,
            ladder.firstStageGoal,
            Id(UUID(0, 3)),
            0,
            LocalDate.parse("2026-11-02"),
            ladder.journeyId,
            ladder.kind,
        )
    }

    private fun measurement(
        distance: Double,
        sustainedMs: Long,
        configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
    ): MeasurementResult =
        MeasurementResult(
            id = Id(UUID(0, 3)),
            userId = owner,
            runId = Id(UUID(0, 4)),
            type = MeasurementType.REASSESSMENT,
            configuration = configuration,
            sustainedMs = sustainedMs,
            distanceMeters = distance,
            comfortablePaceSecPerKm = if (distance > 0.0) sustainedMs / distance else null,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = 3,
            valid = true,
            invalidReason = null,
            measuredAt = now,
            axis = Axis.DURATION,
            goal = null,
            estimatedTargetTimeMs = null,
        )
}
