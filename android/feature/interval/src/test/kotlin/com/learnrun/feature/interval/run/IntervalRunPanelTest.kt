package com.learnrun.feature.interval.run

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.fixtures.interval.IntervalSamples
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
    ) = IntervalView(
        kind = kind,
        label = label,
        remainingMs = remainingMs,
        index = index,
        total = 6,
        targetPace = if (kind == SegmentKind.FAST) IntervalSamples.FAST_PACE else null,
        targetHeartRate = targetHeartRate,
        totalRemainingMs = totalRemainingMs,
        adjusted = false,
        finishSuggested = false,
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
}
