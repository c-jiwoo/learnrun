package com.learnrun.feature.onboarding.goal

import com.learnrun.core.domain.model.Axis
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 목표 기록 위반 문구는 1km당 상한보다 느린지로만 고른다(FR-008, AS7).
class TargetTimeMessageTest {
    private fun record(
        km: String,
        minutes: String,
    ) = GoalUiState(loaded = true, axis = Axis.RECORD, distanceKm = km, recordMinutes = minutes)

    @Test
    fun `1km당 15분보다 느리면 상한 문구다`() {
        assertTrue(record("5", "76").targetTimeTooSlow())
    }

    @Test
    fun `1km당 15분 정확히는 상한을 넘지 않는다`() {
        assertFalse(record("5", "75").targetTimeTooSlow())
    }

    @Test
    fun `5km 12분처럼 빠른 기록은 세계 기록 문구다`() {
        assertFalse(record("5", "12").targetTimeTooSlow())
    }

    @Test
    fun `거리나 기록이 비면 상한 문구가 아니다`() {
        assertFalse(record("", "30").targetTimeTooSlow())
        assertFalse(record("5", "").targetTimeTooSlow())
    }

    @Test
    fun `온보딩 거리 고정 목표 기록도 1km당 15분보다 느리면 상한 문구다`() {
        val distance = GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "5")
        assertTrue(distance.copy(recordMinutes = "76").fixedGoalTargetTimeTooSlow())
        assertFalse(distance.copy(recordMinutes = "12").fixedGoalTargetTimeTooSlow())
    }
}
