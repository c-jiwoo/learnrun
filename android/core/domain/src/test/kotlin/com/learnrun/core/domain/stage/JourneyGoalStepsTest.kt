package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 늘리기·줄이기 여정 목표 +/− 조절기 값(T192, 004 FR-010 2026-11-10). */
class JourneyGoalStepsTest {
    private val minute = 60_000L

    private fun extend(meters: Double) = Goal(Axis.DURATION, durationMs = 30 * minute, distanceMeters = meters)

    private fun record(ms: Long) = Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = ms)

    private fun distances(steps: JourneyGoalSteps) = steps.values.map { it.distanceMeters }

    @Test
    fun `늘리기가 못 닿으면 가장 먼 거리를 0_5km 내린 값에서 시작하고 쉬운 쪽 끝은 0_5km 올린다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(6_200.0), range, finalTarget = extend(10_000.0))!!

        assertEquals(listOf(4_500.0, 5_000.0, 5_500.0, 6_000.0), distances(steps))
        assertEquals(extend(6_000.0), steps.start)
        assertFalse(steps.ownGoal)
    }

    @Test
    fun `늘리기 최종 목표를 비우면 못 닿을 때와 같다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(6_500.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(6_500.0), range, finalTarget = null)!!

        assertEquals(listOf(4_500.0, 5_000.0, 5_500.0, 6_000.0, 6_500.0), distances(steps))
        assertEquals(steps.values.lastIndex, steps.startIndex)
    }

    @Test
    fun `넣은 목표가 닿으면 그 값에서 시작하고 그보다 쉬운 값은 없다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(6_500.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(5_000.0), range, finalTarget = extend(5_000.0))!!

        assertEquals(listOf(5_000.0, 5_500.0, 6_000.0, 6_500.0), distances(steps))
        assertEquals(0, steps.startIndex)
        assertTrue(steps.ownGoal)
    }

    @Test
    fun `넣은 목표가 가장 먼 값이면 값이 하나다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(6_500.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(6_500.0), range, finalTarget = extend(6_500.0))!!

        assertEquals(listOf(6_500.0), distances(steps))
    }

    @Test
    fun `0_5km로 내린 값이 쉬운 쪽 끝보다 쉬우면 내리지 않는다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(4_400.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(4_400.0), range, finalTarget = null)!!

        assertEquals(listOf(4_300.0, 4_400.0), distances(steps))
        assertEquals(extend(4_400.0), steps.start)
    }

    @Test
    fun `줄이기는 1분 간격이고 가장 빠른 기록에서 시작한다`() {
        val range = JourneyGoalRange(record(35 * minute), record(23 * minute), JourneyGoalUnit.MINUTE)
        val steps = JourneyGoalSteps.of(JourneyKind.REDUCE, record(23 * minute), range, finalTarget = record(20 * minute))!!

        assertEquals((35 downTo 23).map { it * minute }, steps.values.map { it.targetTimeMs })
        assertEquals(record(23 * minute), steps.start)
    }

    @Test
    fun `줄이기 넣은 목표에 초가 있으면 그 값 다음부터 분 단위다`() {
        val range = JourneyGoalRange(record(35 * minute), record(23 * minute), JourneyGoalUnit.MINUTE)
        val own = record(25 * minute + 30_000)
        val steps = JourneyGoalSteps.of(JourneyKind.REDUCE, own, range, finalTarget = own)!!

        assertEquals(listOf(own.targetTimeMs, 25 * minute, 24 * minute, 23 * minute), steps.values.map { it.targetTimeMs })
        assertEquals(0, steps.indexOf(own))
    }

    @Test
    fun `버티기는 조절기를 쓰지 않는다`() {
        val hold = Goal(Axis.DURATION, durationMs = 10 * minute)
        assertNull(JourneyGoalSteps.of(JourneyKind.HOLD, hold, null, null))
    }

    @Test
    fun `조절기 값이 아니면 위치는 -1이다`() {
        val range = JourneyGoalRange(extend(4_300.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM)
        val steps = JourneyGoalSteps.of(JourneyKind.EXTEND, extend(6_200.0), range, finalTarget = null)!!

        assertEquals(-1, steps.indexOf(extend(6_200.0)))
        assertEquals(1, steps.indexOf(extend(5_000.0)))
    }
}
