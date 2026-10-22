package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class SelectionPolicyIntervalTest {
    private val policy = SelectionPolicy()
    private val resolve = ResolveRunSelection(policy)
    private val planner = WeeklyPlanner()

    @ParameterizedTest
    @EnumSource(Experience::class)
    fun `인터벌은 기본 도전 회차에서도 현재 유지 목표를 쓰고 경험에 맞는 종류로 안내한다`(experience: Experience) {
        val base = sample()
        val style = if (experience == Experience.NEW) IntervalStyle.WALK_RUN else IntervalStyle.STANDARD
        for (completed in 0..3) {
            val state = requireNotNull(base.stageState).copy(weeklyCompletedRuns = completed)
            val input = base.copy(stageState = state, profile = base.profile.copy(experience = experience))
            val plan = plan(input, style)
            val selection = RunSelection(RunSlotKind.INTERVAL)
            val expected = requireNotNull(plan.maintenance).copy(kind = RunSlotKind.INTERVAL, intervalStyle = style)
            val guide = input.weeklyRunGuides.single()
            val savedGuide = guide.copy(slotKinds = guide.slotKinds.toList(), recognizedRunIds = guide.recognizedRunIds.toSet())

            assertAll(
                { assertEquals(DomainResult.Success(expected), stored(input, selection), "저장 사다리, $experience, 완료 $completed/3") },
                { assertEquals(DomainResult.Success(expected), policy.resolve(plan, selection), "계획, $experience, 완료 $completed/3") },
                { assertEquals(DomainResult.Success(expected), resolve(plan, selection)) },
                { assertEquals(StageSelection.Current, selection.stage) },
                { assertEquals(planner.nextDefaultKind(3, completed), plan.defaultKind) },
                { assertEquals(RunSelection(plan.defaultKind!!), plan.defaultSelection) },
                { assertEquals(savedGuide, guide) },
                { assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), guide.slotKinds) },
                { assertEquals(state, input.stageState) },
            )
        }
    }

    @Test
    fun `인터벌에서 도전으로 바꾸면 현재 다음 단계 목표를 쓰고 인터벌 정보는 남기지 않는다`() {
        val input = sample().let { it.copy(profile = it.profile.copy(experience = Experience.NEW)) }
        val plan = plan(input, IntervalStyle.WALK_RUN)
        val interval = RunSelection(RunSlotKind.INTERVAL)
        val maintenance = requireNotNull(plan.maintenance)
        val expectedInterval = maintenance.copy(kind = RunSlotKind.INTERVAL, intervalStyle = IntervalStyle.WALK_RUN)
        val challenge = interval.copy(kind = RunSlotKind.CHALLENGE, stage = StageSelection.Lower(plan.currentStageNumber!! - 1))
        val available = plan.challenge as ChallengeAvailability.Available
        val expectedChallenge =
            maintenance.copy(
                kind = RunSlotKind.CHALLENGE,
                challengeStageNumber = available.targetStage,
                challengeGoal = available.goal,
                goal = available.goal,
                paceRange = available.paceRange,
                intervalStyle = null,
            )

        assertAll(
            { assertEquals(DomainResult.Success(expectedInterval), stored(input, interval)) },
            { assertEquals(DomainResult.Success(expectedInterval), policy.resolve(plan, interval)) },
            { assertEquals(DomainResult.Success(expectedChallenge), stored(input, challenge)) },
            { assertEquals(DomainResult.Success(expectedChallenge), policy.resolve(plan, challenge)) },
            { assertEquals(DomainResult.Success(expectedChallenge), resolve(plan, challenge)) },
            { assertEquals(RunSelection(RunSlotKind.INTERVAL), interval) },
            { assertEquals(RunSelection(RunSlotKind.MAINTENANCE), plan.defaultSelection) },
        )
    }

    @ParameterizedTest
    @EnumSource(value = SampleScenario::class, names = ["STAGE_MAX_DURATION", "STAGE_MAX_LADDER"])
    fun `최고 단계에서도 인터벌은 가능하고 도전만 거절한다`(scenario: SampleScenario) {
        val input = sample(scenario)
        val plan = plan(input, IntervalStyle.STANDARD)
        val interval = RunSelection(RunSlotKind.INTERVAL)
        val challenge = RunSelection(RunSlotKind.CHALLENGE)
        val expected = requireNotNull(plan.maintenance).copy(kind = RunSlotKind.INTERVAL, intervalStyle = IntervalStyle.STANDARD)

        assertAll(
            { assertEquals(ChallengeAvailability.MaxStageReached, plan.challenge) },
            { assertEquals(DomainResult.Success(expected), stored(input, interval)) },
            { assertEquals(DomainResult.Success(expected), policy.resolve(plan, interval)) },
            { assertEquals(DomainResult.Success(expected), resolve(plan, interval)) },
            { assertEquals(failure("CHALLENGE_UNAVAILABLE"), stored(input, challenge)) },
            { assertEquals(failure("CHALLENGE_UNAVAILABLE"), policy.resolve(plan, challenge)) },
        )
    }

    @Test
    fun `인터벌 안내 종류가 없는 계획은 인터벌만 stale이고 다른 선택은 그대로 해석한다`() {
        val input = sample()
        val full = plan(input, IntervalStyle.WALK_RUN)
        val missingStyle = full.copy(intervalStyle = null)
        val interval = RunSelection(RunSlotKind.INTERVAL)

        assertAll(
            { assertEquals(failure("SELECTION_STALE"), policy.resolve(missingStyle, interval)) },
            { assertEquals(failure("SELECTION_STALE"), resolve(missingStyle, interval)) },
            {
                for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
                    val selection = RunSelection(kind)
                    assertEquals(policy.resolve(full, selection), policy.resolve(missingStyle, selection))
                }
            },
        )
    }

    @Test
    fun `인터벌도 소유자나 사다리 식별자가 어긋나면 stale이다`() {
        val input = sample()
        val otherId = Id(UUID(0, 99))
        val foreignOwner = input.copy(profile = input.profile.copy(userId = otherId))
        val wrongLadder = input.copy(stageState = requireNotNull(input.stageState).copy(ladderId = otherId))
        val invalidPlan = plan(input, IntervalStyle.STANDARD).copy(ladderId = otherId)
        val selection = RunSelection(RunSlotKind.INTERVAL)

        assertAll(
            { assertEquals(failure("SELECTION_STALE"), stored(foreignOwner, selection)) },
            { assertEquals(failure("SELECTION_STALE"), stored(wrongLadder, selection)) },
            { assertEquals(failure("SELECTION_STALE"), policy.resolve(invalidPlan, selection)) },
            { assertEquals(failure("SELECTION_STALE"), resolve(invalidPlan, selection)) },
        )
    }

    private fun stored(
        input: SampleBundle,
        selection: RunSelection,
    ): DomainResult<ResolvedRunTarget> = policy.resolve(input.stageState, input.stageLadders.single(), selection, input.profile)

    private fun plan(
        input: SampleBundle,
        style: IntervalStyle,
    ): TodayRunPlan {
        val state = requireNotNull(input.stageState)
        val guide = input.weeklyRunGuides.single()
        val maintenance = requireNotNull(stored(input, RunSelection(RunSlotKind.MAINTENANCE)).getOrNull())
        val next = LadderCalculator().stepAt(input.stageLadders.single(), state.currentStageNumber + 1)
        val defaultKind = planner.nextDefaultKind(guide.weeklyFrequency, state.weeklyCompletedRuns)
        return TodayRunPlan(
            version = 1,
            readiness = StageReadiness.READY,
            axis = state.axis,
            currentStageNumber = state.currentStageNumber,
            ladderId = state.ladderId,
            weekStart = guide.weekStart,
            weeklyFrequency = guide.weeklyFrequency,
            completedRuns = state.weeklyCompletedRuns,
            nextSlotIndex = planner.nextSlotIndex(state.weeklyCompletedRuns),
            defaultKind = defaultKind,
            defaultSelection = RunSelection(defaultKind),
            selectableStages = state.firstStageNumber..state.currentStageNumber,
            challenge =
                next?.let { ChallengeAvailability.Available(it.stageNumber, it.maintenanceGoal, it.paceRange) }
                    ?: ChallengeAvailability.MaxStageReached,
            intervalStyle = style,
            maintenance = maintenance,
        )
    }

    private fun failure(code: String) = DomainResult.Failure(DomainError.Validation(code))

    private fun sample(scenario: SampleScenario = SampleScenario.STAGE_WEEK_3X_FRESH): SampleBundle =
        SampleRunGenerator.generate(
            scenario = scenario,
            seed = 42,
            clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul")),
            owner = Id(UUID(0, 1)),
        )
}
