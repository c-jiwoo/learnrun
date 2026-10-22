package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate
import java.util.UUID

class ResolveRunSelectionTest {
    private val resolve = ResolveRunSelection()

    @ParameterizedTest
    @EnumSource(value = StageReadiness::class, names = ["READY"], mode = EnumSource.Mode.EXCLUDE)
    fun `잠긴 계획은 남아 있는 목표와 무관하게 STAGE_NOT_READY다`(readiness: StageReadiness) {
        val plan = plan(Axis.DURATION).copy(readiness = readiness)
        for (kind in RunSlotKind.entries) {
            assertEquals(failure("STAGE_NOT_READY"), resolve(plan, RunSelection(kind)))
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `현재 단계 유지는 계획에 담긴 목표와 페이스를 그대로 쓴다`(axis: Axis) {
        val plan = plan(axis)
        val selection = RunSelection(RunSlotKind.MAINTENANCE)

        assertEquals(StageSelection.Current, selection.stage)
        assertEquals(DomainResult.Success(plan.maintenance), resolve(plan, selection))
        assertEquals(SelectionPolicy().resolve(plan, selection), resolve(plan, selection))
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `첫 중간 마지막 추가 회차 모두 실제 도전 목표와 대상 페이스를 쓴다`(axis: Axis) {
        val base = plan(axis)
        val challenge = base.challenge as ChallengeAvailability.Available
        val expected =
            requireNotNull(base.maintenance).copy(
                kind = RunSlotKind.CHALLENGE,
                challengeStageNumber = challenge.targetStage,
                challengeGoal = challenge.goal,
                goal = challenge.goal,
                paceRange = challenge.paceRange,
            )
        for (completed in 0..4) {
            val defaultKind = WeeklyPlanner().nextDefaultKind(3, completed)
            val plan =
                base.copy(
                    completedRuns = completed,
                    nextSlotIndex = completed + 1,
                    defaultKind = defaultKind,
                    defaultSelection = RunSelection(defaultKind),
                )
            // 낮은 단계 의도는 도전으로 바꿀 때 Current로 해석한다. 입력 자체는 바꾸지 않는다.
            val selection = RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(4))
            val before = plan.copy(judgementPendingRunIds = plan.judgementPendingRunIds.toList())

            assertEquals(DomainResult.Success(expected), resolve(plan, selection), "axis=$axis, completed=$completed")
            assertEquals(DomainResult.Success(expected), resolve(plan, selection))
            assertEquals(before, plan)
            assertEquals(StageSelection.Lower(4), selection.stage)
            assertEquals(RunSelection(defaultKind), plan.defaultSelection)
        }
    }

    @Test
    fun `최고 단계는 도전만 거절하고 현재 단계 유지는 허용한다`() {
        val base = plan(Axis.DURATION)
        val maintenance = requireNotNull(base.maintenance).copy(currentStageNumber = 30, selectedStageNumber = 30)
        val plan =
            base.copy(
                currentStageNumber = 30,
                selectableStages = 1..30,
                challenge = ChallengeAvailability.MaxStageReached,
                maintenance = maintenance,
            )

        assertEquals(failure("CHALLENGE_UNAVAILABLE"), resolve(plan, RunSelection(RunSlotKind.CHALLENGE)))
        assertEquals(DomainResult.Success(maintenance), resolve(plan, RunSelection(RunSlotKind.MAINTENANCE)))
    }

    @TestFactory
    fun `불완전하거나 서로 다른 계획 조각으로 출발하지 않는다`(): List<DynamicTest> {
        val plan = plan(Axis.RECORD)
        val maintenance = requireNotNull(plan.maintenance)
        val challenge = plan.challenge as ChallengeAvailability.Available
        val invalid =
            listOf(
                "축 없음" to plan.copy(axis = null),
                "현재 단계 없음" to plan.copy(currentStageNumber = null),
                "사다리 없음" to plan.copy(ladderId = null),
                "유지 목표 없음" to plan.copy(maintenance = null),
                "도전 자격 없음" to plan.copy(challenge = null),
                "유지 축 불일치" to plan.copy(axis = Axis.DURATION),
                "유지 사다리 불일치" to plan.copy(ladderId = Id(UUID(0, 99))),
                "현재 단계 불일치" to plan.copy(currentStageNumber = 6),
                "선택 단계 불일치" to plan.copy(maintenance = maintenance.copy(selectedStageNumber = 4)),
                "유지에 도전 정보" to plan.copy(maintenance = maintenance.copy(challengeGoal = challenge.goal)),
                "유지에 도전 번호" to plan.copy(maintenance = maintenance.copy(challengeStageNumber = 6)),
                "유지에 인터벌 정보" to plan.copy(maintenance = maintenance.copy(intervalStyle = IntervalStyle.STANDARD)),
                "유지 종류 불일치" to plan.copy(maintenance = maintenance.copy(kind = RunSlotKind.CHALLENGE)),
                "유지 목표 축 불일치" to plan.copy(maintenance = maintenance.copy(goal = Goal(Axis.DURATION, durationMs = 60_000))),
                "유지 페이스 무효" to plan.copy(maintenance = maintenance.copy(paceRange = PaceRange(0.0, 399.0))),
                "기록 목표 거리 불일치" to plan.copy(maintenance = maintenance.copy(targetDistanceMeters = 3_000.0)),
                "유지 목표 기록 없음" to plan.copy(maintenance = maintenance.copy(goal = maintenance.goal.copy(targetTimeMs = null))),
                "도전 대상 불일치" to plan.copy(challenge = challenge.copy(targetStage = 7)),
                "도전 축 불일치" to plan.copy(challenge = challenge.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 3_300.0))),
                "도전 기록 없음" to plan.copy(challenge = challenge.copy(goal = challenge.goal.copy(targetTimeMs = null))),
                "도전 거리 불일치" to plan.copy(challenge = challenge.copy(goal = challenge.goal.copy(distanceMeters = 3_000.0))),
                "도전 페이스 무효" to plan.copy(challenge = challenge.copy(paceRange = PaceRange(Double.NaN, 387.0))),
            )
        return invalid.map { (name, input) ->
            DynamicTest.dynamicTest(name) {
                for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
                    assertEquals(failure("SELECTION_STALE"), resolve(input, RunSelection(kind)))
                }
            }
        }
    }

    @Test
    fun `누락된 낮은 단계 목표는 stale이고 현재 인터벌은 계획의 안내 종류를 쓴다`() {
        val plan = plan(Axis.DURATION)
        assertEquals(
            failure("SELECTION_STALE"),
            resolve(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))),
        )
        assertEquals(
            DomainResult.Success(requireNotNull(plan.maintenance).copy(kind = RunSlotKind.INTERVAL, intervalStyle = plan.intervalStyle)),
            resolve(plan, RunSelection(RunSlotKind.INTERVAL)),
        )
        assertEquals(
            failure("SELECTION_STALE"),
            resolve(plan, RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(4))),
        )
    }

    @Test
    fun `판정 중이거나 연속 번호가 30을 넘어도 현재 계획으로 선택할 수 있다`() {
        val base = plan(Axis.DURATION)
        val maintenance = requireNotNull(base.maintenance).copy(currentStageNumber = 35, selectedStageNumber = 35)
        val challenge = (base.challenge as ChallengeAvailability.Available).copy(targetStage = 36)
        val plan =
            base.copy(
                currentStageNumber = 35,
                selectableStages = 31..35,
                maintenance = maintenance,
                challenge = challenge,
                judgementPendingRunIds = listOf(Id(UUID(0, 2))),
            )

        assertEquals(DomainResult.Success(maintenance), resolve(plan, RunSelection(RunSlotKind.MAINTENANCE)))
        val target = resolve(plan, RunSelection(RunSlotKind.CHALLENGE)).getOrNull()
        assertNotNull(target)
        assertEquals(36, target?.challengeStageNumber)
        assertEquals(35, plan.currentStageNumber)
    }

    private fun failure(code: String) = DomainResult.Failure(DomainError.Validation(code))

    private fun plan(axis: Axis): TodayRunPlan {
        val goal =
            when (axis) {
                Axis.DURATION -> Goal(axis, durationMs = 1_200_000L)
                Axis.DISTANCE -> Goal(axis, distanceMeters = 3_000.0)
                Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 1_920_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val challengeGoal =
            when (axis) {
                Axis.DURATION -> goal.copy(durationMs = 1_320_000L)
                Axis.DISTANCE -> goal.copy(distanceMeters = 3_300.0)
                Axis.RECORD -> goal.copy(targetTimeMs = 1_860_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val maintenance =
            ResolvedRunTarget(
                kind = RunSlotKind.MAINTENANCE,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                ladderId = Id(UUID(0, 1)),
                currentStageNumber = 5,
                selectedStageNumber = 5,
                challengeStageNumber = null,
                challengeGoal = null,
                goal = goal,
                paceRange = if (axis == Axis.RECORD) PaceRange(369.0, 399.0) else PaceRange(345.0, 375.0),
                intervalStyle = null,
            )
        return TodayRunPlan(
            version = 7,
            readiness = StageReadiness.READY,
            axis = axis,
            currentStageNumber = 5,
            ladderId = maintenance.ladderId,
            weekStart = LocalDate.of(2026, 10, 19),
            weeklyFrequency = 3,
            completedRuns = 0,
            nextSlotIndex = 1,
            defaultKind = RunSlotKind.MAINTENANCE,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = 1..5,
            challenge =
                ChallengeAvailability.Available(
                    targetStage = 6,
                    goal = challengeGoal,
                    paceRange = if (axis == Axis.RECORD) PaceRange(357.0, 387.0) else maintenance.paceRange,
                ),
            intervalStyle = IntervalStyle.STANDARD,
            maintenance = maintenance,
        )
    }
}
