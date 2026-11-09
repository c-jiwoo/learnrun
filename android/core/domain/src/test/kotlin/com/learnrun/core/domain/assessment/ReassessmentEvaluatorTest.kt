package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.Clock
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
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReassessmentLevel
import com.learnrun.core.domain.stage.ReassessmentLevelRule
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * T105: 재측정 결과는 004 [ReassessmentLevelRule] 결과를 옮기기만 한다(FR-019, US3 AS4·AS5).
 * 수준 계산 수치(0.9 없는 VDOT 환산, 버티기는 쉬지 않고 달린 시간·거리)는 004 ReassessmentLevelRuleTest가 맡는다.
 */
class ReassessmentEvaluatorTest {
    private val journeyRules = DefaultJourneyRules()
    private val calculator = LadderCalculator()
    private val owner = Id(UUID(0, 1))
    private val now = Instant.parse("2026-11-09T00:00:00Z")
    private val target = ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), null)
    private val ladder = journey(measurement(3_000.0, 1_200_000))
    private val state = state(ladder, 5)

    // 받은 입력을 기록하고 정해 둔 수준을 돌려주는 004 규칙 대역.
    private class FakeLevelRule(
        private val level: ReassessmentLevel,
    ) : ReassessmentLevelRule {
        var longest: ContinuousSegment? = null
        var calls = 0

        override fun evaluate(
            ladder: StageLadder,
            state: StageState,
            measurement: MeasurementResult,
            longestContinuous: ContinuousSegment?,
        ): ReassessmentLevel {
            calls++
            longest = longestContinuous
            return level
        }
    }

    @Test
    fun `004가 7단계 수준이라고 하면 Level(7)이고 스테이지 상태는 그대로다`() {
        val before = state.copy()
        val rule = FakeLevelRule(ReassessmentLevel.AtStage(7))

        val outcome = ReassessmentEvaluator.evaluate(measurement(3_500.0, 1_800_000), computation(3_500.0, 1_800_000), ladder, state, rule)

        assertEquals(ReassessmentOutcome.Level(7), outcome)
        assertEquals(before, state)
        assertEquals(1, rule.calls)
    }

    @Test
    fun `1단계보다 낮으면 004 미리보기에 이유 한 줄을 붙여 새 여정을 제안한다`() {
        val low = measurement(1_100.0, 600_000)
        val preview = journeyRules.firstJourney(low, target)
        val rule = FakeLevelRule(ReassessmentLevel.BelowFirstStage(preview))

        val outcome =
            ReassessmentEvaluator.evaluate(
                low,
                computation(1_100.0, 600_000),
                ladder,
                state,
                rule,
            ) as ReassessmentOutcome.ProposeNewJourney

        val recommendation = outcome.recommendation
        assertEquals(preview.kind, recommendation.kind)
        assertEquals(JourneyKind.HOLD, recommendation.kind)
        assertEquals(preview.fixedGoal, recommendation.fixedValue)
        assertEquals(preview.finalTarget, recommendation.finalTarget)
        assertEquals(preview.firstStageGoal, recommendation.firstGoal)
        assertEquals(preview.firstPaceRange, recommendation.pace)
        assertEquals(preview.intermediateOptions, recommendation.intermediateOptions)
        assertEquals("10분을 쉬지 않고 달렸으니 9분부터 늘려 가요", recommendation.reason)
    }

    @Test
    fun `체감 강도가 달라도 결과가 같다`() {
        val rule = FakeLevelRule(ReassessmentLevel.AtStage(3))
        val easy = measurement(3_500.0, 1_800_000).copy(perceivedExertion = 1)
        val hard = easy.copy(perceivedExertion = 5)

        assertEquals(
            ReassessmentEvaluator.evaluate(easy, computation(3_500.0, 1_800_000), ladder, state, rule),
            ReassessmentEvaluator.evaluate(hard, computation(3_500.0, 1_800_000), ladder, state, rule),
        )
    }

    @Test
    fun `편한 페이스 측정은 가장 긴 연속 구간을 넘기지 않는다`() {
        val rule = FakeLevelRule(ReassessmentLevel.AtStage(2))

        ReassessmentEvaluator.evaluate(measurement(3_500.0, 1_800_000), computation(3_500.0, 1_800_000), ladder, state, rule)

        assertNull(rule.longest)
    }

    @Test
    fun `무효 측정은 받지 않는다`() {
        val invalid = measurement(200.0, 120_000).copy(valid = false, invalidReason = "SHORT_MOVING_TIME")

        assertThrows<IllegalArgumentException> {
            ReassessmentEvaluator.evaluate(invalid, computation(200.0, 120_000), ladder, state, FakeLevelRule(ReassessmentLevel.AtStage(1)))
        }
    }

    private fun computation(
        distance: Double,
        sustainedMs: Long,
    ) = MeasurementComputation(
        sustainedMs = sustainedMs,
        distanceMeters = distance,
        comfortablePaceSecPerKm = sustainedMs / distance,
        endReason = MeasurementEndReason.USER,
        valid = true,
        invalidReason = null,
        estimatedTargetTimeMs = null,
    )

    private fun journey(measurement: MeasurementResult): StageLadder {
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
    ): MeasurementResult =
        MeasurementResult(
            id = Id(UUID(0, 3)),
            userId = owner,
            runId = Id(UUID(0, 4)),
            type = MeasurementType.REASSESSMENT,
            configuration = AssessmentConfiguration.COMFORTABLE,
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
