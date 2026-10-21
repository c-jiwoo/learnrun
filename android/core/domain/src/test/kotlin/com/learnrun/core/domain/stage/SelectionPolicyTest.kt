package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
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
                    intervalStyle = null,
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
                intervalStyle = null,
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
            "30단계" to ladder(firstGoal(Axis.DURATION)),
            "시간 상한" to ladder(Goal(Axis.DURATION, durationMs = 7_200_000L)),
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

    @Test
    fun `아직 구현하지 않은 낮은 단계 유지와 인터벌을 현재 단계 유지로 대체하지 않는다`() {
        val ladder = ladder(firstGoal(Axis.DURATION))
        val state = state(ladder)
        for (selection in listOf(
            RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4)),
            RunSelection(RunSlotKind.INTERVAL),
        )) {
            assertEquals(
                DomainResult.Failure(DomainError.Unavailable()),
                resolve(state, ladder, selection),
            )
        }
    }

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
