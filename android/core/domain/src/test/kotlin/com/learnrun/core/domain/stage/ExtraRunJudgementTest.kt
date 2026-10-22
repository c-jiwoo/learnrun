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
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T052: 추가 달리기·측정 제외·미완료와 소속 주를 실제 규칙으로 검사한다(FR-015~017·026·027). */
class ExtraRunJudgementTest {
    private val calculator = LadderCalculator()
    private val policy = SelectionPolicy(calculator)
    private val planner = WeeklyPlanner()
    private val rule = JudgementRule(calculator = calculator)
    private val epoch = Instant.parse("2026-10-19T00:00:00Z")
    private val finalizedAt = epoch.plusSeconds(7200)
    private val week = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("Asia/Seoul")
    private val owner = id(1)

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `주 3회 뒤 네 번째와 다섯 번째도 도전을 선택해 각각 한 번 승급하고 실제 횟수를 센다`(axis: Axis) {
        for (firstStage in listOf(1, 31)) {
            val fixture = fixture(axis, firstStage)
            var state = fixture.state
            var guide = fixture.guide
            for (runNumber in 100L..101L) {
                val beforeStage = state.currentStageNumber
                assertEquals(RunSlotKind.MAINTENANCE, planner.nextDefaultKind(3, guide.completedRuns))
                assertEquals(guide.completedRuns + 1, planner.nextSlotIndex(guide.completedRuns))
                val run = stageRun(fixture, state, runNumber = runNumber, startedAt = epoch.plusSeconds((runNumber - 100) * 7200))
                assertEquals(beforeStage + 1, run.start.challengeStageNumber)
                val now = requireNotNull(run.endedAt).plusSeconds(60)
                val result = apply(fixture, run, state, guide, now)
                val promoted = requireNotNull(calculator.stepAt(fixture.ladder, beforeStage + 1))
                val expectedGuide = guide.copy(recognizedRunIds = guide.recognizedRunIds + run.id, updatedAt = now)
                val expectedState =
                    state.copy(
                        currentStageNumber = beforeStage + 1,
                        reachedAt = now,
                        maintenanceGoal = promoted.maintenanceGoal,
                        challengeGoal = promoted.challengeGoal,
                        targetPace = promoted.paceRange,
                        weeklyCompletedRuns = expectedGuide.completedRuns,
                    )

                assertEquals(Judgement(JudgementStatus.PASSED, now, true, true), result.judgement)
                assertEquals(expectedState, result.stageState)
                assertEquals(expectedGuide, result.weeklyGuide)
                assertEquals((runNumber - 96).toInt(), expectedGuide.completedRuns)
                assertEquals(run.goalSnapshot.goal, expectedState.maintenanceGoal)
                assertEquals(beforeStage, run.start.currentStageNumber)
                assertEquals(beforeStage, run.start.selectedStageNumber)

                val replay = apply(fixture, run.copy(judgement = result.judgement), expectedState, expectedGuide, now.plusSeconds(3600))
                assertEquals(result.judgement, replay.judgement)
                assertNull(replay.stageState)
                assertNull(replay.weeklyGuide)
                val duplicate = apply(fixture, run, expectedState, expectedGuide, now.plusSeconds(3600))
                assertTrue(duplicate.judgement.stageRunRecognized == true)
                assertFalse(duplicate.judgement.promotionApplied)
                assertNull(duplicate.stageState)
                assertNull(duplicate.weeklyGuide)
                state = expectedState
                guide = expectedGuide
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `완료한 추가 도전 실패는 횟수를 깎지 않고 다음 추가 도전 통과로 즉시 승급한다`(axis: Axis) {
        val fixture = fixture(axis)
        val failedRun = stageRun(fixture)
        val failed = failedRun.copy(report = requireNotNull(failedRun.report).copy(passed = false))
        val failure = apply(fixture, failed)
        val countedFailure = fixture.guide.copy(recognizedRunIds = fixture.guide.recognizedRunIds + failed.id, updatedAt = finalizedAt)
        val unchangedStage = fixture.state.copy(weeklyCompletedRuns = 4)
        assertEquals(Judgement(JudgementStatus.FAILED, finalizedAt, false, true), failure.judgement)
        assertEquals(unchangedStage, failure.stageState)
        assertEquals(countedFailure, failure.weeklyGuide)

        val retry = stageRun(fixture, unchangedStage, runNumber = 101, startedAt = finalizedAt.plusSeconds(60))
        assertEquals(failed.start.challengeStageNumber, retry.start.challengeStageNumber)
        val now = requireNotNull(retry.endedAt).plusSeconds(60)
        val success = apply(fixture, retry, unchangedStage, countedFailure, now)
        assertEquals(Judgement(JudgementStatus.PASSED, now, true, true), success.judgement)
        assertEquals(6, requireNotNull(success.stageState).currentStageNumber)
        assertEquals(now, requireNotNull(success.stageState).reachedAt)
        assertEquals(5, requireNotNull(success.stageState).weeklyCompletedRuns)
        assertEquals(countedFailure.recognizedRunIds + retry.id, requireNotNull(success.weeklyGuide).recognizedRunIds)
        assertEquals(retry.goalSnapshot.goal, requireNotNull(success.stageState).maintenanceGoal)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `추가 기록 유지도 report 없이 완료 수 4로 인정하고 현재 단계는 유지한다`(axis: Axis) {
        val fixture = fixture(axis)
        val run = stageRun(fixture, kind = RunSlotKind.MAINTENANCE).copy(report = null)
        val result = apply(fixture, run)
        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, finalizedAt, false, true), result.judgement)
        assertEquals(fixture.state.copy(weeklyCompletedRuns = 4), result.stageState)
        assertEquals(
            fixture.guide.copy(recognizedRunIds = fixture.guide.recognizedRunIds + run.id, updatedAt = finalizedAt),
            result.weeklyGuide,
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `첫 측정과 재측정은 완료 true와 통과 report가 있어도 횟수와 승급에서 제외한다`(hasStage: Boolean) {
        val fixture = fixture(Axis.DURATION)
        val base = stageRun(fixture)
        val assessment =
            base.copy(
                kind = RunKind.ASSESSMENT,
                goalSnapshot = GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, AssessmentConfiguration.COMFORTABLE, 3_600_000L),
                start =
                    base.start.copy(
                        ladderId = null,
                        currentStageNumber = null,
                        selectedStageNumber = null,
                        challengeStageNumber = null,
                        challengeGoal = null,
                        targetPace = null,
                    ),
            )
        assertEquals(true, assessment.tracking.completed)
        assertEquals(true, assessment.report?.passed)
        val result =
            apply(
                fixture,
                assessment,
                state = fixture.state.takeIf { hasStage },
                guide = fixture.guide.takeIf { hasStage },
            )
        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, finalizedAt, false, false), result.judgement)
        assertNull(result.stageState)
        assertNull(result.weeklyGuide)
    }

    @ParameterizedTest
    @EnumSource(value = RunKind::class, names = ["MAINTENANCE", "CHALLENGE"])
    fun `앱 종료 등으로 끝나지 않은 추가 달리기는 완료값과 report에 관계없이 판정을 보류한다`(kind: RunKind) {
        val fixture = fixture(Axis.DURATION)
        val base = stageRun(fixture, kind = RunSlotKind.valueOf(kind.name))
        for (completed in listOf(true, false, null)) {
            val unfinished = base.copy(tracking = base.tracking.copy(endedAt = null, completed = completed))
            val result = apply(fixture, unfinished)
            assertEquals(Judgement.initial(), result.judgement)
            assertNull(result.judgement.finalizedAt)
            assertNull(result.judgement.stageRunRecognized)
            assertFalse(result.judgement.promotionApplied)
            assertNull(result.stageState)
            assertNull(result.weeklyGuide)
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `종료됐어도 명시적 미완료인 추가 달리기는 통과 report와 목표 이동량으로 인정하거나 승급하지 않는다`(axis: Axis) {
        val fixture = fixture(axis)
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            val base = stageRun(fixture, kind = kind)
            val incomplete = base.copy(tracking = base.tracking.copy(completed = false))
            assertEquals(true, incomplete.report?.passed)
            val result = apply(fixture, incomplete)
            val status = if (kind == RunSlotKind.CHALLENGE) JudgementStatus.FAILED else JudgementStatus.NOT_APPLICABLE
            assertEquals(Judgement(status, finalizedAt, false, false), result.judgement)
            assertNull(result.stageState)
            assertNull(result.weeklyGuide)
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `일요일 출발한 추가 도전은 월요일에 끝나도 지난주 4회로 세고 이번주 완료 수는 유지한다`(axis: Axis) {
        val fixture = fixture(axis)
        val startedAt = Instant.parse("2026-10-25T14:50:00Z")
        val run = stageRun(fixture, startedAt = startedAt)
        assertEquals(week, run.start.belongingWeek)
        assertEquals(week.plusWeeks(1), WeekCalendar.weekOf(requireNotNull(run.endedAt), zone))
        val thisWeek = fixture.state.copy(belongingWeek = week.plusWeeks(1), weeklyCompletedRuns = 2)
        val now = requireNotNull(run.endedAt).plusSeconds(60)
        val result = apply(fixture, run, thisWeek, now = now)
        assertEquals(Judgement(JudgementStatus.PASSED, now, true, true), result.judgement)
        val promoted = requireNotNull(result.stageState)
        assertEquals(6, promoted.currentStageNumber)
        assertEquals(now, promoted.reachedAt)
        assertEquals(week.plusWeeks(1), promoted.belongingWeek)
        assertEquals(2, promoted.weeklyCompletedRuns)
        val pastGuide = requireNotNull(result.weeklyGuide)
        assertEquals(fixture.guide.copy(recognizedRunIds = fixture.guide.recognizedRunIds + run.id, updatedAt = now), pastGuide)
        assertEquals(4, pastGuide.completedRuns)

        val wrongWeek = fixture.guide.copy(weekStart = week.plusWeeks(1))
        val wrongGuideResult = apply(fixture, run, promoted, wrongWeek, now)
        assertNull(wrongGuideResult.weeklyGuide, "시작 때 고정된 소속 주와 다른 guide에는 추가하지 않는다")
        assertNull(wrongGuideResult.stageState)
    }

    private fun apply(
        fixture: Fixture,
        run: RunRecord,
        state: StageState? = fixture.state,
        guide: WeeklyRunGuide? = fixture.guide,
        now: Instant = finalizedAt,
    ): StageDecision {
        val beforeRun = run.copy(start = run.start.copy(), goalSnapshot = run.goalSnapshot.copy(), tracking = run.tracking.copy())
        val beforeState = state?.copy()
        val beforeGuide = guide?.copy(recognizedRunIds = guide.recognizedRunIds.toSet())
        val beforeLadder = fixture.ladder.copy()
        val result = rule.apply(state, run, JudgementContext(fixture.ladder, guide, now))
        assertEquals(beforeRun, run, "판정 뒤에도 시작 조건·목표·tracking·report는 불변이다")
        assertEquals(beforeState, state)
        assertEquals(beforeGuide, guide)
        assertEquals(beforeLadder, fixture.ladder)
        return result
    }

    private fun stageRun(
        fixture: Fixture,
        state: StageState = fixture.state,
        kind: RunSlotKind = RunSlotKind.CHALLENGE,
        runNumber: Long = 100,
        startedAt: Instant = epoch,
    ): RunRecord {
        val target =
            when (val result = policy.resolve(state, fixture.ladder, RunSelection(kind), fixture.profile)) {
                is DomainResult.Success -> result.value
                is DomainResult.Failure -> throw AssertionError("추가 달리기 선택 실패: ${result.error}")
            }
        val runId = id(runNumber)
        val movingMs = target.goal.durationMs ?: target.goal.targetTimeMs ?: 1_200_000L
        val distance = target.goal.distanceMeters ?: 3_000.0
        val endedAt = startedAt.plusMillis(movingMs)
        return RunRecord(
            id = runId,
            userId = owner,
            kind = RunKind.valueOf(kind.name),
            goalSnapshot =
                GoalSnapshot(
                    GoalSnapshotKind.STAGE,
                    target.goal,
                    target.ladderId,
                    target.challengeStageNumber ?: target.selectedStageNumber,
                    null,
                    null,
                ),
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
                    localDate = startedAt.atZone(zone).toLocalDate(),
                    belongingWeek = WeekCalendar.belongingWeek(startedAt, zone),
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
                    distanceMeters = distance,
                    averagePaceSecPerKm = movingMs / distance,
                    completed = true,
                ),
            report =
                Report(
                    perceivedExertion = null,
                    inRangeTimeRatio = 0.8,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = null,
                    passed = true,
                    calories = null,
                    targetDistanceMeasurement =
                        if (target.axis == Axis.RECORD) {
                            TargetDistanceMeasurement(runId, distance, movingMs, endedAt, endedAt, "report-1.0.0")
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

    private fun fixture(
        axis: Axis,
        firstStage: Int = 1,
    ): Fixture {
        val goal =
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
                firstGoal = goal,
                firstPace = if (axis == Axis.RECORD) PaceRange(417.0, 447.0) else PaceRange(345.0, 375.0),
                firstStageNumber = firstStage,
                basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
                clock = FixedClock(epoch, zone),
            )
        val step = requireNotNull(calculator.stepAt(ladder, firstStage + 4))
        val guide =
            WeeklyRunGuide(
                userId = owner,
                weekStart = week,
                zoneId = zone,
                weeklyFrequency = 3,
                axis = axis,
                slotKinds = planner.slotKinds(3),
                recognizedRunIds = setOf(id(91), id(92), id(93)),
                lowerStageSuggestedAt = null,
                createdAt = epoch,
                revision = 7,
                updatedAt = epoch,
            )
        return Fixture(
            ladder = ladder,
            state =
                StageState(
                    userId = owner,
                    currentStageNumber = step.stageNumber,
                    reachedAt = epoch,
                    axis = axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = firstStage,
                    firstStageGoal = ladder.firstStageGoal,
                    assessmentId = id(3),
                    weeklyCompletedRuns = 3,
                    belongingWeek = week,
                ),
            guide = guide,
            profile =
                UserProfile.initial(owner).copy(
                    experience = Experience.CURRENT,
                    continuousRunAnswerMinutes = 20,
                    axis = axis,
                    goal = goal,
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
