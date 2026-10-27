package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.interval.IntervalSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.UUID

class IntervalJudgementTest {
    private val rule = JudgementRule()
    private val sample = IntervalSamples.completed()
    private val calculator = LadderCalculator()
    private val ladder =
        calculator.create(
            source = LadderSource.FIRST_ASSESSMENT,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            firstGoal = Goal(Axis.DURATION, durationMs = 16 * 60_000L),
            firstPace = IntervalSamples.STAGE_PACE,
            firstStageNumber = 1,
            basis = LadderBasis(sample.userId, ladderReservationId = id(1), basisMeasurementId = id(2)),
            clock = FixedClock(sample.startedAt, sample.start.zoneId),
        )
    private val step = requireNotNull(calculator.stepAt(ladder, IntervalSamples.STAGE_NUMBER))
    private val guide =
        WeeklyRunGuide(
            userId = sample.userId,
            weekStart = sample.start.belongingWeek,
            zoneId = sample.start.zoneId,
            weeklyFrequency = 3,
            axis = ladder.axis,
            slotKinds = WeeklyPlanner().slotKinds(3),
            recognizedRunIds = setOf(id(3)),
            lowerStageSuggestedAt = null,
            createdAt = sample.startedAt,
            revision = 0,
            updatedAt = sample.startedAt,
        )
    private val state =
        StageState(
            userId = sample.userId,
            currentStageNumber = step.stageNumber,
            reachedAt = sample.startedAt,
            axis = ladder.axis,
            maintenanceGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladderId = ladder.id,
            firstStageNumber = ladder.firstStageNumber,
            firstStageGoal = ladder.firstStageGoal,
            assessmentId = id(2),
            weeklyCompletedRuns = guide.completedRuns,
            belongingWeek = guide.weekStart,
        )
    private val now = requireNotNull(sample.endedAt).plusSeconds(60)

