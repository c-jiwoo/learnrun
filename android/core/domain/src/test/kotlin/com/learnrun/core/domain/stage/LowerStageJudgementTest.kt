package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T048: 낮은 단계의 불변 시작 목표로 완료를 인정하고 현재 진도는 보존한다(US3·FR-013·SC-007). */
class LowerStageJudgementTest {
    private val calculator = LadderCalculator()
    private val policy = SelectionPolicy(calculator)
    private val rule = JudgementRule(calculator = calculator)
    private val startedAt = Instant.parse("2026-10-19T00:00:00Z")
    private val finalizedAt = startedAt.plusSeconds(7200)
    private val week = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("Asia/Seoul")
    private val owner = id(1)

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `5단계 유지는 다음 도전 목표를 넘기고 report가 통과여도 6단계에서 승급하지 않는다`(axis: Axis) {
        val fixture = fixture(axis)
        val run = lowerRun(fixture, completed = true)

        assertExceedsNextGoal(fixture, run)
        assertEquals(true, run.report?.passed)
        assertLowerJudgement(fixture, run, recognized = true)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `5단계 유지의 명시적 미완료는 다음 도전 목표와 report 통과로 뒤집지 않는다`(axis: Axis) {
        val fixture = fixture(axis)
        val run = lowerRun(fixture, completed = false)

        assertExceedsNextGoal(fixture, run)
        assertEquals(true, run.report?.passed)
        assertLowerJudgement(fixture, run, recognized = false)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `저장된 완료는 낮은 단계의 이동량이 미달이고 report가 없어도 인정한다`(axis: Axis) {
        val fixture = fixture(axis)
        val run = lowerRun(fixture, completed = true)
        val shortRun =
            run.copy(
                tracking =
                    run.tracking.copy(
                        endedAt = startedAt.plusMillis(1_000L),
                        elapsedMs = 1_000L,
                        movingMs = 1_000L,
                        maxContinuousMovingMs = 1_000L,
                        durationGoalAchieved = false,
                        distanceMeters = 1.0,
                    ),
                report = null,
            )

        assertLowerJudgement(fixture, shortRun, recognized = true)
    }

    @Test
    fun `옛 시간 기록은 5단계 연속 달성을 쓰고 현재 6단계 목표로 다시 비교하지 않는다`() {
        val fixture = fixture(Axis.DURATION)
        val run = lowerRun(fixture, completed = null)
        assertEquals(1_200_000L, run.goalSnapshot.goal?.durationMs)
        assertEquals(1_320_000L, fixture.state.maintenanceGoal.durationMs)

        for (achieved in listOf(true, false, null)) {
            val legacyRun =
                run.copy(
                    tracking =
                        run.tracking.copy(
                            endedAt = startedAt.plusMillis(1_200_000L),
                            elapsedMs = 1_200_000L,
                            movingMs = 1_200_000L,
                            maxContinuousMovingMs = 1_200_000L,
                            durationGoalAchieved = achieved,
                        ),
                )
            assertLowerJudgement(fixture, legacyRun, recognized = achieved == true)
        }
    }

    @ParameterizedTest
    @CsvSource("2999.999, false", "3000.0, true", "3000.001, true")
    fun `옛 거리 기록은 현재 3300미터 대신 선택한 3000미터 경계로 완료를 정한다`(
        distanceMeters: Double,
        recognized: Boolean,
    ) {
        val fixture = fixture(Axis.DISTANCE)
        val run = lowerRun(fixture, completed = null)
        assertEquals(3_000.0, run.goalSnapshot.goal?.distanceMeters)
        assertEquals(3_300.0, fixture.state.maintenanceGoal.distanceMeters)

        assertLowerJudgement(fixture, run.copy(tracking = run.tracking.copy(distanceMeters = distanceMeters)), recognized)
    }

    @ParameterizedTest
    @CsvSource("4999.999, false", "5000.0, true", "5000.001, true")
    fun `옛 기록 줄이기는 5단계 목표 기록에 못 미쳐도 저장된 목표 거리로 완료를 정한다`(
        distanceMeters: Double,
        recognized: Boolean,
    ) {
        val fixture = fixture(Axis.RECORD)
        val run = lowerRun(fixture, completed = null)
        assertEquals(1_920_000L, run.goalSnapshot.goal?.targetTimeMs)
        assertEquals(1_860_000L, fixture.state.maintenanceGoal.targetTimeMs)
        val movingMs = 1_940_000L
        val legacyRun =
            run.copy(
                tracking =
                    run.tracking.copy(
                        endedAt = startedAt.plusMillis(movingMs),
                        elapsedMs = movingMs,
                        movingMs = movingMs,
                        maxContinuousMovingMs = movingMs,
                        distanceMeters = distanceMeters,
                        averagePaceSecPerKm = movingMs / distanceMeters,
                    ),
                report = null,
            )

        assertLowerJudgement(fixture, legacyRun, recognized)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `같은 낮은 단계 기록을 다시 받거나 최종 판정을 재적용해도 완료 수와 진도를 다시 바꾸지 않는다`(axis: Axis) {
        val fixture = fixture(axis)
        for (completed in listOf(true, false)) {
            val run = lowerRun(fixture, completed)
            val first = assertLowerJudgement(fixture, run, recognized = completed)
            val savedState = first.stageState ?: fixture.state
            val savedGuide = first.weeklyGuide ?: fixture.guide
            val laterContext = JudgementContext(fixture.ladder, savedGuide, finalizedAt.plusSeconds(3600))

            // guide에 이미 든 runId를 PENDING 상태로 다시 받아도 합집합은 한 번만 센다.
            val duplicate = rule.apply(savedState, run, laterContext)
            assertNull(duplicate.stageState)
            assertNull(duplicate.weeklyGuide)
            assertEquals(completed, duplicate.judgement.stageRunRecognized)
            assertFalse(duplicate.judgement.promotionApplied)

            val savedRun = run.copy(judgement = first.judgement)
            val replay = rule.apply(savedState, savedRun, laterContext)
            assertEquals(first.judgement, replay.judgement)
            assertNull(replay.stageState)
            assertNull(replay.weeklyGuide)
            assertEquals(if (completed) 2 else 1, savedGuide.completedRuns)
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `31단계부터 이어 붙인 사다리의 35단계 유지도 현재 36단계와 사다리 번호를 보존한다`(axis: Axis) {
        val fixture = fixture(axis, firstStage = 31)
        assertEquals(60, fixture.ladder.maxStageNumber)
        for (completed in listOf(true, false)) {
            val run = lowerRun(fixture, completed)
            assertEquals(36, run.start.currentStageNumber)
            assertEquals(35, run.start.selectedStageNumber)
            assertLowerJudgement(fixture, run, recognized = completed)
        }
    }

    private fun assertLowerJudgement(
        fixture: Fixture,
        run: RunRecord,
        recognized: Boolean,
    ): StageDecision {
        val before = run.copy(start = run.start.copy(), goalSnapshot = run.goalSnapshot.copy(), tracking = run.tracking.copy())
        val beforeLadder = fixture.ladder.copy()
        val decision = rule.apply(fixture.state, run, JudgementContext(fixture.ladder, fixture.guide, finalizedAt))
        val expectedGuide =
            if (recognized) {
                fixture.guide.copy(recognizedRunIds = fixture.guide.recognizedRunIds + run.id, updatedAt = finalizedAt)
            } else {
                fixture.guide
            }
        val updatedState = decision.stageState ?: fixture.state

        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, finalizedAt, false, recognized), decision.judgement)
        assertEquals(if (recognized) expectedGuide else null, decision.weeklyGuide)
        assertEquals(if (recognized) 2 else 1, expectedGuide.completedRuns)
        assertEquals(fixture.state.copy(weeklyCompletedRuns = expectedGuide.completedRuns), updatedState)
        if (!recognized) assertNull(decision.stageState)
        assertEquals(before, run, "판정은 시작 조건·목표·tracking·report를 바꾸지 않는다")
        assertEquals(beforeLadder, fixture.ladder)
        assertEquals(fixture.state.currentStageNumber, run.start.currentStageNumber)
        assertEquals(fixture.state.currentStageNumber - 1, run.start.selectedStageNumber)
        assertEquals(run.start.selectedStageNumber, run.goalSnapshot.stageNumber)
        assertEquals(fixture.ladder.id, run.goalSnapshot.ladderId)
        val selectedStep = requireNotNull(calculator.stepAt(fixture.ladder, fixture.state.currentStageNumber - 1))
        assertEquals(selectedStep.maintenanceGoal, run.goalSnapshot.goal)
        assertEquals(selectedStep.paceRange, run.start.targetPace)
        assertNull(run.start.challengeStageNumber)
        assertNull(run.start.challengeGoal)

        val next = resolve(fixture, updatedState, RunSelection(RunSlotKind.MAINTENANCE))
        assertEquals(updatedState.currentStageNumber, next.selectedStageNumber)
        assertEquals(fixture.state.maintenanceGoal, next.goal)
        return decision
    }

    private fun assertExceedsNextGoal(
        fixture: Fixture,
        run: RunRecord,
    ) {
        val nextGoal = requireNotNull(fixture.state.challengeGoal)
        when (fixture.ladder.axis) {
            Axis.DURATION -> {
                assertTrue(requireNotNull(run.tracking.maxContinuousMovingMs) > requireNotNull(nextGoal.durationMs))
            }

            Axis.DISTANCE -> {
                assertTrue(run.tracking.distanceMeters > requireNotNull(nextGoal.distanceMeters))
            }

            Axis.RECORD -> {
                assertTrue(run.tracking.distanceMeters >= requireNotNull(nextGoal.distanceMeters))
                assertTrue(run.tracking.movingMs < requireNotNull(nextGoal.targetTimeMs))
            }

            Axis.WEIGHT -> {
                error("체중 목표는 스테이지 축이 아니다")
            }
        }
    }

    private fun lowerRun(
        fixture: Fixture,
        completed: Boolean?,
    ): RunRecord {
        val target =
            resolve(
                fixture,
                fixture.state,
                RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(fixture.state.currentStageNumber - 1)),
            )
        val runId = id(100)
        val movingMs = if (target.axis == Axis.RECORD) 1_740_000L else 1_800_000L
        val endedAt = startedAt.plusMillis(movingMs)
        return RunRecord(
            id = runId,
            userId = owner,
            kind = RunKind.valueOf(target.kind.name),
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, target.goal, target.ladderId, target.selectedStageNumber, null, null),
            mode = RunMode.WATCH,
            startedAt = startedAt,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = target.axis,
                    targetDistanceMeters = target.targetDistanceMeters,
                    ladderId = target.ladderId,
                    currentStageNumber = target.currentStageNumber,
                    selectedStageNumber = target.selectedStageNumber,
                    challengeStageNumber = target.challengeStageNumber,
                    challengeGoal = target.challengeGoal,
                    targetPace = target.paceRange,
                    zoneId = zone,
                    localDate = week,
                    belongingWeek = week,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    autoPause = true,
                ),
            phonePosition = null,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = endedAt,
                    elapsedMs = movingMs,
                    movingMs = movingMs,
                    maxContinuousMovingMs = movingMs,
                    durationGoalAchieved = true,
                    distanceMeters = 5_000.0,
                    averagePaceSecPerKm = movingMs / 5_000.0,
                    completed = completed,
                ),
            report =
                Report(
                    perceivedExertion = null,
                    inRangeTimeRatio = 0.95,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = null,
                    passed = true,
                    calories = null,
                    targetDistanceMeasurement =
                        if (target.axis == Axis.RECORD) {
                            TargetDistanceMeasurement(runId, 5_000.0, movingMs, endedAt, endedAt, "report-1.0.0")
                        } else {
                            null
                        },
                    recommendation = null,
                    ruleVersion = "report-1.0.0",
                    improvement = null,
                    gapSource = null,
                    elevationProfile = null,
                ),
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun resolve(
        fixture: Fixture,
        state: StageState,
        selection: RunSelection,
    ) = when (val result = policy.resolve(state, fixture.ladder, selection, fixture.profile)) {
        is DomainResult.Success -> result.value
        is DomainResult.Failure -> throw AssertionError("선택 해석 실패: ${result.error}")
    }

    private fun fixture(
        axis: Axis,
        firstStage: Int = 1,
    ): Fixture {
        val firstGoal =
            when (axis) {
                Axis.DURATION -> Goal(axis, durationMs = 720_000L)
                Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
                Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val ladder =
            calculator.create(
                source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                firstGoal = firstGoal,
                firstPace = if (axis == Axis.RECORD) PaceRange(417.0, 447.0) else PaceRange(345.0, 375.0),
                firstStageNumber = firstStage,
                basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
                clock = FixedClock(startedAt.minusSeconds(86400), zone),
            )
        val current = requireNotNull(calculator.stepAt(ladder, firstStage + 5))
        val guide =
            WeeklyRunGuide(
                userId = owner,
                weekStart = week,
                zoneId = zone,
                weeklyFrequency = 3,
                axis = axis,
                slotKinds = WeeklyPlanner().slotKinds(3),
                recognizedRunIds = setOf(id(99)),
                lowerStageSuggestedAt = null,
                createdAt = startedAt,
                revision = 4,
                updatedAt = startedAt,
            )
        return Fixture(
            ladder = ladder,
            state =
                StageState(
                    userId = owner,
                    currentStageNumber = current.stageNumber,
                    reachedAt = startedAt.minusSeconds(3600),
                    axis = axis,
                    maintenanceGoal = current.maintenanceGoal,
                    challengeGoal = current.challengeGoal,
                    targetPace = current.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = firstStage,
                    firstStageGoal = ladder.firstStageGoal,
                    assessmentId = id(3),
                    weeklyCompletedRuns = guide.completedRuns,
                    belongingWeek = week,
                ),
            guide = guide,
            profile =
                UserProfile.initial(owner).copy(
                    experience = Experience.CURRENT,
                    continuousRunAnswerMinutes = 20,
                    axis = axis,
                    goal = firstGoal,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    weeklyFrequency = 3,
                ),
        )
    }

    private data class Fixture(
        val ladder: StageLadder,
        val state: StageState,
        val guide: WeeklyRunGuide,
        val profile: UserProfile,
    )

    private fun id(value: Long): Id = Id(UUID(0, value))
}
