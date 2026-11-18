package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.JourneyKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.util.UUID

/** T115: 시작 당시 여정 종류로 완료 기준을 고른다(FR-011, FR-036, FR-037). 저장된 `completed`가 있으면 그 값이 먼저다. */
class CompletionRuleTest {
    private val rule = CompletionRule()
    private val endedAt = Instant.parse("2026-10-19T01:00:00Z")

    @ParameterizedTest
    @MethodSource("journeyStarts")
    fun `저장된 completed가 true면 여정 종류별 기준이 미달이어도 완료다`(
        kind: JourneyKind?,
        goal: Goal,
    ) {
        val tracking =
            tracking().copy(
                completed = true,
                durationGoalAchieved = false,
                movingMs = 1_000L,
                elapsedMs = 1_000L,
                maxContinuousMovingMs = 1_000L,
                maxContinuousDistanceMeters = 1.0,
                distanceMeters = 1.0,
            )

        assertTrue(rule.isCompleted(snapshot(goal), tracking, kind))
    }

    @ParameterizedTest
    @MethodSource("journeyStarts")
    fun `저장된 completed가 false면 여정 종류별 기준을 채워도 미완료다`(
        kind: JourneyKind?,
        goal: Goal,
    ) {
        val tracking =
            tracking().copy(
                completed = false,
                durationGoalAchieved = true,
                movingMs = 7_200_000L,
                elapsedMs = 7_200_000L,
                maxContinuousMovingMs = 7_200_000L,
                maxContinuousDistanceMeters = 20_000.0,
                distanceMeters = 20_000.0,
            )

        assertFalse(rule.isCompleted(snapshot(goal), tracking, kind))
    }

    @ParameterizedTest
    @EnumSource(value = JourneyKind::class, names = ["EXTEND", "HOLD"])
    fun `늘리기와 시간 버티기는 최대 연속 이동 시간 달성 플래그로만 완료를 본다`(kind: JourneyKind) {
        val start = snapshot(durationGoal(kind))

        assertTrue(rule.isCompleted(start, tracking().copy(durationGoalAchieved = true, movingMs = 1_000L, elapsedMs = 1_000L), kind))
        for (achieved in listOf(false, null)) {
            val tracking =
                tracking().copy(
                    durationGoalAchieved = achieved,
                    movingMs = 2_400_000L,
                    elapsedMs = 2_700_000L,
                    maxContinuousMovingMs = 600_000L,
                    distanceMeters = 10_000.0,
                )
            assertFalse(rule.isCompleted(start, tracking, kind), "누적 이동 시간·거리로 완료하지 않는다: $kind, $achieved")
        }
    }

    @Test
    fun `늘리기는 고정 시간 안 거리가 목표보다 짧아도 고정 시간을 채우면 완료다`() {
        // US2-11: 30분 동안 4.10km 도전에서 4.05km. 완료는 고정 시간, 통과는 009 report가 맡는다.
        val start = snapshot(Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4_100.0))
        val tracking =
            tracking().copy(
                durationGoalAchieved = true,
                movingMs = 1_800_000L,
                elapsedMs = 1_800_000L,
                maxContinuousMovingMs = 1_800_000L,
                distanceMeters = 4_050.0,
            )

