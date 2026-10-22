package com.learnrun.feature.tracking.ui

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

// T045: 달리기 화면. 남은 값을 가장 크게, 보조 지표, 1.5초 길게 눌러 종료, 이어 달리기 응답(FR-002·FR-003·FR-005).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val running =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 61_000,
            movingMs = 61_000,
            distanceMeters = 1_234.0,
            currentPaceSecPerKm = 425.0,
            averagePaceSecPerKm = 431.4,
            paceState = null,
            targetPace = TrackingStarts.TARGET_PACE,
            cadenceSpm = 168.4,
            cadenceSource = CadenceSource.PHONE,
            heartRateBpm = null,
            remaining = Remaining.Time(24 * 60_000L - 1_000),
            goalCompleted = false,
            currentSplitIndex = 1,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )

    private var finished = 0
    private val metronome = mutableListOf<Boolean>()
    private val recovered = mutableListOf<RecoveryDecision>()

    private var uiState by mutableStateOf(RunUiState())
    private var shown = false

    private fun show(state: RunUiState) {
        uiState = state
        if (shown) return
        shown = true
        compose.setContent {
            RunScreen(
                state = uiState,
                onPause = {},
                onResume = {},
                onFinish = { finished += 1 },
                onRecover = { recovered += it },
                onDismissNotice = {},
                onSetMetronome = { metronome += it },
            )
        }
    }

    @Test
    fun `시간 축은 남은 시간을, 거리 축은 남은 거리를 가장 크게 보여 준다`() {
        show(RunUiState(running))
        compose.onNodeWithText("남은 시간").assertIsDisplayed()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("23:59")
        compose.onNodeWithTag(RunScreenTags.DISTANCE).assertTextEquals("1.23 km")

        show(RunUiState(running.copy(remaining = Remaining.Distance(3_766.0))))
        compose.onNodeWithText("남은 거리").assertIsDisplayed()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("3.77 km")
    }

    @Test
    fun `현재·평균 페이스와 케이던스를 보여 준다`() {
        show(RunUiState(running))

        compose.onNodeWithTag(RunScreenTags.CURRENT_PACE).assertTextEquals("7'05\"")
        compose.onNodeWithTag(RunScreenTags.AVERAGE_PACE).assertTextEquals("7'11\"")
        compose.onNodeWithTag(RunScreenTags.CADENCE).assertTextEquals("168")
    }

    @Test
    fun `종료는 짧게 누르면 무시하고 1_5초 누르면 끝낸다`() {
        show(RunUiState(running))
        compose.mainClock.autoAdvance = false

        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(0, finished)

        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_600)
        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(1, finished)
    }

    @Test
    fun `이어서 달릴까요 질문에 답한다`() {
        val prompt = RecoveryPrompt(TrackingStarts.RUN_ID, RunKind.MAINTENANCE, 15_000, 600_000, 1_500.0, TrackReplaySource.DEFAULT_START)
        show(RunUiState(snapshot = null, recovery = prompt))

        compose.onNodeWithText("이어서 달릴까요?").assertIsDisplayed()
        compose.onNodeWithText("이어 달리기").performClick()

        assertEquals(listOf(RecoveryDecision.RESUME), recovered)
    }

    @Test
    fun `워치를 차면 심박을, 케이던스를 못 재면 한 번 안내를 보여 준다`() {
        show(RunUiState(running.copy(heartRateBpm = 152, cadenceSource = CadenceSource.WATCH)))
        compose.onNodeWithTag(RunScreenTags.HEART_RATE).assertTextEquals("152")

        show(
            RunUiState(
                running.copy(cadenceSpm = null, cadenceSource = null, cadenceUnavailable = true),
                notices = setOf(RunNotice.CADENCE_UNAVAILABLE),
            ),
        )
        compose.onNodeWithTag(RunScreenTags.CADENCE).assertTextEquals("-")
        compose.onNodeWithText("케이던스는 기록되지 않아요.").assertIsDisplayed()
    }

    @Test
    fun `목표 페이스가 있으면 게이지에 상태를 라벨로 보이고 없으면 게이지를 숨긴다`() {
        show(RunUiState(running.copy(paceState = PaceState.FAST, currentPaceSecPerKm = 400.0)))
        compose.onNodeWithTag(PaceGaugeTags.STATE).assertTextEquals("빠름")

        show(RunUiState(running.copy(targetPace = null, paceState = null)))
        compose.onNodeWithTag(PaceGaugeTags.GAUGE).assertDoesNotExist()
    }

    @Test
    fun `메트로놈을 켜고 끄고, 008 요청을 제안으로만 받았으면 켜기 제안을 보여 준다`() {
        // 메트로놈은 아래 조작 독의 켜고 끄는 키다. 목표 박자는 키 설명으로 읽어 준다.
        show(RunUiState(running))
        compose.onNodeWithContentDescription("메트로놈 켜기, 목표 170 SPM").assertIsDisplayed()
        compose.onNodeWithTag(RunScreenTags.METRONOME).performClick()

        show(RunUiState(running, metronomeSuggested = true))
        compose.onNodeWithTag(RunScreenTags.METRONOME_SUGGESTION).assertIsDisplayed()

        show(RunUiState(running.copy(metronome = MetronomeView(true, 170))))
        compose.onNodeWithContentDescription("메트로놈 끄기, 목표 170 SPM").performClick()

        assertEquals(listOf(true, false), metronome)
    }

    @Test
    fun `이어서 달릴까요 질문은 뒤로가기로 닫혀도 끝내지 않고 계속 묻는다`() {
        val prompt = RecoveryPrompt(TrackingStarts.RUN_ID, RunKind.MAINTENANCE, 15_000, 600_000, 1_500.0, TrackReplaySource.DEFAULT_START)
        show(RunUiState(snapshot = null, recovery = prompt))
        compose.onNode(isDialog()).assertExists()

        // Compose 다이얼로그는 ComponentDialog라 뒤로가기를 그 dispatcher로 보낸다.
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(emptyList<RecoveryDecision>(), recovered)
        compose.onNodeWithText("이어서 달릴까요?").assertIsDisplayed()
    }
}
