package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T117: 결과 수준 안내(FR-038, research §14). 004는 계산만 하고 저장하지 않는다. */
class ResultLevelRuleTest {
    private val calculator = LadderCalculator()
    private val rule = ResultLevelRule()
    private val epoch = Instant.parse("2026-10-19T00:00:00Z")
    private val week = LocalDate.parse("2026-10-19")
    private val zone = ZoneId.of("Asia/Seoul")
    private val owner = id(1)

    // 늘리기 30분 1단계 3.97km, 최종 목표 없음: 2단계 4.10km, 3단계 4.22km(US2-1·US2-12).
    private val extend = journey(JourneyKind.EXTEND, extendGoal(3_970.0), journeyGoal = null, pace = PaceRange(438.0, 468.0))

    @Test
    fun `2단계 도전을 고정 시간 안 4_25km로 통과하면 새 현재 2보다 높은 3단계 수준을 안내한다`() {
        // US2-12: 승급은 도전 대상(2)까지만 하고 3단계는 문구로만 안내한다.
        assertEquals(extendGoal(4_100.0), step(extend, 2).maintenanceGoal)
        assertEquals(extendGoal(4_220.0), step(extend, 3).maintenanceGoal)
        val run = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 2, JudgementStatus.PASSED, fixedTimeDistance = 4_250.0)

