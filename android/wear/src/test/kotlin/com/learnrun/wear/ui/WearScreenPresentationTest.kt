package com.learnrun.wear.ui

import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.R
import com.learnrun.wear.connection.WearStartFailure
import com.learnrun.wear.run.WearRecoveryPrompt
import com.learnrun.wear.run.WearRunSnapshot
import com.learnrun.wear.run.WearRunUiState
import com.learnrun.wear.sensor.WearGpsState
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
                WearRunningMetrics.standalone(
                    snapshot.copy(state = RunSessionState.PAUSED, paceState = pace, goalCompleted = true),
                    durationAxis = true,
                )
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
    fun `늘리기는 시간 축이어도 남은 거리를 함께 보이고 다른 시간 여정은 숨긴다`() {
        val extend = snapshot.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND)
        assertTrue(showRemainingDistance(extend, durationAxis = true))
        assertEquals(extend.remainingMeters, WearRunningMetrics.standalone(extend, durationAxis = true).remainingMeters)
        assertFalse(showRemainingDistance(extend.copy(remainingMeters = null), durationAxis = true))
        assertFalse(
            showRemainingDistance(snapshot.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD), durationAxis = true),
        )
        assertTrue(showRemainingDistance(snapshot, durationAxis = false))
    }

    @Test
    fun `거리 버티기 링은 휴식 전 총 거리가 아닌 현재 구간 진행률이다`() {
        val hold =
            snapshot.copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                distanceMeters = 1250.0,
                currentContinuousDistanceMeters = 250.0,
                remainingMeters = 750.0,
                targetDistanceMeters = 1000.0,
            )
        assertEquals(0.25f, runProgress(hold, durationAxis = false))
        assertEquals(0.25f, WearRunningMetrics.standalone(hold, durationAxis = false).progress)
        assertEquals(0f, runProgress(hold.copy(currentContinuousDistanceMeters = 0.0, remainingMeters = 1000.0), durationAxis = false))
    }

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
        // S15P31E104-574: 휴대폰처럼 초를 반올림한다.
        assertEquals("8'02\"", formatPace(481.6))
        assertEquals("07:48", formatElapsed(468_000))
    }

    @Test
    fun `운동 권한이 없어도 저장된 기록과 실패 안내 및 진행 중 화면을 가리지 않는다`() {
        val states =
            listOf(
                WearRunUiState.Recovery(WearRecoveryPrompt(WatchScenarios.RUN_ID, 120_000, 300.0, WatchScenarios.STARTED_AT)),
                WearRunUiState.Summary(Tracking.empty(), rejected = false),
                WearRunUiState.StartFailed(WearStartFailure.PERMISSION),
                WearRunUiState.NoPrep(pendingTransfers = 2),
                WearRunUiState.PhoneWatch(152, paused = false),
                WearRunUiState.Running(snapshot, durationAxis = true),
            )
        for (state in states) {
            assertFalse(showExercisePermission(state, granted = false), state.toString())
            assertFalse(showExercisePermission(state, granted = true), state.toString())
        }
    }

    @Test
    fun `측정 준비 화면은 운동 권한이 없으면 권한 안내를 보여 준다`() {
        val prep = WatchScenarios.watchPrep()
        val states =
            listOf(
                WearRunUiState.Ready(WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT), WearGpsState.READY),
                WearRunUiState.NeedsLocation(),
                WearRunUiState.NoPrep(),
            )
        for (state in states) {
            assertTrue(showExercisePermission(state, granted = false))
            assertFalse(showExercisePermission(state, granted = true))
        }
    }

    @Test
    fun `측정 시작과 이어 가기에는 권한이 필요하지만 포기와 종료에는 필요하지 않다`() {
        for (action in listOf(WearRunAction.Start, WearRunAction.Continue, WearRunAction.Resume)) {
            assertTrue(action.requiresExercisePermission(), action.toString())
        }
        for (action in listOf(
            WearRunAction.Discard,
            WearRunAction.Finish,
            WearRunAction.Pause,
            WearRunAction.DismissStartFailure,
            WearRunAction.AllowLocation,
        )) {
            assertFalse(action.requiresExercisePermission(), action.toString())
        }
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

    @Test
    fun `위치를 막 잡기 시작했거나 잡았으면 다시 잡기를 숨기고 오래 걸리거나 실패하면 보인다`() {
        assertFalse(showsGpsAction(WearGpsState.SEARCHING))
        assertFalse(showsGpsAction(WearGpsState.READY))
        for (gps in listOf(WearGpsState.SEARCHING_SLOW, WearGpsState.UNAVAILABLE, WearGpsState.FAILED, WearGpsState.LOCATION_OFF)) {
            assertTrue(showsGpsAction(gps), gps.name)
        }
    }

    @Test
    fun `휴대폰이 받지 않은 요약은 완료 체크 대신 경고 표시를 쓴다`() {
        assertEquals(R.drawable.ic_wear_alert, summarySymbol(rejected = true))
        assertEquals(R.drawable.ic_wear_check, summarySymbol(rejected = false))
    }
}
