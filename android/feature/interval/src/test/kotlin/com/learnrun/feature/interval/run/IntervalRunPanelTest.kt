package com.learnrun.feature.interval.run

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import java.time.Instant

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
        finishSuggestedAt: Instant? = if (finishSuggested) IntervalSamples.STARTED_AT.plusSeconds(700) else null,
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
        finishSuggestedAt = finishSuggestedAt,
        segmentIndex = index * 2 - if (kind == SegmentKind.FAST) 1 else 0,
        segmentStartedAt = IntervalSamples.STARTED_AT,
    )

    private fun show(view: IntervalView) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { IntervalRunPanel(view = view) } }
    }

    @Test
    fun fastSegmentShowsKindRemainingCountPaceAndTotal() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 1))

        // 빠른 구간 목표 페이스는 006 페이스 카드가 보이므로 패널에는 없다.
        composeRule.onNodeWithText("빠르게 · 구간 남은 시간").assertIsDisplayed()
        composeRule.onNodeWithText("빠르게 1분").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("01:00")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("1 / 6")
        composeRule.onNodeWithText("목표 페이스", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("전체 남은 시간 21:00").assertIsDisplayed()
        composeRule.onNodeWithText("목표 심박", substring = true).assertDoesNotExist()
    }

    @Test
    fun heartRateRangeShownWhenPresent() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 30_000, index = 2, targetHeartRate = IntervalSamples.FAST_HEART_RATE))

        composeRule.onNodeWithText("목표 심박 152~171bpm").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("2 / 6")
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

        composeRule.onNodeWithText("천천히 또는 걷기 · 구간 남은 시간").assertIsDisplayed()
        composeRule.onNodeWithText("천천히 또는 걷기 2분").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("02:00")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertTextEquals("1 / 6")
        composeRule.onNodeWithText("목표 페이스", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("목표 심박 114~133bpm").assertIsDisplayed()
    }

    @Test
    fun warmupHasNoCountAndRemainingIsRoundedUp() {
        // 워밍업 4:50 시점. 남은 10초에서 1ms 지난 값도 0:10으로 보인다.
        show(view(SegmentKind.WARMUP, "편하게", remainingMs = 9_999, index = 0, totalRemainingMs = 21 * 60_000L + 9_999))

        composeRule.onNodeWithText("워밍업").assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("00:10")
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.COUNT).assertDoesNotExist()
        composeRule.onNodeWithText("전체 남은 시간 21:10").assertIsDisplayed()
    }

    // T034: 피로 조정으로 늦춘 빠른 구간은 조정 표시를 보인다(FR-024). 조정된 목표 페이스는 006 페이스 카드가 보인다.
    @Test
    fun adjustedFastSegmentShowsAdjustedMark() {
        show(view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 3, targetPace = PaceRange(410.0, 440.0), adjusted = true))

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.ADJUSTED).assertIsDisplayed()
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
                    finishCards = IntervalFinishCards(),
                )
            }
        }

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("오늘은 여기까지 해도 괜찮아요").assertIsDisplayed()
        composeRule.onNodeWithText("계속").performClick()

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.REMAINING).assertTextEquals("01:30")
        assertEquals(1, continued)
    }

    // MR !78 리뷰: 닫힘 여부는 패널 밖 holder에 있어서, 006 화면이 패널을 뺐다가 다시 꽂아도 닫은 카드가 다시 뜨지 않는다.
    @Test
    fun closedFinishCardStaysClosedAfterPanelLeavesAndReentersComposition() {
        val cards = IntervalFinishCards()
        var shown by mutableStateOf(true)
        var current by mutableStateOf(
            view(SegmentKind.RECOVERY, "천천히 또는 걷기", remainingMs = 90_000, index = 3, finishSuggested = true),
        )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                if (shown) IntervalRunPanel(view = current, finishCards = cards)
            }
        }

        composeRule.onNodeWithText("계속").performClick()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()

        shown = false
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.PANEL).assertDoesNotExist()
        // 패널이 빠진 동안 다음 구간으로 넘어가도 같은 종료 제안이다.
        current = view(SegmentKind.FAST, "빠르게", remainingMs = 60_000, index = 4, finishSuggested = true)
        shown = true

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.PANEL).assertIsDisplayed()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()
    }

    // 다른 달리기의 종료 제안(제안 시각이 다름)은 이전 달리기에서 닫은 것과 상관없이 다시 뜬다.
    @Test
    fun finishCardOfAnotherRunIsShownAgain() {
        val cards = IntervalFinishCards()
        var current by mutableStateOf(
            view(SegmentKind.RECOVERY, "천천히 또는 걷기", remainingMs = 90_000, index = 3, finishSuggested = true),
        )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { IntervalRunPanel(view = current, finishCards = cards) }
        }

        composeRule.onNodeWithText("계속").performClick()
        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertDoesNotExist()

        current =
            view(
                SegmentKind.RECOVERY,
                "천천히 또는 걷기",
                remainingMs = 90_000,
                index = 3,
                finishSuggested = true,
                finishSuggestedAt = IntervalSamples.STARTED_AT.plusSeconds(86_400),
            )

        composeRule.onNodeWithTag(IntervalRunPanelTestTags.FINISH_CARD).assertIsDisplayed()
    }
}
