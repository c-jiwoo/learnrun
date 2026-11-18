package com.learnrun.wear.ui

import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.wear.R
import com.learnrun.wear.connection.WearStartFailure
import com.learnrun.wear.run.WearRunUiState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 워치 시안의 진행 링·누락 데이터 표시가 실제 측정 의미를 바꾸지 않는지 확인한다. */
class WearScreenPresentationTest {
    @Test
    fun `일시정지는 마지막 페이스나 목표 달성 문구와 함께 표시하지 않는다`() {
        for (pace in PaceState.entries) {
            val metrics =
                WearRunningMetrics.phone(WearRunUiState.PhoneWatch(150, paused = true)).copy(paceState = pace, goalCompleted = true)
            assertEquals(R.string.run_pause, runningStatusMessage(metrics))
            assertEquals(R.string.run_goal_done, runningStatusMessage(metrics.copy(paused = false)))
        }
    }

    @Test
    fun `휴대폰 지표가 없으면 가짜 거리 시간 케이던스 링을 만들지 않고 로컬 심박을 유지한다`() {
        val metrics = WearRunningMetrics.phone(WearRunUiState.PhoneWatch(150, false))
        assertNull(metrics.elapsedMs)
        assertNull(metrics.distanceMeters)
        assertNull(metrics.cadenceSpm)
        assertNull(metrics.progress)
        assertEquals(150, metrics.heartRateBpm)
    }

    @Test
    fun `없는 페이스나 비정상 페이스를 정상 수치로 보이지 않는다`() {
        assertEquals("--'--\"", formatPace(null))
        assertEquals("--'--\"", formatPace(Double.NaN))
        assertEquals("7'35\"", formatPace(455.0))
        // S15P31E104-574: 휴대폰처럼 초를 반올림한다.
        assertEquals("8'02\"", formatPace(481.6))
        assertEquals("07:48", formatElapsed(468_000))
    }

    @Test
    fun `운동 권한이 없어도 실패 안내와 진행 중 화면을 가리지 않는다`() {
        val states =
            listOf(
                WearRunUiState.StartFailed(WearStartFailure.PERMISSION),
                WearRunUiState.PhoneWatch(152, paused = false),
            )
        for (state in states) {
            assertFalse(showExercisePermission(state, granted = false), state.toString())
            assertFalse(showExercisePermission(state, granted = true), state.toString())
        }
    }

    @Test
    fun `대기 화면은 운동 권한이 없으면 권한 안내를 보여 준다`() {
        assertTrue(showExercisePermission(WearRunUiState.Idle, granted = false))
        assertFalse(showExercisePermission(WearRunUiState.Idle, granted = true))
    }

    @Test
    fun `사용자가 누른 권한 요청이 거절되면 설정 이동을 제안한다`() {
        val denied = mapOf("heart" to false, "activity" to false)
        assertTrue(offerExerciseSettings(userInitiated = true, granted = false, denied))
        assertTrue(offerExerciseSettings(userInitiated = true, granted = false, mapOf("heart" to true, "activity" to false)))
    }

    @Test
    fun `자동 요청 거절이나 요청 중단에는 설정 안내를 강제로 띄우지 않는다`() {
        assertFalse(offerExerciseSettings(userInitiated = false, granted = false, mapOf("heart" to false)))
        assertFalse(offerExerciseSettings(userInitiated = true, granted = false, emptyMap()))
    }

    @Test
    fun `설정에서 권한을 허용하면 설정 안내 없이 측정 조작으로 돌아간다`() {
        assertFalse(offerExerciseSettings(userInitiated = true, granted = true, mapOf("heart" to true, "activity" to true)))
        assertFalse(offerExerciseSettings(userInitiated = true, granted = true, emptyMap()))
    }
}
