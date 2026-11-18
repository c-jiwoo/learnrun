package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** research R4 표. 축·목표 거리·목표를 항상 함께 써서 이전 축 전용 값을 지운다. */
class GoalProfileMapperTest {
    private val thirtyMinutes = Duration.ofMinutes(30).toMillis()

    private fun patch(
        axis: Axis,
        targetDistanceMeters: Double?,
        goal: Goal?,
    ) = ProfilePatch(axis = Patch.Set(axis), targetDistanceMeters = Patch.Set(targetDistanceMeters), goal = Patch.Set(goal))

    @Test
    fun `DURATION은 목표 시간만 goal에 담는다`() {
        val result = GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(durationMs = thirtyMinutes))

        assertEquals(patch(Axis.DURATION, null, Goal(Axis.DURATION, durationMs = thirtyMinutes)), result)
    }

    @Test
    fun `DISTANCE는 목표 거리를 goal에만 담고 targetDistanceMeters는 비운다`() {
        val result = GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0))

        assertEquals(patch(Axis.DISTANCE, null, Goal(Axis.DISTANCE, distanceMeters = 5_000.0)), result)
    }

    @Test
    fun `RECORD는 목표 거리를 targetDistanceMeters와 goal에 함께 담는다`() {
        val result = GoalProfileMapper.toPatch(Axis.RECORD, GoalInput(distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes))

        assertEquals(patch(Axis.RECORD, 5_000.0, Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes)), result)
    }

    @Test
    fun `RECORD 목표 기록을 비우면 targetTimeMs 없는 goal이고 위반도 없다`() {
        val input = GoalInput(distanceMeters = 5_000.0)

        val result = GoalProfileMapper.toPatch(Axis.RECORD, input)

        assertEquals(patch(Axis.RECORD, 5_000.0, Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = null)), result)
        assertTrue(GoalInputValidator.validate(Axis.RECORD, input, null).isEmpty())
    }

    @Test
    fun `DURATION·DISTANCE 값을 비우면 goal은 null이다`() {
        assertEquals(patch(Axis.DURATION, null, null), GoalProfileMapper.toPatch(Axis.DURATION, GoalInput()))
        assertEquals(patch(Axis.DISTANCE, null, null), GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput()))
    }

    @Test
    fun `축을 바꾸면 다른 축 입력값은 버린다`() {
        // 거리 고정에서 넣던 기록이 남아 있어도 시간 고정으로 바꾸면 기록을 지운다.
        val leftover = GoalInput(durationMs = thirtyMinutes, distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes)

        assertEquals(
            patch(Axis.DURATION, null, Goal(Axis.DURATION, durationMs = thirtyMinutes, distanceMeters = 5_000.0)),
            GoalProfileMapper.toPatch(Axis.DURATION, leftover),
        )
        assertEquals(
            patch(Axis.DISTANCE, null, Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes)),
            GoalProfileMapper.toPatch(Axis.DISTANCE, leftover),
        )
    }

    @Test
    fun `DURATION은 고정 시간과 최종 목표 거리를 goal에 담는다`() {
        val result = GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(durationMs = thirtyMinutes, distanceMeters = 5_500.0))

        assertEquals(patch(Axis.DURATION, null, Goal(Axis.DURATION, durationMs = thirtyMinutes, distanceMeters = 5_500.0)), result)
        assertTrue((result.goal as Patch.Set).value!!.validate() is DomainResult.Success)
    }

    @Test
    fun `DISTANCE는 고정 거리와 최종 목표 기록을 goal에 담고 targetDistanceMeters는 비운다`() {
        val result = GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes))

        assertEquals(patch(Axis.DISTANCE, null, Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = thirtyMinutes)), result)
        assertTrue((result.goal as Patch.Set).value!!.validate() is DomainResult.Success)
    }

    @Test
    fun `고정값 없이 최종 목표만 있으면 goal을 남기지 않는다`() {
        assertEquals(patch(Axis.DURATION, null, null), GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(distanceMeters = 5_000.0)))
        assertEquals(patch(Axis.DISTANCE, null, null), GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput(targetTimeMs = thirtyMinutes)))
    }

    @Test
    fun `현재 체중은 patch하지 않는다`() {
        val result = GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(durationMs = thirtyMinutes))

        assertEquals(Patch.Keep, result.currentWeightKg)
    }

    @Test
    fun `WEIGHT는 목표 체중·기간 중 있는 값만 goal에 담는다`() {
        assertEquals(
            patch(Axis.WEIGHT, null, Goal(Axis.WEIGHT, targetWeightKg = 65.0)),
            GoalProfileMapper.toPatch(Axis.WEIGHT, GoalInput(targetWeightKg = 65.0)),
        )
        assertEquals(
            patch(Axis.WEIGHT, null, Goal(Axis.WEIGHT, periodWeeks = 8)),
            GoalProfileMapper.toPatch(Axis.WEIGHT, GoalInput(periodWeeks = 8)),
        )
        assertEquals(
            patch(Axis.WEIGHT, null, Goal(Axis.WEIGHT, targetWeightKg = 65.0, periodWeeks = 8)),
            GoalProfileMapper.toPatch(Axis.WEIGHT, GoalInput(targetWeightKg = 65.0, periodWeeks = 8)),
        )
    }

    @Test
    fun `WEIGHT 목표 체중과 기간을 모두 비우면 goal은 null이다`() {
        assertEquals(patch(Axis.WEIGHT, null, null), GoalProfileMapper.toPatch(Axis.WEIGHT, GoalInput()))
    }

    @Test
    fun `WEIGHT에서도 현재 체중은 patch하지 않는다`() {
        assertEquals(Patch.Keep, GoalProfileMapper.toPatch(Axis.WEIGHT, GoalInput(targetWeightKg = 65.0)).currentWeightKg)
    }
}
