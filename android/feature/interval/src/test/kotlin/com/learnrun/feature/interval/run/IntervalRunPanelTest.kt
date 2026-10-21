package com.learnrun.feature.interval.run

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.fixtures.interval.IntervalSamples
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T019: 달리는 중 인터벌 패널(FR-009, quickstart 2절 "5:00 → 빠른 구간·남은 1:00·1/6").
 * 에뮬레이터 없이 돌도록 Robolectric으로 둔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalRunPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun view(
        kind: SegmentKind,
        label: String,
        remainingMs: Long,
        index: Int,
        targetHeartRate: IntRange? = null,
        totalRemainingMs: Long = 21 * 60_000L,
        targetPace: PaceRange? = if (kind == SegmentKind.FAST) IntervalSamples.FAST_PACE else null,
        adjusted: Boolean = false,
        finishSuggested: Boolean = false,
    ) = IntervalView(
        kind = kind,
        label = label,
        remainingMs = remainingMs,
        index = index,
        total = 6,
        targetPace = targetPace,
        targetHeartRate = targetHeartRate,
        totalRemainingMs = totalRemainingMs,
        adjusted = adjusted,
        finishSuggested = finishSuggested,
        segmentIndex = index * 2 - if (kind == SegmentKind.FAST) 1 else 0,
        segmentStartedAt = IntervalSamples.STARTED_AT,
    )

    private fun show(view: IntervalView) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { IntervalRunPanel(view = view) } }
    }

    @Test
    fun fastSegmentShowsKindRemainingCountPaceAndTotal() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 1))

        composeRule.onNodeWithText("빠른 구간").assertIsDisplayed()
        composeRule.onNodeWithText("빠르게").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("1:00")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("1/6")
        composeRule.onNodeWithText("목표 페이스 6'30\" ~ 7'00\"").assertIsDisplayed()
        composeRule.onNodeWithText("전체 남은 시간 21:00").assertIsDisplayed()
        composeRule.onNodeWithText("목표 심박", substring = true).assertDoesNotExist()
    }

    @Test
    fun heartRateRangeShownWhenPresent() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 30_000, index = 2, targetHeartRate = IntervalSamples.FAST_HEART_RATE))

        composeRule.onNodeWithText("목표 심박 152~171bpm").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("2/6")
    }

    @Test
    fun recoverySegmentHasNoPaceTarget() {
        show(
            view(
                SegmentKind.RECOVERY,
                "천천히 또는 걷기",
                remainingMs = 120_000,
                index = 1,
                targetHeartRate = IntervalSamples.RECOVERY_HEART_RATE,
            ),
        )

        composeRule.onNodeWithText("회복 구간").assertIsDisplayed()
        composeRule.onNodeWithText("천천히 또는 걷기").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("2:00")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("1/6")
        composeRule.onNodeWithText("목표 페이스", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("목표 심박 114~133bpm").assertIsDisplayed()
    }

    @Test
    fun warmupHasNoCountAndRemainingIsRoundedUp() {
        // 워밍업 4:50 시점. 남은 10초에서 1ms 지난 값도 0:10으로 보인다.
        show(view(SegmentKind.WARMUP, "편하게", remainingMs = 9_999, index = 0, totalRemainingMs = 21 * 60_000L + 9_999))

        composeRule.onNodeWithText("워밍업").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("0:10")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertDoesNotExist()
        composeRule.onNodeWithText("전체 남은 시간 21:10").assertIsDisplayed()
    }

    // T034: 피로 조정으로 늦춘 빠른 구간은 조정 표시와 조정된 목표를 보인다(FR-024).
    @Test
    fun adjustedFastSegmentShowsAdjustedMark() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 3, targetPace = PaceRange(410.0, 440.0), adjusted = true))

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.ADJUSTED).assertIsDisplayed()
        composeRule.onNodeWithText("목표 페이스 6'50\" ~ 7'20\"").assertIsDisplayed()
    }

    @Test
    fun notAdjustedHasNoMarkAndNoFinishCard() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 1))

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.ADJUSTED).assertDoesNotExist()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()
    }

    // T034: 조정 2회 뒤 종료 제안 카드. "계속"을 누르면 카드만 닫히고 패널(기록)은 그대로 이어진다(FR-026).
    @Test
    fun finishSuggestionCardClosesOnContinueAndPanelStays() {
        var continued = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                IntervalRunPanel(
                    view = view(SegmentKind.RECOVERY, "천천히 또는 걷기", remainingMs = 90_000, index = 3, finishSuggested = true),
                    onContinue = { continued++ },
                )
            }
        }

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("오늘은 여기까지 해도 괜찮아요").assertIsDisplayed()
        composeRule.onNodeWithText("계속").performClick()

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("1:30")
        assertEquals(1, continued)
    }
}