        assertTrue(rule.isCompleted(start, tracking, JourneyKind.EXTEND))
    }

    @Test
    fun `시간 버티기는 최대 연속 시간이 목표 이상이어도 달성 플래그를 대신 계산하지 않는다`() {
        val tracking =
            tracking().copy(
                durationGoalAchieved = null,
                movingMs = 1_200_000L,
                elapsedMs = 1_200_000L,
                maxContinuousMovingMs = 1_200_000L,
            )

        assertFalse(rule.isCompleted(snapshot(Goal(Axis.DURATION, durationMs = 540_000L)), tracking, JourneyKind.HOLD))
    }

    @Test
    fun `거리 버티기는 쉬지 않고 이어 간 거리가 목표 이상일 때만 완료다`() {
        val start = snapshot(Goal(Axis.DISTANCE, distanceMeters = 900.0))
        val cases = listOf(899.999 to false, 900.0 to true, 900.001 to true)

        for ((continuous, expected) in cases) {
            val tracking = tracking().copy(distanceMeters = 3_000.0, maxContinuousDistanceMeters = continuous)

            assertEquals(expected, rule.isCompleted(start, tracking, JourneyKind.HOLD), "continuous=$continuous")
        }
    }

    @Test
    fun `거리 버티기는 총 거리와 시간 달성으로 끊긴 구간을 보충하지 않는다`() {
        val start = snapshot(Goal(Axis.DISTANCE, distanceMeters = 900.0))
        for (continuous in listOf(600.0, null)) {
            val tracking =
                tracking().copy(
                    distanceMeters = 3_000.0,
                    maxContinuousDistanceMeters = continuous,
                    durationGoalAchieved = true,
                    maxContinuousMovingMs = 3_600_000L,
                    movingMs = 3_600_000L,
                    elapsedMs = 3_600_000L,
                )

            assertFalse(rule.isCompleted(start, tracking, JourneyKind.HOLD), "continuous=$continuous")
        }
    }

    @Test
    fun `줄이기는 목표 기록보다 느려도 고정 거리를 채우면 완료이고 연속 거리는 보지 않는다`() {
        val start = snapshot(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L))
        val cases = listOf(4_999.999 to false, 5_000.0 to true, 5_000.001 to true)

        for ((distance, expected) in cases) {
            val tracking =
                tracking().copy(
                    distanceMeters = distance,
                    maxContinuousDistanceMeters = null,
                    movingMs = 1_880_000L,
                    elapsedMs = 1_880_000L,
                    averagePaceSecPerKm = 376.0,
                )

            assertEquals(expected, rule.isCompleted(start, tracking, JourneyKind.REDUCE), "distance=$distance")
        }
    }

    @Test
    fun `줄이기는 시간 달성과 긴 이동 시간으로 거리 미달을 보충하지 않는다`() {
        val start = snapshot(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L))
        val tracking =
            tracking().copy(
                distanceMeters = 4_999.0,
                durationGoalAchieved = true,
                movingMs = 3_600_000L,
                elapsedMs = 3_600_000L,
                maxContinuousMovingMs = 3_600_000L,
            )

        assertFalse(rule.isCompleted(start, tracking, JourneyKind.REDUCE))
    }

    @Test
    fun `stage-1 RECORD 기록은 여정 종류 없이 줄이기와 같이 목표 거리로 계산한다`() {
        val start = snapshot(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L))
        val cases = listOf(4_999.999 to false, 5_000.0 to true)

        for ((distance, expected) in cases) {
            val tracking = tracking().copy(distanceMeters = distance, durationGoalAchieved = false, averagePaceSecPerKm = 376.0)

            assertEquals(expected, rule.isCompleted(start, tracking, journeyKind = null), "distance=$distance")
            assertEquals(expected, rule.isCompleted(start, tracking), "기본값도 여정 종류 없음이다")
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [false])
    fun `stage-1 시간 기록은 여정 종류 없이 연속 달성 플래그로 계산한다`(achieved: Boolean?) {
        val start = snapshot(Goal(Axis.DURATION, durationMs = 1_200_000L))

        assertTrue(rule.isCompleted(start, tracking().copy(durationGoalAchieved = true), journeyKind = null))
        val long = tracking().copy(durationGoalAchieved = achieved, movingMs = 2_400_000L, elapsedMs = 2_400_000L)
        assertFalse(rule.isCompleted(start, long, null))
    }

    @Test
    fun `stage-1 거리 기록은 여정 종류 없이 총 거리로 계산한다`() {
        val start = snapshot(Goal(Axis.DISTANCE, distanceMeters = 3_000.0))

        assertTrue(rule.isCompleted(start, tracking().copy(distanceMeters = 3_000.0), journeyKind = null))
        assertFalse(rule.isCompleted(start, tracking().copy(distanceMeters = 2_999.999), journeyKind = null))
    }

    @Test
    fun `완료는 이후 목표 변경과 관계없이 출발 때 저장한 목표와 여정 종류로 판단한다`() {
        val savedStart = snapshot(Goal(Axis.DISTANCE, distanceMeters = 3_000.0, targetTimeMs = 1_080_000L))
        val laterStart = savedStart.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_800_000L), stageNumber = 6)
        val tracking = tracking().copy(distanceMeters = 3_000.0)

        assertTrue(rule.isCompleted(savedStart, tracking, JourneyKind.REDUCE))
        assertFalse(rule.isCompleted(laterStart, tracking, JourneyKind.REDUCE))
        assertEquals(null, tracking.completed)
    }

    @Test
    fun `여정 종류와 맞지 않는 축의 목표로는 완료를 만들지 않는다`() {
        val tracking =
            tracking().copy(
                durationGoalAchieved = true,
                distanceMeters = 10_000.0,
                maxContinuousDistanceMeters = 10_000.0,
            )

        val mismatched =
            listOf(
                JourneyKind.EXTEND to Goal(Axis.DISTANCE, distanceMeters = 3_000.0, targetTimeMs = 1_080_000L),
                JourneyKind.REDUCE to Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4_000.0),
                JourneyKind.HOLD to Goal(Axis.RECORD, distanceMeters = 3_000.0, targetTimeMs = 1_080_000L),
            )

        for ((kind, goal) in mismatched) {
            assertFalse(rule.isCompleted(snapshot(goal), tracking, kind), "$kind, $goal")
        }
    }

    @ParameterizedTest
    @EnumSource(JourneyKind::class)
    fun `목표가 없거나 기준 값이 없으면 이동량과 달성 플래그만으로 완료를 만들지 않는다`(kind: JourneyKind) {
        val tracking = tracking().copy(distanceMeters = 10_000.0, maxContinuousDistanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(snapshot(null), tracking, kind))
        if (kind != JourneyKind.EXTEND) {
            // 거리 목표에 거리가 없으면 0미터 목표로 취급하지 않는다.
            assertFalse(rule.isCompleted(snapshot(Goal(Axis.DISTANCE)), tracking, kind))
        }
    }

    @Test
    fun `체중 목표는 완료를 계산하는 달리기 축이 아니다`() {
        val start = snapshot(Goal(Axis.WEIGHT, targetWeightKg = 65.0, periodWeeks = 8))
        val tracking = tracking().copy(distanceMeters = 10_000.0, durationGoalAchieved = true)

        assertFalse(rule.isCompleted(start, tracking))
    }

    private fun tracking(): Tracking = Tracking.empty().copy(endedAt = endedAt)

    private fun durationGoal(kind: JourneyKind): Goal =
        if (kind == JourneyKind.EXTEND) {
            Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4_100.0)
        } else {
            Goal(Axis.DURATION, durationMs = 540_000L)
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

    companion object {
        @JvmStatic
        fun journeyStarts(): List<Arguments> =
            listOf(
                Arguments.of(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4_100.0)),
                Arguments.of(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L)),
                Arguments.of(JourneyKind.HOLD, Goal(Axis.DURATION, durationMs = 540_000L)),
                Arguments.of(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 900.0)),
                Arguments.of(null, Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_860_000L)),
                Arguments.of(null, Goal(Axis.DURATION, durationMs = 1_200_000L)),
            )
    }
}
