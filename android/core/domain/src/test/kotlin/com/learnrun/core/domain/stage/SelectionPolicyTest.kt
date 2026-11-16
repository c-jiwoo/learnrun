package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class SelectionPolicyTest {
    private val policy = SelectionPolicy()
    private val calculator = LadderCalculator()
    private val planner = WeeklyPlanner()
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val userId = Id(UUID(0, 1))
    private val measurementId = Id(UUID(0, 2))

    @ParameterizedTest
    @EnumSource(value = RunSlotKind::class, names = ["MAINTENANCE", "CHALLENGE"])
    fun `종류를 고를 때 단계 기본값은 항상 Current다`(kind: RunSlotKind) {
        assertEquals(StageSelection.Current, RunSelection(kind).stage)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `기록 유지는 현재 단계 목표와 페이스를 반환하고 도전 정보는 비운다`(axis: Axis) {
        val ladder = ladder(firstGoal(axis))
        val state = state(ladder)
        val profile = profile(ladder)
        val selection = RunSelection(RunSlotKind.MAINTENANCE)

        val result = resolve(state, ladder, selection, profile)

        assertEquals(
            DomainResult.Success(
                ResolvedRunTarget(
                    kind = RunSlotKind.MAINTENANCE,
                    axis = axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = 5,
                    selectedStageNumber = 5,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    goal = currentGoal(axis),
                    paceRange = if (axis == Axis.RECORD) PaceRange(369.0, 399.0) else PaceRange(345.0, 375.0),
                ),
            ),
            result,
        )
        assertEquals(state(ladder), state)
        assertEquals(profile(ladder), profile)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `첫 중간 마지막 추가 회차 모두 현재 바로 다음 단계에 도전한다`(axis: Axis) {
        val ladder = ladder(firstGoal(axis))
        val profile = profile(ladder)
        val expectedGoal = challengeGoal(axis)
        // FR-019·020: 도전 자격은 기본 배치와 무관하다. 기록 축 페이스는 6단계의 31분 기준이다.
        val expected =
            ResolvedRunTarget(
                kind = RunSlotKind.CHALLENGE,
                axis = axis,
                targetDistanceMeters = ladder.targetDistanceMeters,
                ladderId = ladder.id,
                currentStageNumber = 5,
                selectedStageNumber = 5,
                challengeStageNumber = 6,
                challengeGoal = expectedGoal,
                goal = expectedGoal,
                paceRange = if (axis == Axis.RECORD) PaceRange(357.0, 387.0) else PaceRange(345.0, 375.0),
            )

        for (completed in 0..4) {
            val state = state(ladder).copy(weeklyCompletedRuns = completed)
            val beforeState = state.copy()
            val beforeLadder = ladder.copy()
            val beforeProfile = profile.copy()
            val defaultKind = planner.nextDefaultKind(weeklyFrequency = 3, completedRuns = completed)
            val selection = RunSelection(defaultKind).copy(kind = RunSlotKind.CHALLENGE)
            val beforeSelection = selection.copy()

            assertEquals(
                DomainResult.Success(expected),
                resolve(state, ladder, selection, profile),
                "axis=$axis, slot=${completed + 1}, defaultKind=$defaultKind",
            )
            assertEquals(beforeState, state)
            assertEquals(beforeLadder, ladder)
            assertEquals(beforeProfile, profile)
            assertEquals(beforeSelection, selection)
        }
    }

    @Test
    fun `같은 Current 선택을 다시 해석하면 전달된 현재 단계의 다음 목표를 쓴다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val selection = RunSelection(RunSlotKind.CHALLENGE)
        val fifth = state(ladder)
        val sixth = state(ladder, current = 6)

        val first = assertInstanceOf(DomainResult.Success::class.java, resolve(fifth, ladder, selection))
        val second = assertInstanceOf(DomainResult.Success::class.java, resolve(sixth, ladder, selection))
        val firstTarget = assertInstanceOf(ResolvedRunTarget::class.java, first.value)
        val secondTarget = assertInstanceOf(ResolvedRunTarget::class.java, second.value)

        assertEquals(6, firstTarget.challengeStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_320_000L), firstTarget.goal)
        assertEquals(6, secondTarget.currentStageNumber)
        assertEquals(6, secondTarget.selectedStageNumber)
        assertEquals(7, secondTarget.challengeStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_440_000L), secondTarget.goal)
        assertEquals(state(ladder), fifth)
        assertEquals(state(ladder, current = 6), sixth)
    }

    @Test
    fun `낮은 단계 의도에서 도전으로 바꾸면 Current로 해석하고 다음 기본 선택도 Current다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val state = state(ladder)
        // Lower 유지 목표 해석은 T047·T049 범위다. 여기서는 도전 전환과 새 기본 선택만 검사한다.
        val previous = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))
        val challenge = previous.copy(kind = RunSlotKind.CHALLENGE)

        assertEquals(
            resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE)),
            resolve(state, ladder, challenge),
        )
        val target =
            assertInstanceOf(
                ResolvedRunTarget::class.java,
                assertInstanceOf(DomainResult.Success::class.java, resolve(state, ladder, challenge)).value,
            )
        assertEquals(5, target.selectedStageNumber)
        assertEquals(6, target.challengeStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_320_000L), target.goal)
        assertEquals(StageSelection.Lower(4), previous.stage)
        assertEquals(StageSelection.Current, RunSelection(RunSlotKind.MAINTENANCE).stage)
        val maintenance = resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE))
        val maintenanceTarget =
            assertInstanceOf(
                ResolvedRunTarget::class.java,
                assertInstanceOf(DomainResult.Success::class.java, maintenance).value,
            )
        assertEquals(5, maintenanceTarget.selectedStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_200_000L), maintenanceTarget.goal)
        assertEquals(state(ladder), state)
    }

    @TestFactory
    fun `30단계 또는 수치 상한이면 도전만 CHALLENGE_UNAVAILABLE이고 기록 유지는 가능하다`(): List<DynamicTest> =
        listOf(
            "스테이지 30" to ladder(firstGoal(Axis.DURATION)),
            "시간 상한" to ladder(Goal(Axis.DURATION, durationMs = 14_400_000L)),
            "거리 상한" to ladder(Goal(Axis.DISTANCE, distanceMeters = 42_195.0)),
            "기록 하한" to ladder(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_000L)),
        ).map { (name, ladder) ->
            DynamicTest.dynamicTest(name) {
                val state = state(ladder, current = ladder.maxStageNumber)
                val before = state.copy()

                val result = resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE))

                val failure = assertInstanceOf(DomainResult.Failure::class.java, result)
                val error = assertInstanceOf(DomainError.Validation::class.java, failure.error)
                assertEquals("CHALLENGE_UNAVAILABLE", error.code)
                val maintenance = resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE))
                val target =
                    assertInstanceOf(
                        ResolvedRunTarget::class.java,
                        assertInstanceOf(DomainResult.Success::class.java, maintenance).value,
                    )
                assertEquals(state.currentStageNumber, target.selectedStageNumber)
                assertEquals(state.maintenanceGoal, target.goal)
                assertEquals(before, state)
            }
        }

    @TestFactory
    fun `다른 사다리나 소유자와 범위 밖 현재 단계는 목표로 해석하지 않는다`(): List<DynamicTest> {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val state = state(ladder)
        val invalidInputs =
            listOf(
                "사다리 id 불일치" to (state.copy(ladderId = Id(UUID(0, 99))) to ladder),
                "상태 소유자 불일치" to (state.copy(userId = Id(UUID(0, 99))) to ladder),
                "사다리 소유자 불일치" to (state to ladder.copy(userId = Id(UUID(0, 99)))),
                "현재 단계가 사다리 첫 단계 미만" to (state.copy(currentStageNumber = 0) to ladder),
                "현재 단계가 최고 단계 초과" to (state.copy(currentStageNumber = ladder.maxStageNumber + 1) to ladder),
                "상태와 사다리 축 불일치" to (state.copy(axis = Axis.DISTANCE) to ladder),
                "사다리 단계 수가 30 초과" to (state to ladder.copy(maxStageNumber = 31)),
                "사다리 첫 목표 축 불일치" to (state to ladder.copy(firstStageGoal = firstGoal(Axis.DISTANCE))),
                "규칙 버전 미지원" to (state to ladder.copy(ruleVersion = "stage-unknown")),
                "저장된 최고 단계가 계산 결과와 다름" to (state to ladder.copy(maxStageNumber = 29)),
                "상태의 첫 단계 불일치" to (state.copy(firstStageNumber = 2) to ladder),
                "상태의 첫 목표 불일치" to (state.copy(firstStageGoal = currentGoal(Axis.DURATION)) to ladder),
            )

        return invalidInputs.map { (name, input) ->
            DynamicTest.dynamicTest(name) {
                val (invalidState, invalidLadder) = input
                for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
                    val result = resolve(invalidState, invalidLadder, RunSelection(kind), profile(ladder))
                    val failure = assertInstanceOf(DomainResult.Failure::class.java, result)
                    val error = assertInstanceOf(DomainError.Validation::class.java, failure.error)
                    assertEquals("SELECTION_STALE", error.code)
                }
            }
        }
    }

    @Test
    fun `스테이지 상태나 사다리가 없으면 STAGE_NOT_READY다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val state = state(ladder)
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            for ((missingState, missingLadder) in listOf(null to ladder, state to null, null to null)) {
                assertEquals(
                    DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY")),
                    policy.resolve(missingState, missingLadder, RunSelection(kind), profile(ladder)),
                )
            }
        }
    }

    @Test
    fun `다른 프로필 소유자의 스테이지로 출발하지 않는다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val foreignProfile = profile(ladder).copy(userId = Id(UUID(0, 99)))
        assertEquals(
            DomainResult.Failure(DomainError.Validation("SELECTION_STALE")),
            resolve(state(ladder), ladder, RunSelection(RunSlotKind.MAINTENANCE), foreignProfile),
        )
    }

    @TestFactory
    fun `세 축의 첫 사다리와 연속 사다리는 저장된 낮은 단계 목표와 페이스로 해석한다`(): List<DynamicTest> =
        listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD).flatMap { axis ->
            listOf(1, 31).map { first ->
                DynamicTest.dynamicTest("$axis, first=$first") {
                    val ladder = continuationLadder(axis, first)
                    val current = first + 5
                    val state = state(ladder, current)
                    val plan = plan(ladder, current)
                    // T092가 미정이어도 프로필 목표로 저장된 사다리를 다시 만들지 않는다.
                    val changedProfile =
                        profile(
                            ladder,
                        ).copy(axis = Axis.DISTANCE, goal = firstGoal(Axis.DISTANCE), targetDistanceMeters = null)
                    for (number in first until current) {
                        val selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number))
                        val step = calculator.stepAt(ladder, number)!!
                        val expected =
                            plan.maintenance!!.copy(
                                selectedStageNumber = number,
                                goal = step.maintenanceGoal,
                                paceRange = step.paceRange,
                            )
                        assertEquals(DomainResult.Success(expected), resolve(state, ladder, selection, changedProfile))
                        assertEquals(DomainResult.Success(expected), policy.resolve(plan, selection))
                        assertEquals(DomainResult.Success(expected), ResolveRunSelection()(plan, selection))
                    }
                    assertEquals(state(ladder, current), state)
                    assertEquals(current, plan.currentStageNumber)
                    assertEquals(StageSelection.Current, plan.defaultSelection!!.stage)
                    assertEquals(first..current, plan.selectableStages)
                    assertEquals(DomainResult.Success(plan.maintenance), policy.resolve(plan, RunSelection(RunSlotKind.MAINTENANCE)))
                }
            }
        }

    @TestFactory
    fun `Lower current와 사다리 밖은 stale이며 도전은 Lower 숫자와 무관하게 Current로 정규화한다`(): List<DynamicTest> =
        listOf(1, 31).flatMap { first ->
            val ladder = continuationLadder(Axis.RECORD, first)
            val current = first + 5
            listOf(Int.MIN_VALUE, first - 1, current, current + 1, Int.MAX_VALUE).map { number ->
                DynamicTest.dynamicTest("first=$first, Lower($number)") {
                    val state = state(ladder, current)
                    val plan = plan(ladder, current)
                    val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number))
                    assertEquals(stale(), resolve(state, ladder, lower))
                    assertEquals(stale(), policy.resolve(plan, lower))
                    val challenge = lower.copy(kind = RunSlotKind.CHALLENGE)
                    val expected = resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE))
                    assertEquals(expected, resolve(state, ladder, challenge))
                    assertEquals(expected, policy.resolve(plan, challenge))
                }
            }
        }

    @Test
    fun `첫 단계에는 낮은 목표가 없고 최고 단계에는 낮은 유지 목표만 최대 29개 있다`() {
        val ladder = continuationLadder(Axis.DURATION, 31)
        val first = plan(ladder, 31)
        assertEquals(emptyMap<Int, ResolvedRunTarget>(), first.lowerStageTargets)
        val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(31))
        assertEquals(stale(), policy.resolve(first, lower))
        assertEquals(stale(), resolve(state(ladder, 31), ladder, lower))

        val top = plan(ladder, ladder.maxStageNumber)
        assertEquals(29, top.lowerStageTargets.size)
        assertEquals(31..60, top.selectableStages)
        assertEquals(DomainResult.Success(top.lowerStageTargets[31]), policy.resolve(top, lower))
        val challenge = lower.copy(kind = RunSlotKind.CHALLENGE)
        val unavailable = DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE"))
        assertEquals(unavailable, policy.resolve(top, challenge))
        assertEquals(unavailable, resolve(state(ladder, ladder.maxStageNumber), ladder, challenge))
    }

    @Test
    fun `현재 목표만 있는 기존 계획은 유지와 도전이 가능하고 누락된 낮은 목표는 stale이다`() {
        val ladder = ladder(firstGoal(Axis.RECORD))
        val full = plan(ladder, 6)
        val currentOnly = full.copy(lowerStageTargets = emptyMap(), selectableStages = null)
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            assertEquals(policy.resolve(full, RunSelection(kind)), policy.resolve(currentOnly, RunSelection(kind)))
        }
        assertEquals(stale(), policy.resolve(currentOnly, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))))
        assertEquals(
            stale(),
            policy.resolve(
                full.copy(lowerStageTargets = full.lowerStageTargets - 5),
                RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)),
            ),
        )
    }

    @TestFactory
    fun `계획의 낮은 목표 식별자 종류 축 목표 페이스와 범위가 어긋나면 거절한다`(): List<DynamicTest> {
        val plan = plan(continuationLadder(Axis.RECORD, 31), 36)
        val target = plan.lowerStageTargets.getValue(35)
        val invalidTargets =
            listOf(
                "사다리" to target.copy(ladderId = Id(UUID(0, 99))),
                "축" to target.copy(axis = Axis.DURATION),
                "현재 단계" to target.copy(currentStageNumber = 35),
                "선택 인덱스" to target.copy(selectedStageNumber = 34),
                "종류" to target.copy(kind = RunSlotKind.CHALLENGE),
                "도전 번호" to target.copy(challengeStageNumber = 37),
                "도전 목표" to target.copy(challengeGoal = target.goal),
                "목표 축" to target.copy(goal = firstGoal(Axis.DISTANCE)),
                "목표 기록 누락" to target.copy(goal = target.goal.copy(targetTimeMs = null)),
                "목표 기록 0" to target.copy(goal = target.goal.copy(targetTimeMs = 0)),
                "목표 거리" to target.copy(targetDistanceMeters = 3_000.0),
                "목표 거리 누락" to target.copy(targetDistanceMeters = null),
                "목표 거리 불일치" to target.copy(goal = target.goal.copy(distanceMeters = 3_000.0)),
                "불필요한 목표 값" to target.copy(goal = target.goal.copy(durationMs = 60_000)),
                "페이스 0" to target.copy(paceRange = PaceRange(0.0, 399.0)),
                "페이스 역전" to target.copy(paceRange = PaceRange(400.0, 399.0)),
                "페이스 비유한수" to target.copy(paceRange = PaceRange(369.0, Double.POSITIVE_INFINITY)),
            ).map { (name, invalid) -> name to plan.copy(lowerStageTargets = plan.lowerStageTargets + (35 to invalid)) }
        val invalidPlans =
            listOf(
                "범위 없음" to plan.copy(selectableStages = null),
                "빈 범위" to plan.copy(selectableStages = 36..31),
                "범위 시작 0" to plan.copy(selectableStages = 0..36),
                "범위 끝 불일치" to plan.copy(selectableStages = 31..37),
                "31개 단계" to plan.copy(selectableStages = 6..36),
                "요청 목표 없음" to plan.copy(lowerStageTargets = plan.lowerStageTargets - 35),
                "현재 목표 혼입" to plan.copy(lowerStageTargets = plan.lowerStageTargets + (36 to plan.maintenance!!)),
                "옛 사다리 범위 혼입" to plan.copy(lowerStageTargets = plan.lowerStageTargets + (30 to target.copy(selectedStageNumber = 30))),
                "다른 항목 손상" to plan.copy(lowerStageTargets = plan.lowerStageTargets + (31 to target)),
            )
        return (invalidTargets + invalidPlans).map { (name, invalid) ->
            DynamicTest.dynamicTest(name) {
                val selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(35))
                assertEquals(stale(), policy.resolve(invalid, selection))
                assertEquals(stale(), ResolveRunSelection()(invalid, selection))
            }
        }
    }

    private fun stale() = DomainResult.Failure(DomainError.Validation("SELECTION_STALE"))

    @TestFactory
    fun `낮은 목표의 수치가 저장 사다리 규칙 범위를 벗어나면 자르거나 현재 목표로 대체하지 않는다`(): List<DynamicTest> {
        val config = StageRuleConfig.DEFAULT
        val invalidGoals =
            listOf(
                Goal(Axis.DURATION, durationMs = config.minDurationMs - 1),
                Goal(Axis.DURATION, durationMs = config.maxDurationMs + 1),
                Goal(Axis.DISTANCE, distanceMeters = config.minDistanceMeters - 1),
                Goal(Axis.DISTANCE, distanceMeters = config.maxDistanceMeters + 1),
                Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = config.minRecordMs - 1),
            )
        return invalidGoals.map { goal ->
            DynamicTest.dynamicTest(goal.toString()) {
                val full = plan(continuationLadder(goal.axis, 31), 36)
                val invalid = full.lowerStageTargets.getValue(35).copy(goal = goal)
                val input = full.copy(lowerStageTargets = full.lowerStageTargets + (35 to invalid))
                val selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(35))
                assertEquals(stale(), policy.resolve(input, selection))
                assertEquals(stale(), ResolveRunSelection()(input, selection))
                assertEquals(invalid, input.lowerStageTargets[35])
                assertEquals(36, input.currentStageNumber)
            }
        }
    }

    private fun continuationLadder(
        axis: Axis,
        first: Int,
    ): StageLadder =
        ladder(firstGoal(axis)).let {
            if (first == 1) it else it.copy(source = LadderSource.REASSESSMENT, firstStageNumber = first, maxStageNumber = first + 29)
        }

    private fun plan(
        ladder: StageLadder,
        current: Int,
    ): TodayRunPlan {
        val state = state(ladder, current)
        val maintenance = resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE)).getOrNull()!!
        val challenge = resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE)).getOrNull()
        return TodayRunPlan(
            version = 1,
            readiness = StageReadiness.READY,
            axis = ladder.axis,
            currentStageNumber = current,
            ladderId = ladder.id,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = ladder.firstStageNumber..current,
            maintenance = maintenance,
            challenge =
                challenge?.let { ChallengeAvailability.Available(it.challengeStageNumber!!, it.goal, it.paceRange) }
                    ?: ChallengeAvailability.AwaitingNextGoal(longBreak = false),
            lowerStageTargets =
                (ladder.firstStageNumber until current).associateWith { number ->
                    val step = calculator.stepAt(ladder, number)!!
                    maintenance.copy(selectedStageNumber = number, goal = step.maintenanceGoal, paceRange = step.paceRange)
                },
        )
    }

    @TestFactory
    fun `거리 고정 여정은 저장된 고정 거리와 함께 출발 목표를 해석한다`(): List<DynamicTest> =
        listOf(
            "줄이기 10km" to
                journeyLadder(
                    Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                    Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000),
                    PaceRange(440.9, 470.9),
                    JourneyKind.REDUCE,
                ),
            "거리 버티기 5km" to
                journeyLadder(
                    Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                    Goal(Axis.DISTANCE, distanceMeters = 1_500.0),
                    PaceRange(530.0, 560.0),
                    JourneyKind.HOLD,
                ),
        ).map { (name, ladder) ->
            DynamicTest.dynamicTest(name) {
                val fixed = requireNotNull(ladder.targetDistanceMeters)
                val plan = plan(ladder, current = 2)
                assertEquals(fixed, plan.maintenance?.targetDistanceMeters)
                for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
                    val result = assertInstanceOf(DomainResult.Success::class.java, policy.resolve(plan, RunSelection(kind)))
                    val target = assertInstanceOf(ResolvedRunTarget::class.java, result.value)
                    assertEquals(fixed, target.targetDistanceMeters)
                }
                val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(1))
                assertEquals(DomainResult.Success(plan.lowerStageTargets[1]), policy.resolve(plan, lower))
            }
        }

    @TestFactory
    fun `거리 고정 여정 목표가 고정 거리와 어긋나면 출발하지 않는다`(): List<DynamicTest> {
        val reduce =
            plan(
                journeyLadder(
                    Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                    Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000),
                    PaceRange(440.9, 470.9),
                    JourneyKind.REDUCE,
                ),
                current = 2,
            )
        val maintenance = requireNotNull(reduce.maintenance)
        return listOf(
            "고정 거리보다 긴 목표" to maintenance.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 10_500.0)),
            "줄이기 목표 거리가 고정 거리와 다름" to maintenance.copy(goal = maintenance.goal.copy(distanceMeters = 9_000.0)),
            "목표 거리 없음" to maintenance.copy(goal = Goal(Axis.DISTANCE, durationMs = 60_000)),
        ).map { (name, target) ->
            DynamicTest.dynamicTest(name) {
                assertEquals(stale(), policy.resolve(reduce.copy(maintenance = target), RunSelection(RunSlotKind.MAINTENANCE)))
            }
        }
    }

    private fun journeyLadder(
        goal: Goal,
        first: Goal,
        pace: PaceRange,
        kind: JourneyKind,
    ): StageLadder =
        StageRuleEngineImpl()
            .createInitialLadder(
                LadderReservation(
                    id = Id(UUID(0, 3)),
                    userId = userId,
                    measurementId = measurementId,
                    axis = goal.axis,
                    goal = goal,
                    recommendedFirstGoal = first,
                    reason = "MEASURED",
                    recommendedPace = pace,
                    choice = null,
                    selectedFirstGoal = null,
                    selectedAt = null,
                    boundary = ReservationBoundary.INITIAL_SELECTION,
                    status = LadderReservationStatus.AWAITING_SELECTION,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                    journeyKind = kind,
                ),
                LadderChoice.DEFAULT,
                3,
                clock,
            ).ladder

    @Test
    fun `목표와 페이스는 상태 캐시가 아니라 사다리의 현재 단계에서 계산한다`() {
        val ladder = ladder(firstGoal(Axis.RECORD))
        val state = state(ladder)
        val staleCache =
            state.copy(
                maintenanceGoal = firstGoal(Axis.RECORD),
                challengeGoal = null,
                targetPace = ladder.firstPaceRange,
            )
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            val selection = RunSelection(kind)
            assertEquals(resolve(state, ladder, selection), resolve(staleCache, ladder, selection))
        }
    }

    @Test
    fun `교체 사다리는 이어 붙인 단계 번호로 유지와 도전을 해석한다`() {
        val ladder =
            ladder(firstGoal(Axis.DURATION)).copy(
                source = LadderSource.REASSESSMENT,
                firstStageNumber = 31,
                maxStageNumber = 60,
            )
        val state = state(ladder, current = 35)
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            val result = assertInstanceOf(DomainResult.Success::class.java, resolve(state, ladder, RunSelection(kind)))
            val target = assertInstanceOf(ResolvedRunTarget::class.java, result.value)
            assertEquals(35, target.currentStageNumber)
            assertEquals(35, target.selectedStageNumber)
            assertEquals(if (kind == RunSlotKind.CHALLENGE) 36 else null, target.challengeStageNumber)
            assertEquals(if (kind == RunSlotKind.CHALLENGE) challengeGoal(Axis.DURATION) else currentGoal(Axis.DURATION), target.goal)
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `홈에서 고른 높은 단계 도전은 그 단계의 유지 목표와 페이스를 그대로 쓴다`(axis: Axis) {
        // FR-019·FR-006(2026-11-05): 5단계에서 8단계를 고르면 8단계 기록 유지 목표·페이스로 달린다.
        val ladder = ladder(firstGoal(axis))
        val state = state(ladder)
        for (number in listOf(6, 8, ladder.maxStageNumber)) {
            val step = requireNotNull(calculator.stepAt(ladder, number))
            val result = resolve(state, ladder, RunSelection.challenge(number))
            assertEquals(
                DomainResult.Success(
                    ResolvedRunTarget(
                        kind = RunSlotKind.CHALLENGE,
                        axis = axis,
                        targetDistanceMeters = ladder.targetDistanceMeters,
                        ladderId = ladder.id,
                        currentStageNumber = 5,
                        selectedStageNumber = 5,
                        challengeStageNumber = number,
                        challengeGoal = step.maintenanceGoal,
                        goal = step.maintenanceGoal,
                        paceRange = step.paceRange,
                    ),
                ),
                result,
                "axis=$axis, target=$number",
            )
        }
        // 대상을 고르지 않으면 주간 기본 배치와 같은 현재 + 1이다.
        assertEquals(resolve(state, ladder, RunSelection.challenge(6)), resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE)))
        assertEquals(state(ladder), state)
    }

    @Test
    fun `도전 대상이 현재 이하면 stale이고 사다리 최고 단계를 넘으면 도전할 수 없다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val state = state(ladder)
        for (number in listOf(Int.MIN_VALUE, 0, 1, 4, 5)) {
            assertEquals(stale(), resolve(state, ladder, RunSelection.challenge(number)), "target=$number")
        }
        for (number in listOf(ladder.maxStageNumber + 1, Int.MAX_VALUE)) {
            val failure = assertInstanceOf(DomainResult.Failure::class.java, resolve(state, ladder, RunSelection.challenge(number)))
            assertEquals("CHALLENGE_UNAVAILABLE", assertInstanceOf(DomainError.Validation::class.java, failure.error).code)
        }
        // 기록 유지 선택은 남아 있는 도전 대상을 읽지 않는다.
        assertEquals(
            resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE)),
            resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE, challengeTargetStage = 8)),
        )
    }

    @Test
    fun `계획의 도전 대상 목록으로 높은 단계를 해석하고 어긋난 대상은 거절한다`() {
        val ladder = ladder(firstGoal(Axis.RECORD))
        val state = state(ladder)
        val plan = plan(ladder, 5)
        val targets =
            (6..ladder.maxStageNumber).associateWith { number ->
                resolve(state, ladder, RunSelection.challenge(number)).getOrNull()!!
            }
        val full = plan.copy(challengeTargets = targets)

        assertEquals(DomainResult.Success(targets.getValue(8)), policy.resolve(full, RunSelection.challenge(8)))
        assertEquals(DomainResult.Success(targets.getValue(8)), ResolveRunSelection()(full, RunSelection.challenge(8)))
        // 현재 + 1은 대상 목록이 없는 기존 계획에서도 기본 도전으로 해석한다.
        assertEquals(policy.resolve(plan, RunSelection(RunSlotKind.CHALLENGE)), policy.resolve(plan, RunSelection.challenge(6)))
        assertEquals(DomainResult.Success(targets.getValue(6)), policy.resolve(full, RunSelection(RunSlotKind.CHALLENGE)))

        val unavailable = assertInstanceOf(DomainResult.Failure::class.java, policy.resolve(plan, RunSelection.challenge(8)))
        assertEquals("CHALLENGE_UNAVAILABLE", assertInstanceOf(DomainError.Validation::class.java, unavailable.error).code)
        assertEquals(stale(), policy.resolve(full, RunSelection.challenge(5)))
        assertEquals(stale(), policy.resolve(full, RunSelection.challenge(3)))
        val eighth = targets.getValue(8)
        val broken =
            listOf(
                eighth.copy(challengeStageNumber = 7),
                eighth.copy(goal = targets.getValue(7).goal),
                eighth.copy(challengeGoal = targets.getValue(7).goal),
                eighth.copy(currentStageNumber = 6),
                eighth.copy(selectedStageNumber = 8),
                eighth.copy(kind = RunSlotKind.MAINTENANCE),
                eighth.copy(ladderId = Id(UUID(0, 99))),
                eighth.copy(paceRange = PaceRange(400.0, 300.0)),
            )
        for (target in broken) {
            val input = full.copy(challengeTargets = targets + (8 to target))
            assertEquals(stale(), policy.resolve(input, RunSelection.challenge(8)), "$target")
        }
        val maxReached = plan(ladder, ladder.maxStageNumber)
        val failure = assertInstanceOf(DomainResult.Failure::class.java, policy.resolve(maxReached, RunSelection.challenge(8)))
        assertEquals("CHALLENGE_UNAVAILABLE", assertInstanceOf(DomainError.Validation::class.java, failure.error).code)
    }

    private fun resolve(
        state: StageState,
        ladder: StageLadder,
        selection: RunSelection,
        profile: UserProfile = profile(ladder),
    ): DomainResult<ResolvedRunTarget> = policy.resolve(state, ladder, selection, profile)

    private fun ladder(goal: Goal): StageLadder =
        calculator.create(
            source = LadderSource.FIRST_ASSESSMENT,
            axis = goal.axis,
            targetDistanceMeters = if (goal.axis == Axis.RECORD) goal.distanceMeters else null,
            firstGoal = goal,
            firstPace = if (goal.axis == Axis.RECORD) PaceRange(417.0, 447.0) else PaceRange(345.0, 375.0),
            firstStageNumber = 1,
            basis = LadderBasis(userId, ladderReservationId = Id(UUID(0, 3)), basisMeasurementId = measurementId),
            clock = clock,
        )

    private fun state(
        ladder: StageLadder,
        current: Int = 5,
    ): StageState {
        val step = requireNotNull(calculator.stepAt(ladder, current))
        return StageState(
            userId = userId,
            currentStageNumber = current,
            reachedAt = now,
            axis = ladder.axis,
            maintenanceGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladderId = ladder.id,
            firstStageNumber = ladder.firstStageNumber,
            firstStageGoal = ladder.firstStageGoal,
            assessmentId = measurementId,
            weeklyCompletedRuns = 0,
            belongingWeek = LocalDate.of(2026, 10, 19),
        )
    }

    private fun profile(ladder: StageLadder): UserProfile =
        UserProfile.initial(userId).copy(
            experience = Experience.CURRENT,
            continuousRunAnswerMinutes = 20,
            axis = ladder.axis,
            targetDistanceMeters = ladder.targetDistanceMeters,
            goal = ladder.firstStageGoal,
            weeklyFrequency = 3,
        )

    private fun firstGoal(axis: Axis): Goal =
        when (axis) {
            Axis.DURATION -> Goal(axis, durationMs = 720_000L)
            Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
            Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        }

    private fun currentGoal(axis: Axis): Goal =
        when (axis) {
            Axis.DURATION -> Goal(axis, durationMs = 1_200_000L)
            Axis.DISTANCE -> Goal(axis, distanceMeters = 3_000.0)
            Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 1_920_000L)
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        }

    private fun challengeGoal(axis: Axis): Goal =
        when (axis) {
            Axis.DURATION -> Goal(axis, durationMs = 1_320_000L)
            Axis.DISTANCE -> Goal(axis, distanceMeters = 3_300.0)
            Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L)
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        }
}
