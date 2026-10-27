package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.interval.IntervalSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.util.UUID

class CompletionRuleTest {
    private val rule = CompletionRule()
    private val endedAt = Instant.parse("2026-10-19T01:00:00Z")

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `저장된 completed가 true면 시간과 거리가 미달이어도 완료다`(axis: Axis) {
        val tracking =
            tracking().copy(
                completed = true,
                durationGoalAchieved = false,
                movingMs = 1_000L,
                elapsedMs = 1_000L,
                maxContinuousMovingMs = 1_000L,
                distanceMeters = 1.0,
            )

        assertTrue(rule.isCompleted(start = snapshot(goal(axis)), tracking = tracking))
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `저장된 completed가 false면 시간과 거리를 채워도 미완료다`(axis: Axis) {
        val tracking =
            tracking().copy(
                completed = false,
                durationGoalAchieved = true,
                movingMs = 3_600_000L,
                elapsedMs = 3_600_000L,
                maxContinuousMovingMs = 3_600_000L,
                distanceMeters = 10_000.0,
            )

        assertFalse(rule.isCompleted(start = snapshot(goal(axis)), tracking = tracking))
    }

    @Test
    fun `옛 시간 기록은 durationGoalAchieved가 true면 다른 시간값을 다시 비교하지 않는다`() {
        val tracking =
            tracking().copy(
                durationGoalAchieved = true,
                movingMs = 1_000L,
                elapsedMs = 1_000L,
                maxContinuousMovingMs = null,
                distanceMeters = 0.0,
            )

        assertTrue(rule.isCompleted(snapshot(goal(Axis.DURATION)), tracking, intervals = null))
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [false])
    fun `옛 시간 기록은 누적 이동 시간이 길고 거리를 채워도 연속 달성이 없으면 미완료다`(achieved: Boolean?) {
        val tracking =
            tracking().copy(
                durationGoalAchieved = achieved,
                movingMs = 2_400_000L,
                elapsedMs = 2_700_000L,
                maxContinuousMovingMs = 600_000L,
                distanceMeters = 10_000.0,
            )

        assertFalse(rule.isCompleted(snapshot(goal(Axis.DURATION)), tracking))
    }

    @Test
    fun `옛 시간 기록은 최대 연속 시간이 목표 이상이어도 달성 플래그를 대신 계산하지 않는다`() {
        val tracking =
            tracking().copy(
                durationGoalAchieved = null,
                movingMs = 1_200_000L,
                elapsedMs = 1_200_000L,
                maxContinuousMovingMs = 1_200_000L,
            )

        assertFalse(rule.isCompleted(snapshot(goal(Axis.DURATION)), tracking))
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DISTANCE", "RECORD"])
    fun `옛 거리와 기록 축은 저장된 목표 거리의 직전 정각 초과를 구분한다`(axis: Axis) {
        val start = snapshot(goal(axis))
        val cases = listOf(2_999.999 to false, 3_000.0 to true, 3_000.001 to true)

        for ((distance, expected) in cases) {
            val tracking = tracking().copy(distanceMeters = distance, durationGoalAchieved = false)

            assertEquals(expected, rule.isCompleted(start, tracking), "axis=$axis, distance=$distance")
        }
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DISTANCE", "RECORD"])
    fun `옛 거리와 기록 축은 시간 달성과 긴 이동 시간으로 거리 미달을 보충하지 않는다`(axis: Axis) {
        val tracking =
            tracking().copy(
                distanceMeters = 2_999.999,
                durationGoalAchieved = true,
                movingMs = 3_600_000L,
                elapsedMs = 3_600_000L,
                maxContinuousMovingMs = 3_600_000L,
            )

        assertFalse(rule.isCompleted(snapshot(goal(axis)), tracking))
    }

    @Test
    fun `옛 기록 줄이기는 목표 기록보다 느려도 목표 거리를 채우면 완료다`() {
        val start = snapshot(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L))
        val tracking =
            tracking().copy(
                distanceMeters = 5_000.0,
                movingMs = 1_880_000L,
                elapsedMs = 1_880_000L,
                averagePaceSecPerKm = 376.0,
            )

        assertTrue(rule.isCompleted(start, tracking))
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DISTANCE", "RECORD"])
    fun `완료는 이후 목표 변경과 관계없이 각 달리기 출발 때 저장한 목표로 판단한다`(axis: Axis) {
        val savedStart = snapshot(goal(axis))
        val laterStart = savedStart.copy(goal = goal(axis).copy(distanceMeters = 5_000.0), stageNumber = 6)
        val tracking = tracking().copy(distanceMeters = 3_000.0)

        assertTrue(rule.isCompleted(savedStart, tracking))
        assertFalse(rule.isCompleted(laterStart, tracking))
        assertEquals(3_000.0, savedStart.goal?.distanceMeters)
        assertEquals(null, tracking.completed)
    }

    @Test
    fun `옛 기록에 목표가 없으면 이동량과 달성 플래그만으로 완료를 만들지 않는다`() {
        val tracking = tracking().copy(distanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(snapshot(null), tracking))
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DISTANCE", "RECORD"])
    fun `옛 거리와 기록 축에 목표 거리가 없으면 0미터 목표로 취급하지 않는다`(axis: Axis) {
        val tracking = tracking().copy(distanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(snapshot(Goal(axis)), tracking))
    }

    @Test
    fun `체중 목표는 옛 기록 완료를 계산하는 달리기 축이 아니다`() {
        val start = snapshot(Goal(Axis.WEIGHT, targetWeightKg = 65.0, periodWeeks = 8))
        val tracking = tracking().copy(distanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(start, tracking))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `인터벌도 저장된 completed를 계산 없이 그대로 쓴다`(completed: Boolean) {
        val tracking =
            IntervalSamples.completed().tracking.let {
                it.copy(completed = completed, intervalSummary = it.intervalSummary!!.copy(completed = !completed))
            }

        assertEquals(completed, rule.isCompleted(snapshot(goal(Axis.DISTANCE)), tracking))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `옛 인터벌은 구간 통계와 일반 목표 대신 저장된 요약 완료값을 쓴다`(completed: Boolean) {
        val source = IntervalSamples.completed().tracking
        val tracking =
            source.copy(
                completed = null,
                intervalSummary =
                    source.intervalSummary!!.copy(
                        completed = completed,
                        plannedWorkSegments = 100,
                        finishedWorkSegments = 0,
                        passed = !completed,
                    ),
                distanceMeters = 10_000.0,
                durationGoalAchieved = true,
            )

        for (intervals in listOf(tracking.intervals, emptyList(), null)) {
            assertEquals(completed, rule.isCompleted(snapshot(goal(Axis.DISTANCE)), tracking, intervals))
            assertEquals(completed, rule.isCompleted(snapshot(null), tracking.copy(intervals = null), intervals))
        }
        assertEquals(null, tracking.completed)
    }

    @ParameterizedTest
    @EnumSource(value = Axis::class, names = ["DURATION", "DISTANCE", "RECORD"])
    fun `인터벌 구간 인자가 있으면 일반 달리기 완료 계산으로 대신하지 않는다`(axis: Axis) {
        val tracking = tracking().copy(distanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(snapshot(goal(axis)), tracking, intervals = emptyList()))
    }

    @Test
    fun `저장된 인터벌 구간은 null 인자로 일반 거리 완료 계산을 우회할 수 없다`() {
        val tracking = tracking().copy(distanceMeters = 10_000.0, intervals = emptyList())

        assertFalse(rule.isCompleted(snapshot(goal(Axis.DISTANCE)), tracking))
        assertFalse(rule.isCompleted(snapshot(goal(Axis.DISTANCE)), tracking, intervals = null))
    }

    @Test
    fun `구간 없이 인터벌 요약만 남아도 일반 거리 완료 계산을 쓰지 않는다`() {
        val summary =
            IntervalSummary(
                variant = IntervalVariant.DEFAULT,
                source = IntervalSource.USER_SELECTED,
                stageTargetPace = PaceRange(345.0, 375.0),
                maxHeartRate = null,
                maxHeartRateEstimated = null,
                plannedWorkSegments = 1,
                finishedWorkSegments = 1,
                completed = null,
                fastAverageRatio = null,
                recoveryAverageRatio = null,
                judgeable = null,
                passed = null,
                adjustmentCount = 0,
                adjustments = emptyList(),
                finishSuggestedAt = null,
                ruleVersion = "interval-1.0.0",
            )
        val tracking = tracking().copy(distanceMeters = 10_000.0, intervalSummary = summary)

        assertFalse(rule.isCompleted(snapshot(goal(Axis.DISTANCE)), tracking))
    }

    private fun tracking(): Tracking = Tracking.empty().copy(endedAt = endedAt)

    private fun goal(axis: Axis): Goal =
        when (axis) {
            Axis.DURATION -> Goal(axis, durationMs = 1_200_000L)
            Axis.DISTANCE -> Goal(axis, distanceMeters = 3_000.0)
            Axis.RECORD -> Goal(axis, distanceMeters = 3_000.0, targetTimeMs = 1_080_000L)
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        }

    private fun snapshot(goal: Goal?): GoalSnapshot =
        GoalSnapshot(
            kind = GoalSnapshotKind.STAGE,
            goal = goal,
            ladderId = Id(UUID(0, 1)),
            stageNumber = 5,
            assessmentConfiguration = null,
            safetyLimitMs = null,
        )
}
