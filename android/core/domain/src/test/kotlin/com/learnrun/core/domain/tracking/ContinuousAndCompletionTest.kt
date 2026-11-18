package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T026: 최대 연속 이동 시간(FR-038)과 축별 완료(FR-039).
class ContinuousAndCompletionTest {
    @Test
    fun `거리 버티기의 tracker와 완료 판정은 같은 fallback 목표를 쓴다`() {
        val snapshot = TrackingStarts.distance5Km().goalSnapshot!!.copy(goal = Goal(Axis.DISTANCE))
        val tracker = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, snapshot, JourneyKind.HOLD, targetDistanceMeters = 80.0)
        assertTrue(tracker.distanceEnabled)
        assertFalse(tracker.addDistance(40.0))
        tracker.breakSegment()
        assertFalse(tracker.addDistance(40.0))
        assertEquals(
            false,
            CompletionEvaluator.evaluate(
                RunKind.MAINTENANCE,
                snapshot,
                80.0,
                null,
                80.0,
                JourneyKind.HOLD,
                tracker.maxContinuousDistanceMeters,
            ),
        )
        assertTrue(tracker.addDistance(40.0))
        assertEquals(
            true,
            CompletionEvaluator.evaluate(
                RunKind.MAINTENANCE,
                snapshot,
                80.0,
                null,
                120.0,
                JourneyKind.HOLD,
                tracker.maxContinuousDistanceMeters,
            ),
        )
        val noTarget = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, snapshot, JourneyKind.HOLD)
        assertFalse(noTarget.distanceEnabled)
        assertNull(CompletionEvaluator.evaluate(RunKind.MAINTENANCE, snapshot, null, null, 120.0, JourneyKind.HOLD))
    }

    @Test
    fun `거리 버티기는 시작 조건의 fallback보다 러닝 목표 거리를 먼저 쓴다`() {
        val snapshot = TrackingStarts.distance5Km().goalSnapshot!!.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 100.0))
        val tracker = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, snapshot, JourneyKind.HOLD, targetDistanceMeters = 80.0)
        assertFalse(tracker.addDistance(90.0))
        assertEquals(10.0, tracker.remainingDistanceMeters())
    }

    private val minute = 60_000L
    private val twentyMinutes = TrackingStarts.maintenance25Min().goalSnapshot!!.copy(goal = Goal(Axis.DURATION, durationMs = 20 * minute))

    private fun tracker(goal: Goal = Goal(Axis.DURATION, durationMs = 20 * minute)) =
        ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, twentyMinutes.copy(goal = goal))

    @Test
    fun `20분 목표에 10분·휴식 5분·10분이면 최대 10분이고 미달이다`() {
        val tracker = tracker()
        tracker.add(10 * minute)
        tracker.breakSegment()
        tracker.add(10 * minute)

        assertEquals(10 * minute, tracker.maxContinuousMovingMs)
        assertEquals(false, tracker.goalAchieved)
        assertEquals(false, CompletionEvaluator.evaluate(RunKind.MAINTENANCE, twentyMinutes, null, tracker.goalAchieved, 3_000.0))
    }

    @Test
    fun `25분 연속으로 달성한 뒤 쉬어도 달성은 그대로다`() {
        val tracker = tracker(Goal(Axis.DURATION, durationMs = 25 * minute))
        val firstReached = (1..25).map { tracker.add(minute) }
        tracker.breakSegment()
        tracker.add(minute)

        assertEquals(listOf(24), firstReached.withIndex().filter { it.value }.map { it.index })
        assertEquals(true, tracker.goalAchieved)
        assertEquals(25 * minute, tracker.maxContinuousMovingMs)
        assertEquals(0L, tracker.remainingMs())
    }

    @Test
    fun `거슬러 빼면 지금 구간과 최대가 같이 준다`() {
        val tracker = tracker()
        tracker.add(2 * minute)
        tracker.retract(4_000)

        assertEquals(2 * minute - 4_000, tracker.currentMs)
        assertEquals(2 * minute - 4_000, tracker.maxContinuousMovingMs)
    }

    @Test
    fun `거슬러 빼도 앞 구간의 최대는 남는다`() {
        val tracker = tracker()
        tracker.add(5 * minute)
        tracker.breakSegment()
        tracker.add(3 * minute)
        tracker.retract(minute)
        assertEquals(5 * minute, tracker.maxContinuousMovingMs)

        tracker.breakSegment()
        tracker.add(6 * minute)
        tracker.retract(30_000)
        assertEquals(6 * minute - 30_000, tracker.maxContinuousMovingMs)
    }

    @Test
    fun `지금 구간보다 많이 빼면 0에서 멈추고 꺼진 tracker는 그대로 null이다`() {
        val tracker = tracker()
        tracker.add(3_000)
        tracker.retract(10_000)
        assertEquals(0L, tracker.currentMs)
        assertEquals(0L, tracker.maxContinuousMovingMs)

        val disabled = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, TrackingStarts.distance5Km().goalSnapshot!!)
        disabled.retract(1_000)
        assertNull(disabled.maxContinuousMovingMs)
    }

    @Test
    fun `이어 달리기로 되돌린 뒤 거슬러 빼도 앞 구간 최대는 남는다`() {
        val tracker = tracker()
        tracker.restore(current = 2 * minute, max = 5 * minute, goalAchieved = false)
        tracker.retract(minute)
        assertEquals(5 * minute, tracker.maxContinuousMovingMs)
        assertEquals(minute, tracker.currentMs)
    }

    @Test
    fun `5km 거리 축은 5_01km면 완료다`() {
        val snapshot = TrackingStarts.distance5Km().goalSnapshot!!

        assertEquals(true, CompletionEvaluator.evaluate(RunKind.MAINTENANCE, snapshot, null, null, 5_010.0))
        assertEquals(false, CompletionEvaluator.evaluate(RunKind.MAINTENANCE, snapshot, null, null, 4_990.0))
    }

    @Test
    fun `거리 축·측정은 최대 연속 이동 시간을 남기지 않는다`() {
        assertNull(ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, TrackingStarts.distance5Km().goalSnapshot!!).maxContinuousMovingMs)
        assertNull(
            ContinuousMovingTracker.forRun(RunKind.ASSESSMENT, TrackingStarts.firstAssessment().goalSnapshot!!).maxContinuousMovingMs,
        )
        assertNull(CompletionEvaluator.evaluate(RunKind.ASSESSMENT, TrackingStarts.firstAssessment().goalSnapshot!!, null, null, 9_000.0))
    }

    @Test
    fun `신호 불량은 연속 구간을 끊지 않는다`() {
        val tracker = tracker()
        // 엔진은 신호 불량 동안에도 이동 시간을 더하고 breakSegment를 부르지 않는다.
        tracker.add(8 * minute)
        tracker.add(minute)
        tracker.add(11 * minute)

        assertEquals(true, tracker.goalAchieved)
    }

    @Test
    fun `일반 달리기의 앱 공백은 연속 구간을 끊는다`() {
        val tracker = tracker()
        tracker.add(15 * minute)
        tracker.onAppGap(gapMs = 10_000, assessment = false, limitMs = 20_000)
        tracker.add(6 * minute)

        assertEquals(15 * minute, tracker.maxContinuousMovingMs)
        assertEquals(false, tracker.goalAchieved)
    }

    @Test
    fun `측정의 20초 이하 앱 공백은 끊지 않지만 공백 시간은 더하지 않는다`() {
        val tracker = ContinuousMovingTracker(enabled = true, goalMs = null)
        tracker.add(10 * minute)
        tracker.onAppGap(gapMs = 15_000, assessment = true, limitMs = 20_000)
        tracker.add(5 * minute)

        assertEquals(15 * minute, tracker.maxContinuousMovingMs)
        assertTrue(tracker.currentMs == 15 * minute)
        tracker.onAppGap(gapMs = 35_000, assessment = true, limitMs = 20_000)
        assertFalse(tracker.currentMs > 0)
    }

    @Test
    fun `늘리기는 거리와 무관하게 연속 시간을 채우면 완료다`() {
        val goal = twentyMinutes.copy(goal = Goal(Axis.DURATION, durationMs = 20 * minute, distanceMeters = 5000.0))
        val t = ContinuousMovingTracker.forRun(RunKind.CHALLENGE, goal, com.learnrun.core.domain.model.stage.JourneyKind.EXTEND)
        t.add(20 * minute)
        assertEquals(
            true,
            CompletionEvaluator.evaluate(
                RunKind.CHALLENGE,
                goal,
                null,
                t.goalAchieved,
                3000.0,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            ),
        )
        assertEquals(
            5000.0,
            CompletionEvaluator.targetDistance(
                RunKind.CHALLENGE,
                goal,
                null,
                com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            ),
        )
    }

    @Test
    fun `거리 버티기는 누적 대신 최장 연속 거리로 완료한다`() {
        val goal = TrackingStarts.distance5Km().goalSnapshot!!.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 2000.0))
        val t = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, goal, com.learnrun.core.domain.model.stage.JourneyKind.HOLD)
        assertFalse(t.addDistance(1200.0))
        t.breakSegment()
        assertFalse(t.addDistance(800.0))
        assertEquals(1200.0, t.maxContinuousDistanceMeters)
        assertEquals(1200.0, t.remainingDistanceMeters())
        assertNull(t.maxContinuousMovingMs)
        assertNull(t.goalAchieved)
        assertEquals(
            false,
            CompletionEvaluator.evaluate(
                RunKind.MAINTENANCE,
                goal,
                null,
                null,
                2000.0,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                maxContinuousDistanceMeters = t.maxContinuousDistanceMeters,
            ),
        )
        assertTrue(t.addDistance(1200.0))
        t.breakSegment()
        assertEquals(0.0, t.remainingDistanceMeters())
        assertEquals(
            true,
            CompletionEvaluator.evaluate(
                RunKind.MAINTENANCE,
                goal,
                null,
                null,
                3200.0,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                maxContinuousDistanceMeters = t.maxContinuousDistanceMeters,
            ),
        )
    }

    @Test
    fun `줄이기는 총 거리로 완료하며 연속 값이 없다`() {
        val goal =
            TrackingStarts.distance5Km().goalSnapshot!!.copy(
                goal = Goal(Axis.DISTANCE, distanceMeters = 5000.0, targetTimeMs = 1800000),
            )
        val t = ContinuousMovingTracker.forRun(RunKind.CHALLENGE, goal, com.learnrun.core.domain.model.stage.JourneyKind.REDUCE)
        t.addDistance(5000.0)
        assertNull(t.maxContinuousDistanceMeters)
        assertNull(t.maxContinuousMovingMs)
        assertEquals(
            true,
            CompletionEvaluator.evaluate(
                RunKind.CHALLENGE,
                goal,
                null,
                null,
                5000.0,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.REDUCE,
            ),
        )
        assertNull(
            CompletionEvaluator.evaluate(
                RunKind.ASSESSMENT,
                goal,
                null,
                null,
                5000.0,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
            ),
        )
    }
}
