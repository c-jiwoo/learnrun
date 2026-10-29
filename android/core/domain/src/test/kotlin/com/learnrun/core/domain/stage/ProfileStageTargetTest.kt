package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.UUID

// T075: 프로필 WEIGHT는 스테이지에서 목표 없는 이어 달리는 시간으로 읽는다
class ProfileStageTargetTest {
    private val profile = UserProfile.initial(Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000075")))

    @Test
    fun `체중 줄이기는 목표 없는 이어 달리는 시간이다`() {
        val weight = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8)

        assertEquals(ProfileStageTarget(Axis.DURATION, null, null), ProfileStageTarget.of(Axis.WEIGHT, weight, 5_000.0))
        assertEquals(ProfileStageTarget(Axis.DURATION, null, null), ProfileStageTarget.of(Axis.WEIGHT, null, null))
    }

    @Test
    fun `달리기 축은 값을 그대로 넘긴다`() {
        val duration = Goal(Axis.DURATION, durationMs = 1_800_000)
        val record = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000)

        assertEquals(ProfileStageTarget(Axis.DURATION, duration, null), ProfileStageTarget.of(Axis.DURATION, duration, null))
        assertEquals(ProfileStageTarget(Axis.RECORD, record, 5_000.0), ProfileStageTarget.of(Axis.RECORD, record, 5_000.0))
        assertEquals(ProfileStageTarget(Axis.DISTANCE, null, null), ProfileStageTarget.of(Axis.DISTANCE, null, null))
    }

    @Test
    fun `프로필 축이 없으면 null이고 WEIGHT 프로필은 시간 축으로 읽는다`() {
        assertNull(ProfileStageTarget.of(profile))
        assertEquals(
            ProfileStageTarget(Axis.DURATION, null, null),
            ProfileStageTarget.of(profile.copy(axis = Axis.WEIGHT, goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0))),
        )
    }

    @Test
    fun `스테이지 목표는 WEIGHT 축을 가질 수 없다`() {
        assertThrows(IllegalArgumentException::class.java) { ProfileStageTarget(Axis.WEIGHT, null, null) }
    }
}
