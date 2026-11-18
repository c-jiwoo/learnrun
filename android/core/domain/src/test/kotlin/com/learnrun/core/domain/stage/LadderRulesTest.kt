package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class LadderRulesTest {
    private val rules: LadderRules = DefaultLadderRules()
    private val calculator = LadderCalculator()

    @Test
    fun `003이 읽는 증가분은 양수 크기와 실제 규칙 버전을 제공한다`() {
        assertEquals(GoalStep(Axis.DURATION, 120_000L), rules.increment(Axis.DURATION))
        assertEquals(GoalStep(Axis.DISTANCE, 300L), rules.increment(Axis.DISTANCE))
        assertEquals(GoalStep(Axis.RECORD, 60_000L), rules.increment(Axis.RECORD))
        assertEquals("stage-1.0.0", rules.ruleVersion)
    }

    // core:fixtures는 core:domain에 의존하므로 FakeLadderRules를 가져오지 않고 같은 입력·기대값으로 계약을 확인한다.
    @TestFactory
    fun `003 FakeLadderRules와 같은 축별 범위 사례를 처리한다`(): List<DynamicTest> =
        listOf(
            Goal(Axis.DURATION, durationMs = 40_000L) to Goal(Axis.DURATION, durationMs = 60_000L),
            Goal(Axis.DURATION, durationMs = 14_880_000L) to Goal(Axis.DURATION, durationMs = 14_400_000L),
            Goal(Axis.DURATION, durationMs = 960_000L) to Goal(Axis.DURATION, durationMs = 960_000L),
            Goal(Axis.DISTANCE, distanceMeters = -60.0) to Goal(Axis.DISTANCE, distanceMeters = 100.0),
            Goal(Axis.DISTANCE, distanceMeters = 50_000.0) to Goal(Axis.DISTANCE, distanceMeters = 42_195.0),
            Goal(Axis.DISTANCE, distanceMeters = 1_960.0) to Goal(Axis.DISTANCE, distanceMeters = 1_960.0),
            record(0L) to record(1_000L),
            record(1_950_000L) to record(1_950_000L),
        ).map { (input, expected) ->
            DynamicTest.dynamicTest("clamp $input") {
                assertEquals(expected, rules.clamp(input.axis, input, targetDistance(input)))
            }
        }

    @TestFactory
    fun `003 FakeLadderRules와 같은 다음 목표와 수치 상한을 제공한다`(): List<DynamicTest> =
        listOf(
            Goal(Axis.DURATION, durationMs = 1_200_000L) to Goal(Axis.DURATION, durationMs = 1_320_000L),
            Goal(Axis.DISTANCE, distanceMeters = 3_000.0) to Goal(Axis.DISTANCE, distanceMeters = 3_300.0),
            record(1_920_000L) to record(1_860_000L),
            Goal(Axis.DURATION, durationMs = 14_340_000L) to Goal(Axis.DURATION, durationMs = 14_400_000L),
            Goal(Axis.DISTANCE, distanceMeters = 42_100.0) to Goal(Axis.DISTANCE, distanceMeters = 42_195.0),
            record(30_000L) to record(1_000L),
            Goal(Axis.DURATION, durationMs = 14_400_000L) to null,
            Goal(Axis.DISTANCE, distanceMeters = 42_195.0) to null,
            record(1_000L) to null,
        ).map { (input, expected) ->
            DynamicTest.dynamicTest("nextStageGoal $input") {
                assertEquals(expected, rules.nextStageGoal(input.axis, input, targetDistance(input)))
            }
        }

    @Test
    fun `기록 줄이기는 지정한 목표 거리를 쓰고 이후 단계에서도 유지한다`() {
        val input = record(1_920_000L).copy(distanceMeters = 3_000.0)
        assertEquals(record(1_920_000L), rules.clamp(Axis.RECORD, input, 5_000.0))
        assertEquals(record(1_860_000L), rules.nextStageGoal(Axis.RECORD, input, 5_000.0))
        assertEquals(input, rules.clamp(Axis.RECORD, input, null))
        assertEquals(input.copy(targetTimeMs = 1_860_000L), rules.nextStageGoal(Axis.RECORD, input, null))
    }

    @TestFactory
    fun `범위 자르기와 각 단계의 다음 목표는 LadderCalculator와 일치한다`(): List<DynamicTest> =
        listOf(
            Goal(Axis.DURATION, durationMs = 0L),
            Goal(Axis.DURATION, durationMs = 1_200_000L),
            Goal(Axis.DURATION, durationMs = 14_340_000L),
            Goal(Axis.DURATION, durationMs = Long.MAX_VALUE),
            Goal(Axis.DISTANCE, distanceMeters = 0.0),
            Goal(Axis.DISTANCE, distanceMeters = 3_000.0),
            Goal(Axis.DISTANCE, distanceMeters = 42_100.0),
            Goal(Axis.DISTANCE, distanceMeters = Double.MAX_VALUE),
            record(0L),
            record(1_920_000L),
            record(30_000L),
            record(Long.MAX_VALUE),
        ).map { input ->
            DynamicTest.dynamicTest("calculator $input") {
                val ladder = createLadder(input)
                assertEquals(ladder.ruleVersion, rules.ruleVersion)
                assertEquals(ladder.firstStageGoal, rules.clamp(input.axis, input, targetDistance(input)))
                (ladder.firstStageNumber..ladder.maxStageNumber).forEach { number ->
                    val step = requireNotNull(calculator.stepAt(ladder, number))
                    val next = rules.nextStageGoal(input.axis, step.maintenanceGoal, targetDistance(input))
                    if (!step.isMaxStage) {
                        assertEquals(step.challengeGoal, next)
                    } else if (ladder.maxStageNumber - ladder.firstStageNumber < 29) {
                        assertNull(next)
                    }
                }
            }
        }

    @Test
    fun `사다리 30단계 제한은 수치만 받는 nextStageGoal에 적용하지 않는다`() {
        val ladder = createLadder(Goal(Axis.DURATION, durationMs = 60_000L))
        assertEquals(30, ladder.maxStageNumber)
        val last = requireNotNull(calculator.stepAt(ladder, 30))
        assertNull(last.challengeGoal)
        assertNull(calculator.stepAt(ladder, 31))
        assertNotNull(rules.nextStageGoal(Axis.DURATION, last.maintenanceGoal, null))
        assertEquals(
            Goal(Axis.DURATION, durationMs = 3_660_000L),
            rules.nextStageGoal(Axis.DURATION, last.maintenanceGoal, null),
        )
    }

    @Test
    fun `체중 목표는 증가분 범위 다음 목표 모두에서 거절한다`() {
        val weight = Goal(Axis.WEIGHT, targetWeightKg = 63.0)
        assertThrows(IllegalArgumentException::class.java) { rules.increment(Axis.WEIGHT) }
        assertThrows(IllegalArgumentException::class.java) { rules.clamp(Axis.WEIGHT, weight, null) }
        assertThrows(IllegalArgumentException::class.java) { rules.nextStageGoal(Axis.WEIGHT, weight, null) }
    }

    @Test
    fun `축 불일치와 유한하지 않은 거리는 거절한다`() {
        val distance = Goal(Axis.DISTANCE, distanceMeters = 3_000.0)
        assertThrows(IllegalArgumentException::class.java) { rules.clamp(Axis.DURATION, distance, null) }
        assertThrows(IllegalArgumentException::class.java) { rules.nextStageGoal(Axis.DURATION, distance, null) }
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach { invalid ->
            val goal = distance.copy(distanceMeters = invalid)
            assertThrows(IllegalArgumentException::class.java) { rules.clamp(Axis.DISTANCE, goal, null) }
            assertThrows(IllegalArgumentException::class.java) { rules.nextStageGoal(Axis.DISTANCE, goal, null) }
            assertThrows(IllegalArgumentException::class.java) { rules.clamp(Axis.RECORD, record(60_000L), invalid) }
        }
    }

    private fun createLadder(goal: Goal) =
        calculator.create(
            source = LadderSource.FIRST_ASSESSMENT,
            axis = goal.axis,
            targetDistanceMeters = targetDistance(goal),
            firstGoal = goal,
            firstPace = PaceRange(345.0, 375.0),
            firstStageNumber = 1,
            basis =
                LadderBasis(
                    userId = Id(UUID.fromString("00000000-0000-4000-8000-000000000001")),
                    ladderReservationId = Id(UUID.fromString("00000000-0000-4000-8000-000000000002")),
                    basisMeasurementId = Id(UUID.fromString("00000000-0000-4000-8000-000000000003")),
                ),
            clock =
                object : Clock {
                    override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                    override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
                },
        )

    private fun targetDistance(goal: Goal): Double? = if (goal.axis == Axis.RECORD) goal.distanceMeters else null

    private fun record(timeMs: Long): Goal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = timeMs)
}
