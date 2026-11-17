package com.learnrun.feature.tracking.ui

import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.R
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private companion object {
        const val LAST_CARD = "test_last_card"
        const val SWIPES = 6
    }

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
            // 엔진은 시간 축 기록 유지에 연속 목표를 늘 싣는다.
            continuousGoalMs = 24 * 60_000L,
            goalCompleted = false,
            currentSplitIndex = 1,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )

    private var finished = 0
    private val metronome = mutableListOf<Boolean>()
    private val muted = mutableListOf<Boolean>()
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
                onCoachingMutedChange = { muted += it },
            )
        }
    }

    // T190: 코칭 음소거 키가 엔진으로 이어지고, 엔진이 복원한 음소거 상태를 따른다(006 FR-041).
    @Test
    fun `코칭 음소거 키를 누르면 바뀐 값을 넘기고 엔진이 복원한 음소거를 따른다`() {
        show(RunUiState(running))
        compose.onNodeWithContentDescription("코칭 음성 끄기").performClick()
        compose.onNodeWithContentDescription("코칭 음성 켜기, 지금 꺼져 있어요").assertIsDisplayed()
        assertEquals(listOf(true), muted)

        // 엔진이 음소거를 반영한 뒤, 엔진 값이 바뀌면(이어 달리기 복원 등) 화면도 따른다.
        show(RunUiState(running.copy(coachingMuted = true)))
        compose.onNodeWithContentDescription("코칭 음성 켜기, 지금 꺼져 있어요").assertIsDisplayed()
        show(RunUiState(running.copy(coachingMuted = false)))
        compose.onNodeWithContentDescription("코칭 음성 끄기").assertIsDisplayed()
    }

    @Test
    fun `심박이 오래돼도 연결된 워치를 없음으로 표시하지 않고 실제 끊김과 권한은 구별한다`() {
        val companion = running.copy(mode = RunMode.PHONE_WATCH, heartRateBpm = null, watchStatus = WatchStatus.CONNECTED)
        show(RunUiState(companion))
        compose.onNodeWithText("심박 · 최근 심박 없음").assertExists()
        compose.onNodeWithText("심박 · 워치 없음").assertDoesNotExist()

        show(RunUiState(companion.copy(watchStatus = WatchStatus.DISCONNECTED)))
        compose.onNodeWithText("심박 · 워치 연결 끊김").assertExists()
        show(RunUiState(companion.copy(watchStatus = WatchStatus.NO_PERMISSION)))
        compose.onNodeWithText("심박 · 워치 권한 필요").assertExists()
        show(RunUiState(running))
        compose.onNodeWithText("심박 · 워치 없음").assertExists()
    }

    @Test
    fun `스냅샷 없는 복구 저장 실패도 재시도하고 저장 중에는 기다린다`() {
        show(RunUiState(closingRecovery = RunSessionControllerImpl.ClosingRecovery(DomainError.Unavailable())))
        compose.onNodeWithTag(RunScreenTags.FINISH_RETRY).assertIsDisplayed().performClick()
        assertEquals(1, finished)

        show(RunUiState(closingRecovery = RunSessionControllerImpl.ClosingRecovery()))
        compose.onNodeWithTag(RunScreenTags.FINISH_RETRY).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.PAUSE).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.DISTANCE).assertDoesNotExist()
    }

    @Test
    fun `종료 저장 실패는 측정 중 화면에서도 재시도하고 저장 중에는 중복 제출하지 않는다`() {
        val finishing = running.copy(kind = RunKind.ASSESSMENT, state = RunSessionState.FINISHING)
        show(RunUiState(finishing.copy(finishSaveError = DomainError.Unavailable())))
        compose.onNodeWithTag(RunScreenTags.FINISH_RETRY).assertIsDisplayed().performClick()
        assertEquals(1, finished)

        show(RunUiState(finishing))
        compose.onNodeWithTag(RunScreenTags.FINISH_RETRY).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.PAUSE).assertDoesNotExist()
        assertEquals(1, finished)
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
        // 목표를 채웠으면 확인 없이 바로 끝낸다.
        show(RunUiState(running.copy(remaining = null)))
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
    fun `목표 전에 종료를 길게 누르면 한 번 더 묻고, 계속하거나 다시 길게 눌러 끝낸다`() {
        show(RunUiState(running))
        compose.mainClock.autoAdvance = false

        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_600)
        // 길게 누르는 동안 확인 화면으로 바뀌어 종료 키가 사라지므로 손을 떼는 것은 화면 전체에 보낸다.
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, finished)
        compose.onNodeWithTag(RunScreenTags.END_CONFIRM).assertIsDisplayed()

        compose.onNodeWithTag(RunScreenTags.END_CONTINUE).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(RunScreenTags.END_CONFIRM).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertIsDisplayed()

        compose.onNodeWithTag(RunScreenTags.FINISH).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_600)
        // 길게 누르는 동안 확인 화면으로 바뀌어 종료 키가 사라지므로 손을 떼는 것은 화면 전체에 보낸다.
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(RunScreenTags.END_HOLD).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_600)
        compose.onNodeWithTag(RunScreenTags.END_HOLD).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(1, finished)
    }

    @Test
    fun `빠름과 케이던스 화면 안내가 음성 문구와 일치한다`() {
        show(RunUiState(running.copy(paceState = PaceState.FAST)))
        compose.onNodeWithText(TrackingPhrases.text(TrackingPhrases.FAST)).assertIsDisplayed()

        show(RunUiState(running.copy(metronome = MetronomeView(true, 170)), metronomeSuggested = true))
        compose.onNodeWithText(FatiguePhrases.VOICE.getValue(FatiguePhrases.CADENCE)).assertIsDisplayed()
    }

    private fun showFloating(backdrop: DockBackdrop) {
        compose.setContent {
            RunScreen(
                state = RunUiState(running),
                onPause = {},
                onResume = {},
                onFinish = {},
                onRecover = {},
                onDismissNotice = {},
                extraSlot = { Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.touchTarget).testTag(LAST_CARD)) },
                dockBackdrop = backdrop,
            )
        }
    }

    @Test
    fun `독 뒤 흐림 띠는 FADE일 때만 있고 띠 위에서 끌어도 카드가 스크롤된다`() {
        showFloating(DockBackdrop.FADE)
        val backdrop = compose.onNodeWithTag(RunScreenTags.DOCK_BACKDROP).getBoundsInRoot()
        val dock = compose.onNodeWithTag(RunScreenTags.BOTTOM_BAR).getBoundsInRoot()
        assertTrue(backdrop.top < dock.top)
        val before = compose.onNodeWithTag(LAST_CARD).getUnclippedBoundsInRoot().top

        // 독 알약 밖, 흐림 띠 왼쪽 끝에서 위로 끈다.
        compose.onRoot().performTouchInput {
            swipe(Offset(left + 1f, bottom - 1f), Offset(left + 1f, top + 1f))
        }
        compose.waitForIdle()
        assertTrue(compose.onNodeWithTag(LAST_CARD).getUnclippedBoundsInRoot().top < before)
    }

    @Test
    fun `NONE이면 독 뒤 바탕 없이 독만 뜬다`() {
        showFloating(DockBackdrop.NONE)
        compose.onNodeWithTag(RunScreenTags.DOCK_BACKDROP).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.BOTTOM_BAR).assertIsDisplayed()
    }

    // S15P31E104-678: 조작 독은 카드 위에 떠 있다. 스크롤 영역을 독 위에서 자르지 않고, 끝까지 내리면 마지막 카드가 독 위에 온다.
    @Test
    fun `조작 독은 카드 위에 떠 있고 끝까지 내리면 마지막 카드가 독 위로 올라온다`() {
        showFloating(DockBackdrop.NONE)

        val root = compose.onRoot().getBoundsInRoot()
        assertEquals(root.bottom, compose.onNodeWithTag(RunScreenTags.SCROLL).getBoundsInRoot().bottom)

        compose.onNodeWithTag(RunScreenTags.SCROLL).performTouchInput { repeat(SWIPES) { swipeUp() } }
        compose.waitForIdle()
        val dockTop = compose.onNodeWithTag(RunScreenTags.BOTTOM_BAR).getBoundsInRoot().top
        val lastBottom = compose.onNodeWithTag(LAST_CARD).getUnclippedBoundsInRoot().bottom
        assertTrue("마지막 카드 아래 $lastBottom, 독 위 $dockTop", lastBottom <= dockTop)
    }

    @Test
    fun `목표를 채워도 목표 도달 카드와 계속 달리기 키 없이 조작 독을 유지한다`() {
        // 스테이지 러닝은 목표를 채우면 엔진이 GOAL로 바로 끝낸다(FR-025, 2026-11-11). 화면은 저장 중 카드로 넘어간다.
        show(RunUiState(running.copy(remaining = Remaining.Time(0), goalCompleted = true)))

        compose.onNodeWithText("오늘 목표를 달성했어요!").assertDoesNotExist()
        compose.onNodeWithText("계속 달리기").assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.FINISH).assertIsDisplayed()
    }

    @Test
    fun `연속 구간 카드는 엔진이 준 연속 목표와 이어 달린 시간을 쓴다`() {
        // 6분 목표에서 17초 이어 달렸다. 테스트용 22분 목표로 보이면 이어 달린 시간이 16:17로 부풀었다.
        show(
            RunUiState(
                running.copy(
                    remaining = Remaining.Time(6 * 60_000L - 17_000),
                    continuousGoalMs = 6 * 60_000L,
                    currentContinuousMs = 17_000,
                    maxContinuousMs = 17_000,
                ),
            ),
        )

        // 연속 목표는 진행 막대 오른쪽 끝 시간으로만 보인다. 위 줄의 "연속 구간 1 · 목표 6분 연속"은 지웠다(2026-11-16).
        compose.onNodeWithText("이어 달린 시간 00:17").assertExists()
        compose.onNodeWithText("06:00").assertExists()
        compose.onNodeWithText("목표", substring = true).assertDoesNotExist()
        // 쉬지 않고 달리는 동안은 최고 연속이 지금 연속과 같아 숨긴다.
        compose.onNodeWithText("최고 연속").assertDoesNotExist()
    }

    @Test
    fun `구간이 끊겨 지금 연속이 최고보다 짧으면 최고 연속을 보인다`() {
        show(
            RunUiState(
                running.copy(
                    remaining = Remaining.Time(6 * 60_000L - 17_000),
                    continuousGoalMs = 6 * 60_000L,
                    currentContinuousMs = 17_000,
                    maxContinuousMs = 90_000,
                ),
            ),
        )

        compose.onNodeWithText("최고 연속").assertExists()
        compose.onNodeWithText("01:30").assertExists()
    }

    @Test
    fun `목표를 채운 뒤 일시정지로 구간이 끊겨도 달성 상태를 유지해 보인다`() {
        // 6분을 채운 뒤 일시정지로 지금 구간이 0이 됐다. 엔진의 남은 시간은 달성 뒤 0이다.
        val broken =
            running.copy(
                remaining = Remaining.Time(0),
                goalCompleted = true,
                continuousGoalMs = 6 * 60_000L,
                currentContinuousMs = 0,
                maxContinuousMs = 6 * 60_000L,
            )
        val streak = streakOf(broken, RunDemo.extras)!!
        assertEquals(6 * 60_000L, streak.currentMs)
        assertEquals(6 * 60_000L, streak.bestMs)

        // 달성한 뒤에도 연속 구간 카드의 이어 달린 시간이 0으로 돌아가지 않는다.
        show(RunUiState(broken))
        compose.onNodeWithText("이어 달린 시간 06:00").assertExists()
        compose.onNodeWithText("이어 달린 시간 00:00").assertDoesNotExist()
    }

    // 2026-11-17: 설정으로 자동 종료를 끈 러닝만 목표 도달 카드를 보인다(006 FR-025, S15P31E104-689).
    @Test
    fun `자동 종료를 끈 러닝은 목표를 채우면 목표 도달 카드를 보이고 계속 달리기로 닫는다`() {
        show(
            RunUiState(
                running.copy(
                    remaining = Remaining.Time(0),
                    goalCompleted = true,
                    continuesAfterGoal = true,
                    continuousGoalMs = 6 * 60_000L,
                    currentContinuousMs = 6 * 60_000L + 30_000,
                    maxContinuousMs = 6 * 60_000L + 30_000,
                ),
            ),
        )

        compose.onNodeWithTag(RunScreenTags.GOAL_CARD).assertIsDisplayed()
        compose.onNodeWithText("6분을 한 번에 이어 달렸어요. 끝낼 때까지 기록은 계속 남아요.").assertExists()
        compose.onNodeWithText("06:00").assertExists()
        compose.onNodeWithText("연속 달성").assertExists()
        compose.onNodeWithTag(RunScreenTags.GOAL_FINISH).assertExists()

        compose.onNodeWithText("계속 달리기").performClick()

        // 평소 러닝 화면으로 돌아오고 카드는 다시 뜨지 않는다.
        compose.onNodeWithTag(RunScreenTags.GOAL_CARD).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.GOAL_FINISH).assertDoesNotExist()
        compose.onNodeWithText("계속 달리기").assertDoesNotExist()
    }

    @Test
    fun `자동 종료를 끈 거리 목표 카드는 목표 거리와 이동 시간을 보이고 연속 시간을 말하지 않는다`() {
        show(
            RunUiState(
                running.copy(
                    remaining = Remaining.Distance(0.0),
                    goalCompleted = true,
                    continuesAfterGoal = true,
                    continuousGoalMs = null,
                    goalDistanceMeters = 500.0,
                    distanceMeters = 540.0,
                    elapsedMs = 196_000,
                    movingMs = 190_000,
                ),
            ),
        )

        compose.onNodeWithTag(RunScreenTags.GOAL_CARD).assertIsDisplayed()
        compose.onNodeWithText("목표 0.50 km를 채웠어요. 끝낼 때까지 기록은 계속 남아요.").assertExists()
        compose.onNodeWithText("03:10").assertExists()
        compose.onNodeWithText("더 달려도 통과 판정은 0.50 km 지점까지만 해요.").assertExists()
        compose.onNodeWithText("연속 달성").assertDoesNotExist()
    }

    @Test
    fun `자동 종료가 켜진 러닝은 목표를 채워도 목표 도달 카드를 보이지 않는다`() {
        show(
            RunUiState(
                running.copy(
                    remaining = Remaining.Time(0),
                    goalCompleted = true,
                    continuousGoalMs = 6 * 60_000L,
                    currentContinuousMs = 6 * 60_000L,
                    maxContinuousMs = 6 * 60_000L,
                ),
            ),
        )

        compose.onNodeWithTag(RunScreenTags.GOAL_CARD).assertDoesNotExist()
        compose.onNodeWithText("계속 달리기").assertDoesNotExist()
    }

    @Test
    fun `streakOf는 엔진 값이 있으면 목표에서 남은 시간을 빼지 않는다`() {
        val snapshot =
            running.copy(
                remaining = Remaining.Time(5 * 60_000L + 43_000),
                continuousGoalMs = 6 * 60_000L,
                currentContinuousMs = 17_000,
                maxContinuousMs = 90_000,
            )
        val streak = streakOf(snapshot, RunDemo.extras)!!

        assertEquals(6 * 60_000L, streak.goalMs)
        assertEquals(17_000L, streak.currentMs)
        assertEquals(90_000L, streak.bestMs)
        // 엔진이 연속 목표를 주지 않으면 화면 뼈대용 값으로 채우지 않고 연속 조건이 없는 달리기로 본다(S15P31E104-488).
        assertNull(streakOf(running.copy(continuousGoalMs = null), RunDemo.extras))
    }

    @Test
    fun `코칭 음성을 끄면 키가 바뀌고 말풍선으로 알려 준다`() {
        show(RunUiState(running))
        compose.onNodeWithContentDescription("코칭 음성 끄기").performClick()

        compose.onNodeWithContentDescription("코칭 음성 켜기, 지금 꺼져 있어요").assertIsDisplayed()
        compose.onNodeWithText("코칭 음성을 껐어요").assertIsDisplayed()
    }

    @Test
    fun `지도 손잡이를 누르면 지도를 펼치고 시트 손잡이로 돌아온다`() {
        show(RunUiState(running))
        compose.onNodeWithTag(RunScreenTags.MAP_HANDLE).performClick()
        compose.onNodeWithTag(RunScreenTags.MAP_EXPANDED).assertIsDisplayed()

        compose.onNodeWithContentDescription("위로 올리면 러닝 화면으로 돌아가요").performClick()
        compose.onNodeWithTag(RunScreenTags.MAP_EXPANDED).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertIsDisplayed()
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
        compose.onNodeWithTag(PaceGaugeTags.STATE).assertTextEquals("빨라요")
        // 범위 밖이면 목표 범위 끝까지 몇 초인지 알려 준다(목표 7'00"~7'30").
        compose.onNodeWithText("20초 늦춰요").performScrollTo().assertIsDisplayed()
        // 목표 범위는 게이지 가운데에만 있고 카드 오른쪽 위에 "목표 7'00"~7'30""를 다시 쓰지 않는다.
        compose.onNodeWithText("목표", substring = true).assertDoesNotExist()

        // 차이가 60초를 넘으면 분·초로 쓴다. 1003초가 아니라 16분 43초.
        show(RunUiState(running.copy(paceState = PaceState.SLOW, currentPaceSecPerKm = 450.0 + 1003.0)))
        compose.onNodeWithText("16분 43초 당겨요").performScrollTo().assertIsDisplayed()
        show(RunUiState(running.copy(paceState = PaceState.SLOW, currentPaceSecPerKm = 450.0 + 253.0)))
        compose.onNodeWithText("4분 13초 당겨요").performScrollTo().assertIsDisplayed()

        // S15P31E104-574: 확정은 빠름이지만 지금 페이스가 이미 범위 안이면 "1초 늦춰요"를 지어내지 않는다.
        show(RunUiState(running.copy(paceState = PaceState.FAST, currentPaceSecPerKm = 435.0)))
        compose.onNodeWithText("늦춰요", substring = true).assertDoesNotExist()
        // QA F42의 8'03" 사례처럼 확정은 빠름인데 지금은 느린 쪽이어도 늦추라거나 당기라고 하지 않는다.
        show(RunUiState(running.copy(paceState = PaceState.FAST, currentPaceSecPerKm = 470.0)))
        compose.onNodeWithText("늦춰요", substring = true).assertDoesNotExist()
        compose.onNodeWithText("당겨요", substring = true).assertDoesNotExist()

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

    // S15P31E104-409: 종료 확인·일시정지 안내 문구를 러닝 종류·축에 맞춘다(006 FR-040).
    private fun showEndConfirm(snapshot: RunSessionSnapshot) {
        compose.setContent {
            RunScreen(
                state = RunUiState(snapshot),
                onPause = {},
                onResume = {},
                onFinish = { finished += 1 },
                onRecover = {},
                onDismissNotice = {},
                onSetMetronome = {},
                initialPanel = RunPanel.END_CONFIRM,
            )
        }
        compose.onNodeWithTag(RunScreenTags.END_CONFIRM).assertIsDisplayed()
    }

    private val timeAxis = running.copy(remaining = Remaining.Time(10 * 60_000L), continuousGoalMs = 18 * 60_000L)

    // 워밍업 3분(009 FR-006)을 넘겨 끝내도 저장되는 이동 시간.
    private val savedMovingMs = 8 * 60_000L

    @Test
    fun `늘리기 유지 종료 안내는 시간 조건만 말한다`() {
        showEndConfirm(
            timeAxis.copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                goalDistanceMeters = 3970.0,
                movingMs = savedMovingMs,
            ),
        )
        compose.onNodeWithText("18분을 채워야 완료돼요", substring = true).assertExists()
        compose.onNodeWithText("한 번에", substring = true).assertDoesNotExist()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
    }

    @Test
    fun `늘리기는 남은 시간만 보이고 남은 거리와 이어 달린 시간 막대는 없다`() {
        // 2026-11-17 S15P31E104-685: 남은 거리와 이어 달린 시간 막대를 빼고 남은 시간만 크게 보인다.
        show(
            RunUiState(
                timeAxis.copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                    goalDistanceMeters = 3970.0,
                    remainingDistanceMeters = 2736.0,
                    currentContinuousMs = 8 * 60_000L,
                ),
            ),
        )
        compose.onNodeWithText("남은 시간").assertIsDisplayed()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("10:00")
        compose.onNodeWithTag("run_remaining_distance").assertDoesNotExist()
        compose.onNodeWithText("남은 거리").assertDoesNotExist()
        compose.onNodeWithText("이어 달린 시간", substring = true).assertDoesNotExist()
    }

    @Test
    fun `버티기 시간 고정은 이어 달린 시간 막대를 그대로 보인다`() {
        show(
            RunUiState(
                timeAxis.copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    currentContinuousMs = 8 * 60_000L,
                ),
            ),
        )
        compose.onNodeWithText("이어 달린 시간 08:00").assertExists()
        compose.onNodeWithText("18:00").assertExists()
    }

    @Test
    fun `늘리기 도전 종료 확인에는 고정 시간과 목표 거리를 함께 안내한다`() {
        showEndConfirm(
            timeAxis.copy(
                kind = RunKind.CHALLENGE,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                goalDistanceMeters = 3970.0,
                movingMs = savedMovingMs,
            ),
        )
        compose.onNodeWithText("18분을 채우고 그 안에 3.97km를 달려야 승급해요.", substring = true).assertExists()
        compose.onNodeWithText("지금까지 1.23km · 목표 3.97km").assertExists()
    }

    @Test
    fun `거리 버티기 종료 확인은 최고 연속 거리와 목표를 보여 준다`() {
        showEndConfirm(
            running.copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                remaining = Remaining.Distance(2000.0),
                continuousGoalMs = null,
                goalDistanceMeters = 3000.0,
                maxContinuousDistanceMeters = 1500.0,
                movingMs = savedMovingMs,
            ),
        )
        compose.onNodeWithText("3.00km를 한 번에 이어 달려야 완료돼요.", substring = true).assertExists()
        compose.onNodeWithText("최고 연속 1.50km · 목표 3.00km").assertExists()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
    }

    @Test
    fun `줄이기 여정 종료 확인에는 최고 연속 거리가 없다`() {
        showEndConfirm(
            running.copy(
                kind = RunKind.CHALLENGE,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.REDUCE,
                remaining = Remaining.Distance(2000.0),
                continuousGoalMs = null,
                goalDistanceMeters = 3000.0,
                movingMs = savedMovingMs,
            ),
        )
        compose.onNodeWithText("이번 기록 도전으로는 승급하지 않아요.", substring = true).assertExists()
        compose.onNodeWithText("최고 연속", substring = true).assertDoesNotExist()
    }

    @Test
    fun `기록 유지 종료 확인은 미완료와 기록 유지 연속 조건을 말하고 승급 문구를 쓰지 않는다`() {
        showEndConfirm(timeAxis.copy(kind = RunKind.MAINTENANCE, movingMs = savedMovingMs))

        compose.onNodeWithText("지금 끝내면 미완료로 저장돼요. 기록 유지는 18분을 한 번에 이어 달려야 완료돼요.").assertExists()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
        compose.onNodeWithText("최고 연속").assertExists()
    }

    @Test
    fun `기록 도전 종료 확인은 실패와 승급 연속 조건을 말한다`() {
        showEndConfirm(timeAxis.copy(kind = RunKind.CHALLENGE, movingMs = savedMovingMs))

        compose.onNodeWithText("지금 끝내면 실패로 저장돼요. 기록 도전은 18분을 한 번에 이어 달려야 승급해요.").assertExists()
    }

    // S15P31E104-575: 이동 3분 미만은 끝내도 저장하지 않으므로(009 FR-006) "미완료·실패로 저장돼요"라고 하지 않는다.
    @Test
    fun `이동 3분 미만이면 종료 확인은 기록이 저장되지 않는다고 말한다`() {
        showEndConfirm(timeAxis.copy(kind = RunKind.MAINTENANCE, movingMs = 20_000))

        compose.onNodeWithText("지금 끝내면 이 기록은 저장되지 않아요").assertExists()
        compose.onNodeWithText("저장돼요", substring = true).assertDoesNotExist()
        // 규칙 숫자(3분)는 문구에 넣지 않는다.
        compose.onNodeWithText("3분", substring = true).assertDoesNotExist()
        // 저장하지 않는 기록이라 완료 조건을 붙이지 않는다.
        compose.onNodeWithText("이어 달려야", substring = true).assertDoesNotExist()
    }

    @Test
    fun `이동 3분 미만 기록 도전 종료 확인은 승급 조건을 붙이지 않는다`() {
        showEndConfirm(running.copy(kind = RunKind.CHALLENGE, remaining = Remaining.Distance(2_000.0), movingMs = 20_000))

        compose.onNodeWithText("지금 끝내면 이 기록은 저장되지 않아요").assertExists()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
    }

    @Test
    fun `거리 축 종료 확인은 연속 시간 조건과 최고 연속 칸을 보여 주지 않는다`() {
        showEndConfirm(running.copy(kind = RunKind.MAINTENANCE, remaining = Remaining.Distance(2_000.0), movingMs = savedMovingMs))
        compose.onNodeWithText("지금 끝내면 미완료로 저장돼요.").assertExists()
        compose.onNodeWithText("최고 연속").assertDoesNotExist()
        compose.onNodeWithText("이어 달려야", substring = true).assertDoesNotExist()
    }

    @Test
    fun `거리 축 기록 도전 종료 확인은 승급하지 않는다고만 말한다`() {
        showEndConfirm(running.copy(kind = RunKind.CHALLENGE, remaining = Remaining.Distance(2_000.0), movingMs = savedMovingMs))
        compose.onNodeWithText("지금 끝내면 실패로 저장돼요. 이번 기록 도전으로는 승급하지 않아요.").assertExists()
        compose.onNodeWithText("최고 연속").assertDoesNotExist()
    }

    @Test
    fun `종료 확인은 목표 전 달리기에 띄운다`() {
        assertTrue(needsEndConfirm(timeAxis.copy(kind = RunKind.MAINTENANCE)))
        assertTrue(needsEndConfirm(timeAxis.copy(kind = RunKind.CHALLENGE)))
        assertTrue(needsEndConfirm(timeAxis.copy(kind = RunKind.ASSESSMENT)))
        assertFalse(needsEndConfirm(timeAxis.copy(kind = RunKind.MAINTENANCE, goalCompleted = true)))
        assertFalse(needsEndConfirm(timeAxis.copy(kind = RunKind.MAINTENANCE, remaining = null)))
    }

    // 2026-11-16: 저장하지 않는 3분 미만 종료에 "기록을 저장하고 있어요"를 띄우지 않는다.
    @Test
    fun `종료 중 띠는 저장하지 않는 종료·목표 전 종료·목표를 채운 종료를 나눠 말한다`() {
        assertEquals(R.string.run_finish_ending, finishSavingText(timeAxis.copy(kind = RunKind.MAINTENANCE, movingMs = 20_000)))
        assertEquals(R.string.run_finish_saving, finishSavingText(timeAxis.copy(kind = RunKind.MAINTENANCE, movingMs = savedMovingMs)))
        assertEquals(R.string.run_finish_saving_goal, finishSavingText(timeAxis.copy(goalCompleted = true, movingMs = savedMovingMs)))
        assertEquals(R.string.run_finish_saving, finishSavingText(timeAxis.copy(kind = RunKind.ASSESSMENT, movingMs = 20_000)))
        assertEquals(R.string.run_finish_saving, finishSavingText(null))
    }

    @Test
    fun `측정 종료 확인은 여기까지 잰 값과 무효 기준만 말하고 승급·XP·최고 연속은 보여 주지 않는다`() {
        showEndConfirm(timeAxis.copy(kind = RunKind.ASSESSMENT))
        val minimumMinutes = AssessmentRules.MIN_MOVING_MS / 60_000
        val minimumMeters = AssessmentRules.MIN_DISTANCE_METERS.toInt()
        compose
            .onNodeWithText(
                "지금 끝내면 여기까지 잰 값으로 측정이 끝나요. 이동 시간 ${minimumMinutes}분, 거리 ${minimumMeters}m를 못 채우면 무효라 다시 재야 해요.",
            ).assertExists()
        // 2026-11-16 사용자 후속 의견: "확인하는 동안에도 기록은 이어져요"는 두지 않는다.
        compose.onNodeWithText("확인하는 동안에도 기록은 이어져요").assertDoesNotExist()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
        compose.onNodeWithText("XP", substring = true).assertDoesNotExist()
        compose.onNodeWithText("최고 연속").assertDoesNotExist()
    }

    @Test
    fun `기록 유지 수동 일시정지 안내는 기록 도전 승급 문구를 쓰지 않는다`() {
        show(RunUiState(timeAxis.copy(kind = RunKind.MAINTENANCE, state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL)))
        compose.onNodeWithText("다시 달리면 새 구간이에요").assertExists()
        compose.onNodeWithText("기록 유지는 18분을 한 번에 이어 달려야 완료돼요.").assertExists()
        compose.onNodeWithText("승급", substring = true).assertDoesNotExist()
        // "직접 일시정지" 태그는 제목 "잠깐 멈췄어요"와 같은 말이라 두지 않는다(2026-11-16).
        compose.onNodeWithText("잠깐 멈췄어요").assertExists()
        compose.onNodeWithText("직접 일시정지").assertDoesNotExist()
        // 배치 조정: 태그가 빠진 윗줄에 "멈춘 지"만 남지 않게 제목과 같은 줄에 둔다.
        val title = compose.onNodeWithText("잠깐 멈췄어요").getUnclippedBoundsInRoot()
        val pausedFor = compose.onNodeWithText("멈춘 지").getUnclippedBoundsInRoot()
        assertTrue("멈춘 지가 제목 줄 밖에 있다", pausedFor.top >= title.top && pausedFor.bottom <= title.bottom)
        compose.onNodeWithText("0분부터 다시", substring = true).assertDoesNotExist()

        show(RunUiState(timeAxis.copy(kind = RunKind.CHALLENGE, state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL)))
        compose.onNodeWithText("기록 도전은 18분을 한 번에 이어 달려야 승급해요.").assertExists()
    }

    // 2026-11-12: 멈춤·일시정지에서 남은 시간을 처음부터 다시 세지 않는다(006 FR-038·FR-044).
    private val pausedTime = timeAxis.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL)

    @Test
    fun `늘리기 일시정지 안내는 채울 시간만 말하고 새 구간이라고 하지 않는다`() {
        show(
            RunUiState(
                pausedTime.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND, goalDistanceMeters = 3970.0),
            ),
        )
        compose.onNodeWithText("18분을 채워야 완료돼요").assertExists()
        // 위 카드 제목 "잠깐 멈췄어요"와 겹치는 노란 안내 제목은 두지 않는다.
        compose.onAllNodesWithText("잠깐 멈췄어요").assertCountEquals(1)
        compose.onNodeWithText("다시 달리면 기록을 이어 가요", substring = true).assertDoesNotExist()
        // 늘리기는 연속 조건이 없어 진행 막대 이름이 "달린 시간"이다.
        compose.onNodeWithText("달린 시간").assertExists()
        compose.onNodeWithText("연속 구간", substring = true).assertDoesNotExist()
        compose.onNodeWithText("다시 달리면 이어서 세어요").assertExists()
        compose.onNodeWithText("다시 달리면 새 구간이에요").assertDoesNotExist()
        compose.onNodeWithText("0분부터 다시", substring = true).assertDoesNotExist()
        compose.onNodeWithText("여기서 끝나요", substring = true).assertDoesNotExist()
    }

    @Test
    fun `버티기 일시정지 안내는 자동 종료까지 남은 초를 올림해 보여 준다`() {
        show(
            RunUiState(
                pausedTime.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD, restRemainingMs = 17_400),
            ),
        )
        compose.onNodeWithText("18초 뒤 러닝이 끝나요").assertExists()
        // 30초 안에 다시 달리면 이어 세므로(FR-044) "한 번에 이어 달려야"와 자동 종료 설명은 여기 붙이지 않는다(2026-11-16).
        compose.onNodeWithText("30초 넘게", substring = true).assertDoesNotExist()
        compose.onNodeWithText("한 번에", substring = true).assertDoesNotExist()
        compose.onNodeWithText("0분부터 다시", substring = true).assertDoesNotExist()

        show(
            RunUiState(
                pausedTime.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD, restRemainingMs = 3_000),
            ),
        )
        compose.onNodeWithText("3초 뒤 러닝이 끝나요").assertExists()
    }

    @Test
    fun `거리 버티기 일시정지 안내도 0km부터 다시 센다고 하지 않는다`() {
        show(
            RunUiState(
                running.copy(
                    state = RunSessionState.PAUSED,
                    pauseKind = PauseKind.MANUAL,
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    remaining = Remaining.Distance(2000.0),
                    continuousGoalMs = null,
                    goalDistanceMeters = 3000.0,
                    restRemainingMs = 30_000,
                ),
            ),
        )
        compose.onNodeWithText("30초 뒤 러닝이 끝나요").assertExists()
        compose.onNodeWithText("0km부터 다시", substring = true).assertDoesNotExist()
    }

    @Test
    fun `버티기는 달리다 멈추면 멈춤 태그에 자동 종료까지 남은 초를 보여 준다`() {
        show(
            RunUiState(
                timeAxis.copy(
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    stopped = true,
                    restRemainingMs = 24_100,
                ),
            ),
        )
        compose.onNodeWithText("멈췄어요 · 25초 뒤 종료").assertExists()

        show(RunUiState(timeAxis.copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND, stopped = true)))
        compose.onNodeWithText("멈췄어요").assertExists()
    }

    // 019 FR-007·FR-008: 큰 숫자·지도 말풍선·아래 지표가 모두 움직인 시간이고, 경과 시간(01:35)은 보이지 않는다.
    private val untimed =
        running.copy(remaining = null, continuousGoalMs = null, elapsedMs = 95_000, movingMs = 61_000)

    @Test
    fun `멈추면 멈췄어요와 함께 모든 타이머가 움직인 시간을 보인다`() {
        show(RunUiState(untimed.copy(stopped = true, stoppedForMs = 8_000)))

        compose.onNodeWithText("멈췄어요").assertExists()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("01:01")
        compose.onAllNodesWithText("이동 시간").assertCountEquals(2)
        compose.onAllNodesWithText("01:35", substring = true).assertCountEquals(0)
    }

    // S15P31E104-602: GPS가 끊기면 거리는 메우지 않아 거리 칸에 "멈춤"을 붙인다. 움직인 시간은 계속 는다.
    @Test
    fun `GPS가 끊기면 거리 칸은 거리 · 멈춤이고 움직인 시간은 계속 보인다`() {
        show(RunUiState(untimed.copy(signalLost = true, movingMs = 100_000, signalLostAtMovingMs = 61_000)))

        compose.onAllNodesWithText("거리 · 멈춤").assertCountEquals(1)
        compose.onNodeWithTag(RunScreenTags.DISTANCE).assertTextEquals("1.23 km")
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("01:40")

        show(RunUiState(untimed.copy(movingMs = 101_000)))
        compose.onAllNodesWithText("거리 · 멈춤").assertCountEquals(0)
        compose.onAllNodesWithText("거리").assertCountEquals(1)
    }

    @Test
    fun `일시정지하면 타이머는 움직인 시간에 멈추고 일시정지한 시간은 따로 보인다`() {
        show(RunUiState(untimed.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL, pausedForMs = 34_000)))

        compose.onNodeWithTag(RunScreenTags.REMAINING).assertTextEquals("01:01")
        compose.onNodeWithText("00:34").assertExists()
        compose.onAllNodesWithText("01:35", substring = true).assertCountEquals(0)
    }
}