    @Test
    fun `007 계산기로 완료한 인터벌은 report 없이 유지 한 회로 인정하고 자체 통과로 승급하지 않는다`() {
        val run = intervalRun(sample)
        assertTrue(run.tracking.completed == true)
        assertTrue(run.tracking.intervalSummary?.passed == true)
        assertNull(run.report)

        assertRecognized(run, completed = true)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `tracking 완료값은 반대인 인터벌 요약과 통과 report보다 우선한다`(completed: Boolean) {
        val source = if (completed) IntervalSamples.unfinished() else sample
        val run = intervalRun(source).let { it.copy(tracking = it.tracking.copy(completed = completed), report = passedReport()) }
        assertEquals(!completed, run.tracking.intervalSummary?.completed)
        assertTrue(run.report?.passed == true)

        assertRecognized(run, completed)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [false])
    fun `완료한 인터벌은 자체 통과가 false거나 미정이어도 완료로 인정한다`(passed: Boolean?) {
        val run = intervalRun(sample)
        val summary = requireNotNull(run.tracking.intervalSummary).copy(passed = passed)

        assertRecognized(run.copy(tracking = run.tracking.copy(intervalSummary = summary)), completed = true)
    }

    @Test
    fun `007의 미완료 인터벌은 통과 report가 와도 횟수와 승급에 넣지 않는다`() {
        val run = intervalRun(IntervalSamples.unfinished()).copy(report = passedReport())
        assertFalse(requireNotNull(run.tracking.completed))

        assertRecognized(run, completed = false)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `옛 인터벌은 tracking 완료값이 없으면 007에 저장된 요약의 완료값으로 판정한다`(completed: Boolean) {
        val source = if (completed) sample else IntervalSamples.unfinished()
        val run = intervalRun(source)
        assertEquals(completed, run.tracking.intervalSummary?.completed)

        assertRecognized(run.copy(tracking = run.tracking.copy(completed = null)), completed)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `두 완료값이 모두 없으면 종료 구간과 목표 이동량과 통과 report로 추정하지 않고 보류한다`(hasSummary: Boolean) {
        val run = intervalRun(sample).copy(report = passedReport())
        val tracking =
            run.tracking.copy(
                completed = null,
                intervalSummary =
                    run.tracking.intervalSummary
                        ?.copy(completed = null)
                        .takeIf { hasSummary },
                durationGoalAchieved = true,
            )
        assertTrue(requireNotNull(tracking.intervals).all { it.endedAt != null })
        val result = rule.apply(state, run.copy(tracking = tracking), JudgementContext(ladder, guide, now))

        assertEquals(Judgement.initial(), result.judgement)
        assertNull(result.stageState)
        assertNull(result.weeklyGuide)
    }

    @Test
    fun `같은 인터벌의 재판정은 완료 수를 중복으로 늘리지 않는다`() {
        val run = intervalRun(sample)
        val result = rule.apply(state, run, JudgementContext(ladder, guide, now))
        val countedState = requireNotNull(result.stageState)
        val countedGuide = requireNotNull(result.weeklyGuide)
        assertEquals(guide.completedRuns + 1, countedGuide.completedRuns)

        for (judgement in listOf(result.judgement, Judgement.initial())) {
            val replay =
                rule.apply(countedState, run.copy(judgement = judgement), JudgementContext(ladder, countedGuide, now.plusSeconds(60)))

            assertEquals(JudgementStatus.NOT_APPLICABLE, replay.judgement.status)
            assertTrue(replay.judgement.stageRunRecognized == true)
            assertFalse(replay.judgement.promotionApplied)
            assertNull(replay.stageState)
            assertNull(replay.weeklyGuide)
        }
    }

    @Test
    fun `늦게 온 인터벌 완료는 저장된 소속 주에만 더하고 이번 주 완료 수와 단계는 바꾸지 않는다`() {
        val run = intervalRun(sample)
        val current = state.copy(belongingWeek = guide.weekStart.plusWeeks(1), weeklyCompletedRuns = 0)
        val finalizedAt = now.plusSeconds(7 * 24 * 3600L)
        val result = rule.apply(current, run, JudgementContext(ladder, guide, finalizedAt))

        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, finalizedAt, false, true), result.judgement)
        assertEquals(guide.copy(recognizedRunIds = guide.recognizedRunIds + run.id, updatedAt = finalizedAt), result.weeklyGuide)
        assertNull(result.stageState)

        val wrongWeek = guide.copy(weekStart = current.belongingWeek, recognizedRunIds = emptySet())
        val wrong = rule.apply(current, run, JudgementContext(ladder, wrongWeek, finalizedAt))
        assertNull(wrong.weeklyGuide)
        assertNull(wrong.stageState)
    }

    private fun assertRecognized(
        run: RunRecord,
        completed: Boolean,
    ) {
        val before = run.copy(tracking = run.tracking.copy(), start = run.start.copy(), goalSnapshot = run.goalSnapshot.copy())
        val result = rule.apply(state, run, JudgementContext(ladder, guide, now))

        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, now, false, completed), result.judgement)
        if (completed) {
            assertEquals(state.copy(weeklyCompletedRuns = guide.completedRuns + 1), result.stageState)
            assertEquals(guide.copy(recognizedRunIds = guide.recognizedRunIds + run.id, updatedAt = now), result.weeklyGuide)
        } else {
            assertNull(result.stageState)
            assertNull(result.weeklyGuide)
        }
        assertEquals(before, run, "시작 조건·목표·007 완료값과 자체 판정은 바꾸지 않는다")
    }

    private fun intervalRun(source: RunRecord): RunRecord =
        source.copy(
            start = source.start.copy(ladderId = ladder.id),
            goalSnapshot = source.goalSnapshot.copy(ladderId = ladder.id),
        )

    private fun passedReport(): Report =
        Report(
            perceivedExertion = null,
            inRangeTimeRatio = 1.0,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = true,
            calories = null,
            targetDistanceMeasurement = null,
            recommendation = null,
            ruleVersion = "report-1.0.0",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
        )

    private fun id(value: Long): Id = Id(UUID(0, value))
}
