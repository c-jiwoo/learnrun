package com.learnrun.app.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.assessment.hud.AssessmentHud
import com.learnrun.feature.assessment.hud.AssessmentHudTestTags
import com.learnrun.feature.tracking.ui.RunScreen
import com.learnrun.feature.tracking.ui.RunScreenTags
import com.learnrun.feature.tracking.ui.RunUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 실제 006 화면에 003 측정 정보와 단일 탭 종료를 연결하고 일반 달리기 조작은 보존한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AssessmentRunSlotTest {
    @get:Rule
    val compose = createComposeRule()

    private val hud =
        AssessmentHudState(
            movingMs = 60_000,
            distanceMeters = 200.0,
            currentPaceSecPerKm = 300.0,
            remaining =
                com.learnrun.core.domain.assessment.model.Remaining
                    .SafetyLimit(5_340_000),
        )

    private val snapshot =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.ASSESSMENT,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 60_000,
            movingMs = 60_000,
            distanceMeters = 200.0,
            currentPaceSecPerKm = 300.0,
            averagePaceSecPerKm = 300.0,
            paceState = null,
            targetPace = null,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            remaining = Remaining.Time(1_740_000),
            goalCompleted = false,
            currentSplitIndex = 0,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = hud,
        )
    private var state by mutableStateOf(RunUiState())
    private var finishes = 0

    private fun show(value: RunSessionSnapshot) {
        state = RunUiState(snapshot = value)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RunScreen(
                    state = state,
                    onPause = {},
                    onResume = {},
                    onFinish = { finishes++ },
                    onRecover = {},
                    onDismissNotice = {},
                    assessmentSlot = { view, stop -> AssessmentHud(view, stop) },
                )
            }
        }
    }

    @Test
    fun `측정 HUD가 갱신되고 한 번 눌러 종료하며 종료 처리 중에는 다시 요청하지 않는다`() {
        show(snapshot)
        compose.onNodeWithTag(AssessmentHudTestTags.HUD).assertExists()
        compose.onNodeWithText("안전 상한까지 89분", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertDoesNotExist()
        compose.runOnIdle {
            state =
                RunUiState(
                    snapshot =
                        snapshot.copy(
                            policyView =
                                hud.copy(
                                    remaining =
                                        com.learnrun.core.domain.assessment.model.Remaining
                                            .MinimumMoving(240_000),
                                ),
                        ),
                )
        }
        compose.onNodeWithText("10분까지 4분 더 달려요", substring = true).assertIsDisplayed()
        // 이동 10분 전이라 확인 창을 거쳐 끝낸다(S15P31E104-575).
        compose.onNodeWithTag(AssessmentHudTestTags.STOP).performScrollTo().performClick()
        assertEquals(0, finishes)
        // 끝내기는 길게 눌러야 한다(2026-11-16, 러닝 목표 전 종료 확인과 같은 버튼).
        compose.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM_END).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_600)
        assertEquals(1, finishes)
        compose.runOnIdle { state = RunUiState(snapshot = snapshot.copy(state = RunSessionState.FINISHING)) }
        compose.onNodeWithTag(AssessmentHudTestTags.STOP).performScrollTo().performClick()
        assertEquals(1, finishes)
    }

    @Test
    fun `일반 달리기는 기존 길게 누르기 종료를 유지한다`() {
        show(snapshot.copy(kind = RunKind.MAINTENANCE, policyView = null))
        compose.onNodeWithTag(AssessmentHudTestTags.HUD).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertExists()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertExists()
    }
}
