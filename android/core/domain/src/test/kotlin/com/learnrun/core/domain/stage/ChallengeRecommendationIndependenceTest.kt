package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class ChallengeRecommendationIndependenceTest {
    private val calculator = LadderCalculator()
    private val planner = WeeklyPlanner()
    private val policy = SelectionPolicy(calculator)
    private val resolve = ResolveRunSelection(policy)
    private val engine = StageRuleEngineImpl()
    private val createdClock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val clock = FixedClock(createdClock.now().plusSeconds(7_200), createdClock.zoneId())
    private val owner = Id(UUID(0, 1))
    private val measurementId = Id(UUID(0, 2))

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `추천 기록이 없는 첫 유지 회차에서도 다음 단계에 도전할 수 있다`(axis: Axis) {
        val ladder = ladder(firstGoal(axis))
        val state = state(ladder)
        val plan = plan(state, ladder)

        assertEquals(0, plan.completedRuns)
        assertEquals(1, plan.nextSlotIndex)
        assertChallengeAvailable(state, ladder, plan)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `추천 없는 도전 실패 뒤에도 다음 유지 회차에서 다시 도전할 수 있다`(axis: Axis) {
        val ladder = ladder(firstGoal(axis))
        val state = state(ladder)
        val previous = previousRun(state, ladder, fatigued = false)
        assertNull(requireNotNull(previous.report).recommendation)
        assertEquals(false, previous.report?.passed)

        val guide = guide(state)
        val decision = engine.applyJudgement(state, previous, JudgementContext(ladder, guide, clock.now()))
        val updated = requireNotNull(decision.stageState)
        val updatedGuide = requireNotNull(decision.weeklyGuide)

        assertEquals(JudgementStatus.FAILED, decision.judgement.status)
        assertFalse(decision.judgement.promotionApplied)
        assertEquals(state.currentStageNumber, updated.currentStageNumber)
        assertEquals(setOf(previous.id), updatedGuide.recognizedRunIds)
        val plan = plan(updated, ladder, updatedGuide)
        assertEquals(1, plan.completedRuns)
        assertEquals(2, plan.nextSlotIndex)
        assertChallengeAvailable(updated, ladder, plan)
        assertEquals(Judgement.initial(), previous.judgement)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `피로로 기록 유지만 추천된 도전 기록 뒤에도 직접 도전할 수 있다`(axis: Axis) {
        val ladder = ladder(firstGoal(axis))
        val state = state(ladder)
        val previous = previousRun(state, ladder, fatigued = true)
        assertEquals(RecommendationKind.MAINTENANCE, previous.report?.recommendation?.kind)
        assertEquals(5, previous.checkIn?.fatigue)
        assertEquals(
            FatigueSignalKind.FATIGUE,
            previous.tracking.fatigueSignals
                .single()
                .kind,
        )
        // 높은 범위 안 비율이 있어도 피로로 추천이 제외된 저장 입력이다. 009의 추천 생성은 여기서 재계산하지 않는다.
        assertEquals(0.95, previous.report?.inRangeTimeRatio)

        val decision = engine.applyJudgement(state, previous, JudgementContext(ladder, guide(state), clock.now()))
        val updated = requireNotNull(decision.stageState)
        assertEquals(JudgementStatus.PASSED, decision.judgement.status)
        assertTrue(decision.judgement.promotionApplied)
        assertEquals(state.currentStageNumber + 1, updated.currentStageNumber)
        val plan = plan(updated, ladder, requireNotNull(decision.weeklyGuide))
        assertEquals(1, plan.completedRuns)
        assertEquals(2, plan.nextSlotIndex)
        assertChallengeAvailable(updated, ladder, plan)
    }

    @TestFactory
    fun `추천과 독립된 선택도 실제 다음 단계가 없는 최고 단계에서는 거절한다`(): List<DynamicTest> =
        listOf(
            "사다리 스테이지 30" to ladder(firstGoal(Axis.DURATION)),
            "시간 상한" to ladder(Goal(Axis.DURATION, durationMs = 7_200_000L)),
        ).map { (name, ladder) ->
            DynamicTest.dynamicTest(name) {
                val state = state(ladder, ladder.maxStageNumber)
                val plan = plan(state, ladder)
                val selection = RunSelection(RunSlotKind.CHALLENGE)
                val failure = DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE"))

                assertNull(calculator.stepAt(ladder, state.currentStageNumber + 1))
                assertNull(state.challengeGoal)
                assertEquals(ChallengeAvailability.MaxStageReached, plan.challenge)
                assertEquals(failure, policy.resolve(state, ladder, selection, profile(ladder)))
                assertEquals(failure, policy.resolve(plan, selection))
                assertEquals(failure, resolve(plan, selection))
                assertEquals(DomainResult.Success(plan.maintenance), resolve(plan, RunSelection(RunSlotKind.MAINTENANCE)))
            }
        }

    private fun assertChallengeAvailable(
        state: StageState,
        ladder: StageLadder,
        plan: TodayRunPlan,
    ) {
        val next = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber + 1))
        val available = ChallengeAvailability.Available(next.stageNumber, next.maintenanceGoal, next.paceRange)
        assertEquals(RunSlotKind.MAINTENANCE, plan.defaultKind)
        assertEquals(RunSelection(RunSlotKind.MAINTENANCE), plan.defaultSelection)
        assertEquals(available, plan.challenge)
        val selection = RunSelection(RunSlotKind.CHALLENGE)
        val result = policy.resolve(state, ladder, selection, profile(ladder))
        val target = requireNotNull(result.getOrNull())
        assertEquals(RunSlotKind.CHALLENGE, target.kind)
        assertEquals(state.currentStageNumber, target.currentStageNumber)
        assertEquals(state.currentStageNumber, target.selectedStageNumber)
        assertEquals(next.stageNumber, target.challengeStageNumber)
        assertEquals(next.maintenanceGoal, target.goal)
        assertEquals(next.maintenanceGoal, target.challengeGoal)
        assertEquals(next.paceRange, target.paceRange)
        assertEquals(result, policy.resolve(plan, selection))
        assertEquals(result, resolve(plan, selection))
    }

    // ObserveTodayRunPlan과 같은 domain 출력으로 계획을 구성한다. 도전 자격을 성공 값으로 대체하지 않는다.
    private fun plan(
        state: StageState,
        ladder: StageLadder,
        savedGuide: WeeklyRunGuide? = null,
    ): TodayRunPlan {
        val prepared = engine.prepare(state, emptyList(), clock, WeeklyPreparationContext(3, savedGuide, null))
        val current = requireNotNull(prepared.stageState)
        val guide = requireNotNull(savedGuide ?: prepared.weeklyGuide)
        val maintenance =
            requireNotNull(policy.resolve(current, ladder, RunSelection(RunSlotKind.MAINTENANCE), profile(ladder)).getOrNull())
        val challengeResult = policy.resolve(current, ladder, RunSelection(RunSlotKind.CHALLENGE), profile(ladder))
        val challenge =
            when (challengeResult) {
                is DomainResult.Success -> {
                    val target = challengeResult.value
                    ChallengeAvailability.Available(requireNotNull(target.challengeStageNumber), target.goal, target.paceRange)
                }

                is DomainResult.Failure -> {
                    assertEquals(DomainError.Validation("CHALLENGE_UNAVAILABLE"), challengeResult.error)
                    ChallengeAvailability.MaxStageReached
                }
            }
        val scheduled = planner.nextDefaultKind(guide.weeklyFrequency, guide.completedRuns)
        val defaultKind =
            if (scheduled == RunSlotKind.CHALLENGE &&
                challenge == ChallengeAvailability.MaxStageReached
            ) {
                RunSlotKind.MAINTENANCE
            } else {
                scheduled
            }
        return TodayRunPlan(
            version = 1,
            readiness = StageReadiness.READY,
            axis = current.axis,
            currentStageNumber = current.currentStageNumber,
            ladderId = current.ladderId,
            weekStart = guide.weekStart,
            weeklyFrequency = guide.weeklyFrequency,
            completedRuns = guide.completedRuns,
            nextSlotIndex = planner.nextSlotIndex(guide.completedRuns),
            defaultKind = defaultKind,
            defaultSelection = RunSelection(defaultKind),
            selectableStages = current.firstStageNumber..current.currentStageNumber,
            challenge = challenge,
            intervalStyle = IntervalStyle.STANDARD,
            maintenance = maintenance,
        )
    }

    private fun guide(state: StageState): WeeklyRunGuide =
        requireNotNull(
            engine
                .prepare(
                    state,
                    emptyList(),
                    clock,
                    WeeklyPreparationContext(weeklyFrequency = 3, guide = null, cursor = null),
                ).weeklyGuide,
        )

    private fun previousRun(
        state: StageState,
        ladder: StageLadder,
        fatigued: Boolean,
    ): RunRecord {
        val target = requireNotNull(policy.resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), profile(ladder)).getOrNull())
        val runId = Id(UUID(0, 4))
        val startedAt = createdClock.now().plusSeconds(60)
        val movingMs = target.goal.durationMs ?: target.goal.targetTimeMs ?: 1_200_000L
        val endedAt = startedAt.plusMillis(movingMs)
        val previous =
            RunRecord(
                id = runId,
                userId = owner,
                kind = RunKind.CHALLENGE,
                goalSnapshot =
                    GoalSnapshot(
                        GoalSnapshotKind.STAGE,
                        target.goal,
                        ladder.id,
                        target.challengeStageNumber ?: target.selectedStageNumber,
                        null,
                        null,
                    ),
                mode = RunMode.WATCH,
                startedAt = startedAt,
                start =
                    RunStartSnapshot(
                        runId,
                        target.axis,
                        target.targetDistanceMeters,
                        ladder.id,
                        target.currentStageNumber,
                        target.selectedStageNumber,
                        target.challengeStageNumber,
                        target.challengeGoal,
                        target.paceRange,
                        clock.zoneId(),
                        startedAt.atZone(clock.zoneId()).toLocalDate(),
                        state.belongingWeek,
                        65.0,
                        WeightSource.DEFAULT,
                        null,
                        null,
                        true,
                    ),
                phonePosition = null,
                checkIn = CheckIn(runId, false, null, emptyList(), if (fatigued) 5 else 2, startedAt.minusSeconds(30)),
                tracking =
                    Tracking.empty().copy(
                        endedAt = endedAt,
                        completed = true,
                        movingMs = movingMs,
                        elapsedMs = movingMs,
                        distanceMeters = target.goal.distanceMeters ?: 3_000.0,
                        fatigueSignals =
                            if (fatigued) {
                                listOf(
                                    FatigueSignal(
                                        Id(UUID(0, 5)),
                                        FatigueSignalKind.FATIGUE,
                                        startedAt.plusSeconds(60),
                                        endedAt,
                                        emptyList(),
                                        emptyMap(),
                                        true,
                                        false,
                                        "fatigue-1.0.0",
                                    ),
                                )
                            } else {
                                emptyList()
                            },
                    ),
                // 004는 외부 report를 읽는다. FAILED와 추천 없음은 저장 입력이며 판정 결과는 실제 engine에서 얻는다.
                report =
                    Report(
                        perceivedExertion = if (fatigued) 5 else 3,
                        inRangeTimeRatio = if (fatigued) 0.95 else 0.5,
                        splitPaceVariationSecPerKm = null,
                        splitPaceCv = null,
                        passed = fatigued,
                        calories = null,
                        targetDistanceMeasurement =
                            target.targetDistanceMeters?.let {
                                TargetDistanceMeasurement(runId, it, movingMs, endedAt, endedAt, "report-1.0.0")
                            },
                        recommendation = if (fatigued) Recommendation(RecommendationKind.MAINTENANCE, "FATIGUE", null, null) else null,
                        ruleVersion = "report-1.0.0",
                        improvement = null,
                        gapSource = null,
                        elevationProfile = null,
                    ),
                judgement = Judgement.initial(),
                syncState = SyncState.PENDING,
            )
        assertTrue(previous.validate() is DomainResult.Success)
        return previous
    }

    private fun ladder(goal: Goal): StageLadder =
        calculator.create(
            source = LadderSource.FIRST_ASSESSMENT,
            axis = goal.axis,
            targetDistanceMeters = if (goal.axis == Axis.RECORD) goal.distanceMeters else null,
            firstGoal = goal,
            firstPace = if (goal.axis == Axis.RECORD) PaceRange(417.0, 447.0) else PaceRange(345.0, 375.0),
            firstStageNumber = 1,
            basis = LadderBasis(owner, ladderReservationId = Id(UUID(0, 3)), basisMeasurementId = measurementId),
            clock = createdClock,
        )

    private fun state(
        ladder: StageLadder,
        current: Int = 5,
    ): StageState {
        val step = requireNotNull(calculator.stepAt(ladder, current))
        return StageState(
            userId = owner,
            currentStageNumber = current,
            reachedAt = createdClock.now(),
            axis = ladder.axis,
            maintenanceGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladderId = ladder.id,
            firstStageNumber = ladder.firstStageNumber,
            firstStageGoal = ladder.firstStageGoal,
            assessmentId = measurementId,
            weeklyCompletedRuns = 0,
            belongingWeek = WeekCalendar.weekOf(clock.now(), clock.zoneId()),
        )
    }

    private fun profile(ladder: StageLadder): UserProfile =
        UserProfile.initial(owner).copy(
            experience = Experience.CURRENT,
            axis = ladder.axis,
            goal = ladder.firstStageGoal,
            targetDistanceMeters = ladder.targetDistanceMeters,
            weeklyFrequency = 3,
        )

    private fun firstGoal(axis: Axis): Goal =
        when (axis) {
            Axis.DURATION -> Goal(axis, durationMs = 720_000L)
            Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
            Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        }
}
