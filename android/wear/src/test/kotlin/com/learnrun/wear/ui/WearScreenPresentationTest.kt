package com.learnrun.wear.ui

import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.wear.run.WearRunSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 워치 시안의 진행 링·누락 데이터 표시가 실제 측정 의미를 바꾸지 않는지 확인한다. */
class WearScreenPresentationTest {
    private val snapshot =
        WearRunSnapshot(
            state = RunSessionState.RUNNING,
            pauseKind = null,
            elapsedMs = 100_000,
            movingMs = 90_000,
            distanceMeters = 250.0,
            currentPaceSecPerKm = null,
            averagePaceSecPerKm = null,
            heartRateBpm = null,
            cadenceSpm = null,
            paceState = null,
            targetPace = null,
            remainingMs = 75_000,
            remainingMeters = 750.0,
            goalCompleted = false,
            signalLost = false,
            targetDurationMs = 100_000,
        )

    @Test
    fun `시간 목표 링은 누적 이동이 아닌 현재 연속 달리기의 남은 비율이다`() {
        assertEquals(0.25f, runProgress(snapshot, durationAxis = true))
        assertEquals(0f, runProgress(snapshot.copy(remainingMs = 100_000), durationAxis = true))
    }

    @Test
    fun `거리 목표와 달성 링은 실제 진행량을 쓴다`() {
        assertEquals(0.25f, runProgress(snapshot, durationAxis = false))
        assertEquals(1f, runProgress(snapshot.copy(goalCompleted = true), durationAxis = true))
    }

    @Test
    fun `목표가 없으면 가짜 진행률을 표시하지 않는다`() {
        assertNull(runProgress(snapshot.copy(targetDurationMs = null), durationAxis = true))
        assertNull(runProgress(snapshot.copy(remainingMeters = null), durationAxis = false))
    }

    @Test
    fun `없는 페이스나 비정상 페이스를 정상 수치로 보이지 않는다`() {
        assertEquals("--'--\"", formatPace(null))
        assertEquals("--'--\"", formatPace(Double.NaN))
        assertEquals("7'35\"", formatPace(455.0))
        assertEquals("07:48", formatElapsed(468_000))
    }
}
