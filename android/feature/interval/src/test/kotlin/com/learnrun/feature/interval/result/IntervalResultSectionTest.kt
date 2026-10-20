package com.learnrun.feature.interval.result

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.ExcludedReason
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.interval.IntervalSamples
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * T026: 009 결과 화면 인터벌 섹션(quickstart 4절, FR-020~022).
 * 에뮬레이터 없이 돌도록 Robolectric으로 둔다. 기록은 IntervalSamples 표본을 그대로 쓴다.
 * 섹션이 테스트 화면 높이보다 길어(009는 스크롤 안에 둔다) 아래쪽 글자는 표시 여부 대신 존재 여부로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalResultSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(
        intervals: List<Interval>,
        summary: IntervalSummary,
        heartRateFilling: Boolean = false,
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                IntervalResultSection(intervals = intervals, summary = summary, heartRateFilling = heartRateFilling)
            }
        }
    }

    private fun show(
        record: RunRecord,
        heartRateFilling: Boolean = false,
    ) = show(record.intervals(), record.summary(), heartRateFilling)

    private fun RunRecord.intervals(): List<Interval> = requireNotNull(tracking.intervals)

    private fun RunRecord.summary(): IntervalSummary = requireNotNull(tracking.intervalSummary)

    private fun percent(ratio: Double?): String = "${(requireNotNull(ratio) * 100).roundToInt()}%"

    private fun inBar(index: Int): SemanticsMatcher = hasAnyAncestor(hasTestTag(IntervalResultSectionTestTags.bar(index)))

    // 섹션 안 글자를 화면 순서대로 읽는다.
    private fun sectionTexts(): List<String> =
        composeRule
            .onAllNodes(hasAnyAncestor(hasTestTag(IntervalResultSectionTestTags.SECTION)), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

    @Test
    fun completedShowsSixFastAndSixRecoveryBarsInOrder() {
        val record = IntervalSamples.completed()
        show(record)

        val labels = sectionTexts().filter { BAR_LABEL.matches(it) }
        val expected = (1..6).flatMap { listOf("빠른 $it", "회복 $it") }
        assertEquals(expected, labels)
        record.intervals().filter { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY }.forEach { interval ->
            composeRule.onNode(hasText(percent(interval.inRangeTimeRatio)) and inBar(interval.index)).assertExists()
        }
        // 워밍업·쿨다운은 막대가 없다.
        composeRule.onAllNodesWithText("워밍업").assertCountEquals(0)
        composeRule.onAllNodesWithText("쿨다운").assertCountEquals(0)
    }

    @Test
    fun completedShowsAveragesAndPassFromSummary() {
        val record = IntervalSamples.completed()
        show(record)

        val texts = sectionTexts()
        assertEquals(percent(record.summary().fastAverageRatio), texts[texts.indexOf("빠른 구간 평균") + 1])
        assertEquals(percent(record.summary().recoveryAverageRatio), texts[texts.indexOf("회복 구간 평균(참고)") + 1])
        assertEquals("통과", texts[texts.indexOf("통과 여부") + 1])
        composeRule.onAllNodesWithText("통과를 판정하지 않았어요", substring = true).assertCountEquals(0)
    }

    @Test
    fun noScoreOrStars() {
        show(IntervalSamples.completed())

        composeRule.onAllNodesWithText("점수", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("★", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("☆", substring = true).assertCountEquals(0)
    }

    @Test
    fun excludedSegmentShowsLabelAndIsLeftOutOfAverage() {
        val record = IntervalSamples.withExcluded()
        show(record)

        composeRule.onNode(hasText("판정 제외") and inBar(3)).assertExists()
        composeRule.onAllNodesWithText("판정 제외").assertCountEquals(1)
        // 제외 구간 막대 자리에는 비율이 없다.
        composeRule.onAllNodes(hasText("%", substring = true) and inBar(3)).assertCountEquals(0)

        val judged =
            record.intervals().filter { it.kind == SegmentKind.FAST && !it.excluded }.mapNotNull { it.inRangeTimeRatio }
        assertEquals(judged.average(), requireNotNull(record.summary().fastAverageRatio), 1e-9)
        val texts = sectionTexts()
        assertEquals(percent(judged.average()), texts[texts.indexOf("빠른 구간 평균") + 1])
    }

    @Test
    fun watchRecordShowsHeartRateNextToBars() {
        val record = IntervalSamples.heartRatePartial()
        show(record)

        val work = record.intervals().filter { it.kind == SegmentKind.FAST || it.kind == SegmentKind.RECOVERY }
        work.filter { it.inHeartRateRangeRatio != null }.forEach { interval ->
            composeRule.onNode(hasText("심박 ${percent(interval.inHeartRateRangeRatio)}") and inBar(interval.index)).assertExists()
        }
        // 끝내 못 채운 구간은 빈칸이다.
        composeRule.onAllNodes(hasText("심박", substring = true) and inBar(5)).assertCountEquals(0)
        composeRule.onAllNodesWithText("심박 채우는 중").assertCountEquals(0)
    }

    @Test
    fun heartRateFillingShowsPlaceholderOnlyForMissingSegments() {
        val record = IntervalSamples.heartRatePartial()
        show(record, heartRateFilling = true)

        composeRule.onNode(hasText("심박 채우는 중") and inBar(5)).assertExists()
        composeRule.onNode(hasText("심박 채우는 중") and inBar(6)).assertExists()
        composeRule.onAllNodesWithText("심박 채우는 중").assertCountEquals(2)
        // 페이스 달성률은 먼저 보인다.
        composeRule.onNode(hasText(percent(record.intervals()[5].inRangeTimeRatio)) and inBar(5)).assertExists()
    }

    @Test
    fun excludedSegmentStillShowsHeartRate() {
        val record = IntervalSamples.heartRatePartial()
        // 빠른 구간 2(index 3)가 GPS 끊김으로 판정 제외됐어도 심박 비율은 남는다.
        val intervals =
            record.intervals().map { interval ->
                if (interval.index == 3) {
                    interval.copy(inRangeTimeRatio = null, excluded = true, excludedReason = ExcludedReason.SIGNAL_LOST)
                } else {
                    interval
                }
            }
        val heartRatio = requireNotNull(intervals[3].inHeartRateRangeRatio)
        show(intervals, record.summary())

        composeRule.onNode(hasText("판정 제외") and inBar(3)).assertExists()
        composeRule.onNode(hasText("심박 ${percent(heartRatio)}") and inBar(3)).assertExists()
    }

    @Test
    fun phoneOnlyRecordHasNoHeartRate() {
        show(IntervalSamples.completed(), heartRateFilling = true)

        composeRule.onAllNodesWithText("심박", substring = true).assertCountEquals(0)
    }

    @Test
    fun unfinishedShowsNotJudgedNotice() {
        val record = IntervalSamples.unfinished()
        show(record)

        val texts = sectionTexts()
        assertEquals("판정 안 함", texts[texts.indexOf("통과 여부") + 1])
        composeRule.onNodeWithText("끝낸 구간이 절반이 안 돼 통과를 판정하지 않았어요").assertExists()
    }

    @Test
    fun notJudgeableShowsExcludedNotice() {
        val record = IntervalSamples.completed()
        val summary = record.summary().copy(judgeable = false, passed = null)
        show(record.intervals(), summary)

        composeRule.onNodeWithText("판정 제외 구간이 많아 통과를 판정하지 않았어요").assertExists()
        composeRule.onAllNodesWithText("끝낸 구간이 절반이", substring = true).assertCountEquals(0)
    }

    @Test
    fun adjustedSegmentShowsMarkAndAdjustedTarget() {
        val record = IntervalSamples.completed()
        val adjustedPace = PaceRange(410.0, 440.0)
        val intervals =
            record.intervals().map { interval ->
                when (interval.index) {
                    // 피로 조정: 목표가 20초/km 느려졌다.
                    5 -> interval.copy(adjusted = true, originalTargetPace = interval.targetPace, targetPace = adjustedPace)

                    // 과강도로 끊음: 목표는 그대로다.
                    7 -> interval.copy(adjusted = true, originalTargetPace = interval.targetPace)

                    else -> interval
                }
            }
        show(intervals, record.summary())

        composeRule.onNode(hasText("조정됨") and inBar(5)).assertExists()
        composeRule.onNode(hasText("조정 목표 6'50\" ~ 7'20\"") and inBar(5)).assertExists()
        composeRule.onNode(hasText("조정됨") and inBar(7)).assertExists()
        composeRule.onAllNodes(hasText("조정 목표", substring = true) and inBar(7)).assertCountEquals(0)
        composeRule.onAllNodesWithText("조정됨").assertCountEquals(2)
    }

    private companion object {
        val BAR_LABEL = Regex("^(빠른|회복) \\d+$")
    }
}
