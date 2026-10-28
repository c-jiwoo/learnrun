package com.learnrun.app.interval

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.app.navigation.RunPolicySlot
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PolicyView
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.interval.run.IntervalRunPanelTestTags
import com.learnrun.feature.tracking.ui.RunScreen
import com.learnrun.feature.tracking.ui.RunUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 007 T036: 006 달리기 화면 policyView slot에 IntervalRunPanel을 꽂는다. IntervalPolicy가 아직 없어 snapshot을 직접 만든다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class IntervalRunSlotTest {
    @get:Rule
    val compose = createComposeRule()

    private val fast =
        IntervalView(
            kind = SegmentKind.FAST,
            label = "빠르게",
            remainingMs = 60_000,
            index = 1,
            total = 6,
            targetPace = IntervalSamples.FAST_PACE,
            targetHeartRate = null,
            totalRemainingMs = 21 * 60_000L,
            adjusted = false,
            finishSuggested = false,
            segmentIndex = 1,
            segmentStartedAt = IntervalSamples.STARTED_AT,
        )

    private fun snapshot(view: PolicyView?) =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.INTERVAL,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 300_000,
            movingMs = 300_000,
            distanceMeters = 700.0,
            currentPaceSecPerKm = 400.0,
            averagePaceSecPerKm = 430.0,
            paceState = null,
            targetPace = TrackingStarts.TARGET_PACE,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            remaining = Remaining.Time(21 * 60_000L),
            goalCompleted = false,
            currentSplitIndex = 0,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = view,
        )

    private var state by mutableStateOf(RunUiState())

    private fun show(view: PolicyView?) {
        state = RunUiState(snapshot = snapshot(view))
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RunScreen(
                    state = state,
                    onPause = {},
                    onResume = {},
                    onFinish = {},
                    onRecover = {},
                    onDismissNotice = {},
                    policySlot = { RunPolicySlot(it) },
                )
            }
        }
    }

    @Test
    fun `policyView가 IntervalView면 인터벌 패널을 그린다`() {
        show(fast)

        compose.onNodeWithTag(IntervalRunPanelTestTags.PANEL).assertIsDisplayed()
        compose.onNodeWithTag(IntervalRunPanelTestTags.COUNT, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `다른 정책 화면 값이나 null이면 인터벌 패널을 그리지 않는다`() {
        show(object : PolicyView {})
        compose.onNodeWithTag(IntervalRunPanelTestTags.PANEL).assertDoesNotExist()

        state = RunUiState(snapshot = snapshot(null))
        compose.waitForIdle()
        compose.onNodeWithTag(IntervalRunPanelTestTags.PANEL).assertDoesNotExist()
    }
}
