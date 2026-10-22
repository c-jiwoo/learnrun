package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class SelectionPolicyIntervalLowerStageTest {
    private val calculator = LadderCalculator()
    private val policy = SelectionPolicy(calculator)
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))

    @TestFactory
    fun `낮은 단계 인터벌은 저장된 선택 단계 목표와 페이스를 쓰고 현재 단계는 유지한다`(): List<DynamicTest> =
        cases { input, plan ->
            val state = requireNotNull(input.stageState)
            val number = state.currentStageNumber - 1
            val selection = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(number))
            val before = input.copy(stageState = state.copy())
            val beforePlan = plan.copy(lowerStageTargets = plan.lowerStageTargets.toMap())
            val expected =
                plan.lowerStageTargets.getValue(number).copy(
                    kind = RunSlotKind.INTERVAL,
                    intervalStyle = IntervalStyle.STANDARD,
                )

            if (state.axis == Axis.RECORD) {
                assertNotEquals(requireNotNull(plan.maintenance).paceRange, expected.paceRange)
                assertNotEquals(input.stageLadders.single().firstPaceRange, expected.paceRange)
                assertNotEquals((plan.challenge as ChallengeAvailability.Available).paceRange, expected.paceRange)
            }
            assertAll(
                { assertEquals(DomainResult.Success(expected), stored(input, selection)) },
                { assertEquals(DomainResult.Success(expected), policy.resolve(plan, selection)) },
                { assertEquals(before, input, "낮은 단계 선택은 현재 단계와 저장된 진도를 바꾸지 않는다") },
                { assertEquals(beforePlan, plan) },
                { assertEquals(StageSelection.Lower(number), selection.stage) },
            )
        }

    @TestFactory
    fun `낮은 단계 인터벌에서 도전으로 바꾸면 현재 다음 단계로 정규화하고 인터벌을 비운다`(): List<DynamicTest> =
        cases { input, plan ->
            val current = requireNotNull(input.stageState).currentStageNumber
            val interval = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(current - 1))
            val challenge = interval.copy(kind = RunSlotKind.CHALLENGE)
            val next = plan.challenge as ChallengeAvailability.Available
            val expected =
                requireNotNull(plan.maintenance).copy(
                    kind = RunSlotKind.CHALLENGE,
                    selectedStageNumber = current,
                    challengeStageNumber = current + 1,
                    challengeGoal = next.goal,
                    goal = next.goal,
                    paceRange = next.paceRange,
                    intervalStyle = null,
                )

            assertAll(
                { assertEquals(DomainResult.Success(expected), stored(input, challenge)) },
                { assertEquals(DomainResult.Success(expected), policy.resolve(plan, challenge)) },
                { assertEquals(stored(input, RunSelection(RunSlotKind.CHALLENGE)), stored(input, challenge)) },
                { assertEquals(current, input.stageState?.currentStageNumber) },
                { assertEquals(RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(current - 1)), interval) },
            )
        }

    @TestFactory
    fun `인터벌도 Lower current와 사다리 밖 또는 계획에 없는 낮은 단계를 거절한다`(): List<DynamicTest> =
        cases { input, plan ->
            val state = requireNotNull(input.stageState)
            val stale = DomainResult.Failure(DomainError.Validation("SELECTION_STALE"))
            val invalidNumbers = listOf(state.firstStageNumber - 1, state.currentStageNumber, state.currentStageNumber + 1)
            val missingNumber = state.currentStageNumber - 1
            val missingTarget = plan.copy(lowerStageTargets = plan.lowerStageTargets - missingNumber)

            assertAll(
                {
                    for (number in invalidNumbers) {
                        val selection = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(number))
                        assertAll(
                            { assertEquals(stale, stored(input, selection), "저장 사다리: Lower($number)") },
                            { assertEquals(stale, policy.resolve(plan, selection), "계획: Lower($number)") },
                        )
                    }
                },
                {
                    assertEquals(
                        stale,
                        policy.resolve(missingTarget, RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(missingNumber))),
                        "누락된 낮은 목표를 현재 목표로 대신하지 않는다",
                    )
                },
            )
        }

    private fun cases(assertions: (SampleBundle, TodayRunPlan) -> Unit): List<DynamicTest> =
        listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD).flatMap { axis ->
            listOf(1, 31).map { first ->
                DynamicTest.dynamicTest("$axis, first=$first, current=${first + 5}, lower=${first + 4}") {
                    val input = fixture(axis, first)
                    assertions(input, plan(input))
                }
            }
        }

    private fun stored(
        input: SampleBundle,
        selection: RunSelection,
    ): DomainResult<ResolvedRunTarget> = policy.resolve(input.stageState, input.stageLadders.single(), selection, input.profile)

    private fun plan(input: SampleBundle): TodayRunPlan {
        val state = requireNotNull(input.stageState)
        val ladder = input.stageLadders.single()
        val maintenance = requireNotNull(stored(input, RunSelection(RunSlotKind.MAINTENANCE)).getOrNull())
        val next = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber + 1))
        return TodayRunPlan(
            version = 1,
            readiness = StageReadiness.READY,
            axis = state.axis,
            currentStageNumber = state.currentStageNumber,
            ladderId = ladder.id,
            defaultKind = RunSlotKind.MAINTENANCE,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = ladder.firstStageNumber..state.currentStageNumber,
            maintenance = maintenance,
            challenge = ChallengeAvailability.Available(next.stageNumber, next.maintenanceGoal, next.paceRange),
            intervalStyle = IntervalStyle.STANDARD,
            lowerStageTargets =
                (ladder.firstStageNumber until state.currentStageNumber).associateWith { number ->
                    val step = requireNotNull(calculator.stepAt(ladder, number))
                    maintenance.copy(selectedStageNumber = number, goal = step.maintenanceGoal, paceRange = step.paceRange)
                },
        )
    }

    private fun fixture(
        axis: Axis,
        first: Int,
    ): SampleBundle {
        val base =
            SampleRunGenerator.generate(
                scenario = SampleScenario.STAGE_WEEK_3X_FRESH,
                seed = 42,
                clock = clock,
                owner = Id(UUID(0, 1)),
            )
        val state = requireNotNull(base.stageState)
        val goal =
            when (axis) {
                Axis.DURATION -> Goal(axis, durationMs = 720_000L)
                Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
                Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val ladder =
            calculator.create(
                source = if (first == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) goal.distanceMeters else null,
                firstGoal = goal,
                firstPace = PaceRange(417.0, 447.0),
                firstStageNumber = first,
                basis =
                    LadderBasis(
                        userId = state.userId,
                        ladderReservationId = requireNotNull(base.stageLadders.single().ladderReservationId),
                        basisMeasurementId = state.assessmentId,
                    ),
                clock = clock,
            )
        val step = requireNotNull(calculator.stepAt(ladder, first + 5))
        return base.copy(
            stageLadders = listOf(ladder),
            stageState =
                state.copy(
                    currentStageNumber = step.stageNumber,
                    axis = axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = first,
                    firstStageGoal = ladder.firstStageGoal,
                ),
            profile =
                base.profile.copy(
                    experience = Experience.CURRENT,
                    axis = axis,
                    goal = goal,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                ),
        )
    }
}