        val guide = rule.evaluate(extend, state(extend, 2), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(3, guide.levelStageNumber)
        assertEquals(ResultLevelBasis(distanceMeters = 4_250.0), guide.basis)
        assertEquals(LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 3), guide.toLevelGuidance())
    }

    @Test
    fun `도전에 실패했고 수준이 현재 이하이면 다시 도전을 안내한다`() {
        // US2-11·US2-13: 30분을 채웠지만 4.05km라 2단계(4.10km) 실패, 수준은 1단계다.
        val run = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 2, JudgementStatus.FAILED, fixedTimeDistance = 4_050.0)

        val guide = rule.evaluate(extend, state(extend, 1), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.TRY_AGAIN, guide.kind)
        assertNull(guide.levelStageNumber)
        assertEquals(ResultLevelBasis(distanceMeters = 4_050.0), guide.basis)
        assertEquals(LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null), guide.toLevelGuidance())
    }

    @Test
    fun `1단계 목표도 채우지 못한 실패나 실측 값이 없는 실패도 다시 도전을 안내한다`() {
        val belowFirst = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 2, JudgementStatus.FAILED, fixedTimeDistance = 3_900.0)
        val noMeasurement = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 2, JudgementStatus.FAILED, fixedTimeDistance = null)

        assertEquals(ResultLevelKind.TRY_AGAIN, rule.evaluate(extend, state(extend, 1), belowFirst, paceCriteriaMet = true).kind)
        val missing = rule.evaluate(extend, state(extend, 1), noMeasurement, paceCriteriaMet = true)
        assertEquals(ResultLevelKind.TRY_AGAIN, missing.kind)
        assertNull(missing.basis)
    }

    @Test
    fun `도전에 실패해도 수준이 현재보다 높으면 높은 단계 수준을 안내한다`() {
        // 3단계(4.22km) 도전에 실패했지만 4.15km는 2단계(4.10km)를 채운다.
        val run = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 3, JudgementStatus.FAILED, fixedTimeDistance = 4_150.0)

        val guide = rule.evaluate(extend, state(extend, 1), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(2, guide.levelStageNumber)
    }

    @Test
    fun `009 FR-003 기준을 통과하지 못하면 실패와 높은 수준 모두 안내하지 않는다`() {
        val failed = run(extend, RunKind.CHALLENGE, startStage = 1, stage = 2, JudgementStatus.FAILED, fixedTimeDistance = 4_050.0)
        val higher = maintain(extend, 1, fixedTimeDistance = 4_250.0)

        for (input in listOf(failed, higher)) {
            val guide = rule.evaluate(extend, state(extend, 1), input, paceCriteriaMet = false)
            assertEquals(ResultLevelKind.NONE, guide.kind, "${input.kind}")
            assertNull(guide.levelStageNumber)
            assertNull(guide.toLevelGuidance())
        }
    }

    @Test
    fun `기록 유지 러닝도 같은 계산으로 높은 수준만 안내하고 실패 안내는 하지 않는다`() {
        val higher = maintain(extend, 1, fixedTimeDistance = 4_250.0)
        val same = maintain(extend, 1, fixedTimeDistance = 3_990.0)

        val guide = rule.evaluate(extend, state(extend, 1), higher, paceCriteriaMet = true)
        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(3, guide.levelStageNumber)
        assertEquals(ResultLevelKind.NONE, rule.evaluate(extend, state(extend, 1), same, paceCriteriaMet = true).kind)
    }

    @Test
    fun `수준은 여정 마지막 단계를 넘지 않는다`() {
        val toFive = journey(JourneyKind.EXTEND, extendGoal(3_970.0), journeyGoal = extendGoal(5_000.0), pace = PaceRange(438.0, 468.0))
        assertEquals(19, toFive.maxStageNumber)
        val run = maintain(toFive, 18, fixedTimeDistance = 6_000.0)

        val guide = rule.evaluate(toFive, state(toFive, 18), run, paceCriteriaMet = true)
        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(19, guide.levelStageNumber)

        val atLast = maintain(toFive, 19, fixedTimeDistance = 6_000.0)
        assertEquals(ResultLevelKind.NONE, rule.evaluate(toFive, state(toFive, 19), atLast, paceCriteriaMet = true).kind)
    }

    @Test
    fun `줄이기는 목표 거리 실측 기록이 목표 기록 이하인 가장 높은 단계가 수준이다`() {
        val reduce =
            journey(
                JourneyKind.REDUCE,
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000L),
                journeyGoal = null,
                pace = PaceRange(441.0, 471.0),
            )
        val second = requireNotNull(step(reduce, 2).maintenanceGoal.targetTimeMs)
        val third = requireNotNull(step(reduce, 3).maintenanceGoal.targetTimeMs)
        assertEquals(4_411_000L, second)
        val record = (second + third) / 2
        val run = maintain(reduce, 1, targetDistanceMovingMs = record)

        val guide = rule.evaluate(reduce, state(reduce, 1), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(2, guide.levelStageNumber)
        assertEquals(ResultLevelBasis(durationMs = record), guide.basis)
        val exact = maintain(reduce, 1, targetDistanceMovingMs = third)
        assertEquals(3, rule.evaluate(reduce, state(reduce, 1), exact, paceCriteriaMet = true).levelStageNumber)
    }

    @Test
    fun `시간 버티기는 최대 연속 이동 시간으로 수준을 정한다`() {
        val hold = journey(JourneyKind.HOLD, Goal(Axis.DURATION, durationMs = 540_000L), Goal(Axis.DURATION, durationMs = 1_800_000L))
        assertEquals(Goal(Axis.DURATION, durationMs = 577_000L), step(hold, 2).maintenanceGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 615_000L), step(hold, 3).maintenanceGoal)
        val run = maintain(hold, 1, continuousMs = 600_000L)

        val guide = rule.evaluate(hold, state(hold, 1), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(2, guide.levelStageNumber)
        assertEquals(ResultLevelBasis(durationMs = 600_000L), guide.basis)
    }

    @Test
    fun `거리 버티기는 쉬지 않고 이어 간 거리로 수준을 정하고 총 거리는 보지 않는다`() {
        val hold = journey(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 900.0), Goal(Axis.DISTANCE, distanceMeters = 3_000.0))
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 960.0), step(hold, 2).maintenanceGoal)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 1_020.0), step(hold, 3).maintenanceGoal)
        val run =
            run(
                hold,
                RunKind.CHALLENGE,
                startStage = 1,
                stage = 3,
                JudgementStatus.FAILED,
                continuousMeters = 1_000.0,
                totalMeters = 3_000.0,
            )

        val guide = rule.evaluate(hold, state(hold, 1), run, paceCriteriaMet = true)

        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, guide.kind)
        assertEquals(2, guide.levelStageNumber)
        assertEquals(ResultLevelBasis(distanceMeters = 1_000.0), guide.basis)
    }

    @Test
    fun `다른 여정 기록과 측정과 이전 규칙 사다리에는 안내하지 않는다`() {
        val other = maintain(extend, 1, fixedTimeDistance = 4_250.0)
        val otherJourney = other.copy(start = other.start.copy(journeyId = id(89)))
        val assessment = other.copy(kind = RunKind.ASSESSMENT)

        assertEquals(ResultLevelKind.NONE, rule.evaluate(extend, state(extend, 1), otherJourney, paceCriteriaMet = true).kind)
        assertEquals(ResultLevelKind.NONE, rule.evaluate(extend, state(extend, 1), assessment, paceCriteriaMet = true).kind)
        val otherState = state(extend, 1).copy(journeyId = id(89))
        assertEquals(ResultLevelKind.NONE, rule.evaluate(extend, otherState, other, paceCriteriaMet = true).kind)

        val legacy =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = Goal(Axis.DURATION, durationMs = 720_000L),
                firstPace = PaceRange(345.0, 375.0),
                firstStageNumber = 1,
                basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
                clock = clock(),
            )
        val legacyRun =
            other.copy(
                start = other.start.copy(ladderId = legacy.id, journeyId = null, journeyKind = null, stageRuleVersion = null),
                goalSnapshot = other.goalSnapshot.copy(ladderId = legacy.id),
            )
        assertEquals(ResultLevelKind.NONE, rule.evaluate(legacy, state(legacy, 1), legacyRun, paceCriteriaMet = true).kind)
    }

    private fun step(
        ladder: StageLadder,
        n: Int,
    ) = requireNotNull(calculator.stepAt(ladder, n))

    private fun extendGoal(distance: Double) = Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = distance)

    private fun journey(
        kind: JourneyKind,
        first: Goal,
        journeyGoal: Goal?,
        pace: PaceRange = PaceRange(600.0, 630.0),
    ): StageLadder {
        val plan =
            calculator.create(
                JourneyLadderInput(
                    kind = kind,
                    axis = first.axis,
                    fixedDurationMs = if (first.axis == Axis.DURATION) (journeyGoal ?: first).durationMs else null,
                    targetDistanceMeters = if (first.axis == Axis.DISTANCE) (journeyGoal ?: first).distanceMeters else null,
                    firstStageGoal = first,
                    journeyGoal = journeyGoal,
                    firstPaceRange = pace,
                ),
            )
        return calculator.createJourney(
            plan = plan,
            source = LadderSource.FIRST_ASSESSMENT,
            previous = null,
            finalTarget = journeyGoal,
            intermediateGoal = false,
            basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
            clock = clock(),
        )
    }

    private fun clock(): Clock =
        object : Clock {
            override fun now() = epoch

            override fun zoneId() = zone
        }

    private fun state(
        ladder: StageLadder,
        current: Int,
    ): StageState {
        val step = step(ladder, current)
        return StageState(
            userId = owner,
            currentStageNumber = current,
            reachedAt = epoch,
            axis = ladder.axis,
            maintenanceGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladderId = ladder.id,
            firstStageNumber = ladder.firstStageNumber,
            firstStageGoal = ladder.firstStageGoal,
            assessmentId = id(3),
            weeklyCompletedRuns = 0,
            belongingWeek = week,
            journeyId = ladder.journeyId,
            journeyKind = ladder.kind,
        )
    }

    private fun maintain(
        ladder: StageLadder,
        stage: Int,
        fixedTimeDistance: Double? = null,
        targetDistanceMovingMs: Long? = null,
        continuousMs: Long? = null,
    ): RunRecord =
        run(
            ladder,
            RunKind.MAINTENANCE,
            startStage = stage,
            stage = stage,
            JudgementStatus.NOT_APPLICABLE,
            fixedTimeDistance = fixedTimeDistance,
            targetDistanceMovingMs = targetDistanceMovingMs,
            continuousMs = continuousMs,
        )

    private fun run(
        ladder: StageLadder,
        kind: RunKind,
        startStage: Int,
        stage: Int,
        status: JudgementStatus,
        fixedTimeDistance: Double? = null,
        targetDistanceMovingMs: Long? = null,
        continuousMs: Long? = null,
        continuousMeters: Double? = null,
        totalMeters: Double? = null,
    ): RunRecord {
        val runId = id(101)
        val goalStep = step(ladder, stage)
        val goal = goalStep.maintenanceGoal
        val challenge = kind == RunKind.CHALLENGE
        val movingMs = goal.durationMs ?: goal.targetTimeMs ?: 1_200_000L
        val endedAt = epoch.plusMillis(movingMs)
        val start =
            RunStartSnapshot(
                runId = runId,
                axis = ladder.axis,
                targetDistanceMeters = ladder.targetDistanceMeters,
                ladderId = ladder.id,
                currentStageNumber = startStage,
                selectedStageNumber = if (challenge) startStage else stage,
                challengeStageNumber = if (challenge) stage else null,
                challengeGoal = if (challenge) goal else null,
                targetPace = goalStep.paceRange,
                zoneId = zone,
                localDate = week,
                belongingWeek = week,
                weightKg = 65.0,
                weightSource = WeightSource.DEFAULT,
                aiConsentId = null,
                trainingConsentId = null,
                journeyId = ladder.journeyId,
                journeyKind = ladder.kind,
                stageRuleVersion = ladder.ruleVersion.takeIf { ladder.isJourney },
            )
        return RunRecord(
            id = runId,
            userId = owner,
            kind = kind,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, ladder.id, stage, null, null),
            mode = RunMode.WATCH,
            startedAt = epoch,
            start = start,
            phonePosition = null,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = endedAt,
                    completed = true,
                    movingMs = maxOf(movingMs, continuousMs ?: 0L),
                    elapsedMs = maxOf(movingMs, continuousMs ?: 0L),
                    maxContinuousMovingMs = continuousMs,
                    maxContinuousDistanceMeters = continuousMeters,
                    distanceMeters = totalMeters ?: fixedTimeDistance ?: maxOf(goal.distanceMeters ?: 3_000.0, continuousMeters ?: 0.0),
                ),
            report =
                Report(
                    perceivedExertion = null,
                    inRangeTimeRatio = 0.8,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = null,
                    passed = status == JudgementStatus.PASSED,
                    calories = null,
                    targetDistanceMeasurement =
                        targetDistanceMovingMs?.let {
                            TargetDistanceMeasurement(runId, requireNotNull(goal.distanceMeters), it, endedAt, endedAt, "report-1.0.0")
                        },
                    recommendation = null,
                    ruleVersion = "report-1.0.0",
                    improvement = null,
                    gapSource = null,
                    elevationProfile = null,
                    fixedTimeDistanceMeasurement =
                        fixedTimeDistance?.let {
                            FixedTimeDistanceMeasurement(runId, requireNotNull(goal.durationMs), it, endedAt, endedAt, "report-1.0.0")
                        },
                ),
            judgement =
                if (status == JudgementStatus.PENDING) {
                    Judgement.initial()
                } else {
                    Judgement(status, endedAt, status == JudgementStatus.PASSED, true)
                },
            syncState = SyncState.PENDING,
        )
    }

    private fun id(value: Long): Id = Id(UUID(0, value))
}
