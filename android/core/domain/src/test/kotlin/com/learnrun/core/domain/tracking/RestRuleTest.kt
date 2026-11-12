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

/** 여정별 쉬는 규칙(FR-038)과 버티기 쉬는 시간 제한(FR-044), 2026-11-12. */
class RestRuleTest {
    private val minute = 60_000L
    private val duration = TrackingStarts.maintenance25Min().goalSnapshot!!
    private val twenty = duration.copy(goal = Goal(Axis.DURATION, durationMs = 20 * minute, distanceMeters = 3_000.0))
    private val config = TrackingRuleConfig.DEFAULT

    private fun tracker(journeyKind: JourneyKind?) = ContinuousMovingTracker.forRun(RunKind.CHALLENGE, twenty, journeyKind)

    @Test
    fun `늘리기는 멈춤·일시정지에서 끊지 않고 이동 시간을 이어 센다`() {
        val tracker = tracker(JourneyKind.EXTEND)
        tracker.add(10 * minute)
        tracker.onRest()
        tracker.add(10 * minute)

        assertEquals(RestRule.CONTINUE, tracker.restRule)
        assertEquals(20 * minute, tracker.maxContinuousMovingMs)
        assertEquals(true, tracker.goalAchieved)
    }

    @Test
    fun `늘리기는 멈춘 뒤 남은 시간이 처음으로 돌아가지 않는다`() {
        val tracker = tracker(JourneyKind.EXTEND)
        tracker.add(10 * minute)
        tracker.onRest()

        assertEquals(10 * minute, tracker.remainingMs())
    }

    @Test
    fun `늘리기는 앱 공백에서도 이어 세고 공백 시간은 더하지 않는다`() {
        val tracker = tracker(JourneyKind.EXTEND)
        tracker.add(15 * minute)
        tracker.onAppGap(
            gapMs = 5 * minute,
            assessment = false,
            limitMs = config.assessmentGapLimitMs,
            restLimitMs = config.holdRestLimitMs,
        )

        assertEquals(15 * minute, tracker.currentMs)
    }

    @Test
    fun `버티기는 멈춤·일시정지에서 바로 끊지 않는다`() {
        val tracker = tracker(JourneyKind.HOLD)
        tracker.add(8 * minute)
        tracker.onRest()
        tracker.add(12 * minute)

        assertEquals(RestRule.LIMITED, tracker.restRule)
        assertEquals(true, tracker.goalAchieved)
    }

    @Test
    fun `버티기는 30초 이하 앱 공백만 이어 센다`() {
        val tracker = tracker(JourneyKind.HOLD)
        tracker.add(8 * minute)
        tracker.onAppGap(gapMs = 30_000, assessment = false, limitMs = config.assessmentGapLimitMs, restLimitMs = config.holdRestLimitMs)
        assertEquals(8 * minute, tracker.currentMs)

        tracker.onAppGap(gapMs = 30_001, assessment = false, limitMs = config.assessmentGapLimitMs, restLimitMs = config.holdRestLimitMs)
        assertEquals(0, tracker.currentMs)
        assertEquals(8 * minute, tracker.maxContinuousMovingMs)
    }

    @Test
    fun `거리 버티기도 멈춤에서 연속 거리를 끊지 않는다`() {
        val goal = TrackingStarts.distance5Km().goalSnapshot!!.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 2_000.0))
        val tracker = ContinuousMovingTracker.forRun(RunKind.MAINTENANCE, goal, JourneyKind.HOLD)
        tracker.addDistance(1_200.0)
        tracker.onRest()

        assertEquals(1_200.0, tracker.currentDistanceMeters)
        assertTrue(tracker.addDistance(800.0))
    }

    @Test
    fun `여정 종류가 없는 이전 시작 조건은 종전대로 멈춤에서 끊는다`() {
        val tracker = tracker(null)
        tracker.add(10 * minute)
        tracker.onRest()
        tracker.add(10 * minute)

        assertEquals(RestRule.BREAK, tracker.restRule)
        assertEquals(10 * minute, tracker.maxContinuousMovingMs)
        assertEquals(false, tracker.goalAchieved)
    }

    @Test
    fun `쉬는 시간 제한은 버티기 스테이지 러닝에만 켠다`() {
        assertTrue(HoldRestLimit.forRun(tracker(JourneyKind.HOLD), config).enabled)
        assertFalse(HoldRestLimit.forRun(tracker(JourneyKind.EXTEND), config).enabled)
        assertFalse(HoldRestLimit.forRun(tracker(JourneyKind.REDUCE), config).enabled)
        assertFalse(HoldRestLimit.forRun(tracker(null), config).enabled)
        val assessment = ContinuousMovingTracker.forRun(RunKind.ASSESSMENT, twenty, JourneyKind.HOLD)
        assertFalse(HoldRestLimit.forRun(assessment, config).enabled)
    }

    @Test
    fun `쉬기 시작하면 한 번 알리고 남은 5초부터 숫자를 내고 30초에 끝낸다`() {
        val limit = HoldRestLimit(enabled = true, limitMs = 30_000, countdownFrom = 5)
        val alerts = (5..31).map { seconds -> seconds to limit.update(seconds * 1_000L) }.filter { it.second != null }

        assertEquals(
            listOf(
                5 to HoldRestLimit.Alert.Started,
                25 to HoldRestLimit.Alert.Countdown(5),
                26 to HoldRestLimit.Alert.Countdown(4),
                27 to HoldRestLimit.Alert.Countdown(3),
                28 to HoldRestLimit.Alert.Countdown(2),
                29 to HoldRestLimit.Alert.Countdown(1),
                30 to HoldRestLimit.Alert.TimedOut,
            ),
            alerts,
        )
    }

    @Test
    fun `tick이 늦어 건너뛴 숫자는 몰아서 내지 않는다`() {
        val limit = HoldRestLimit(enabled = true, limitMs = 30_000, countdownFrom = 5)
        limit.update(5_000)

        assertEquals(HoldRestLimit.Alert.Countdown(2), limit.update(28_200))
        assertNull(limit.update(28_900))
        assertEquals(HoldRestLimit.Alert.Countdown(1), limit.update(29_100))
    }

    @Test
    fun `다시 움직이면 처음으로 돌아가 다음에 쉴 때 다시 알린다`() {
        val limit = HoldRestLimit(enabled = true, limitMs = 30_000, countdownFrom = 5)
        limit.update(5_000)
        limit.update(26_000)

        assertNull(limit.update(null))
        assertEquals(HoldRestLimit.Alert.Started, limit.update(5_000))
        assertEquals(24_000L, limit.remainingMs(6_000))
    }

    @Test
    fun `꺼져 있으면 알림도 남은 시간도 없다`() {
        val limit = HoldRestLimit(enabled = false, limitMs = 30_000, countdownFrom = 5)

        assertNull(limit.update(40_000))
        assertNull(limit.remainingMs(40_000))
    }
}
