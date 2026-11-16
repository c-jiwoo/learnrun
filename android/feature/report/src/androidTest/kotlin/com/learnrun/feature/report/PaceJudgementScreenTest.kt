package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.chart.PaceFlowChartTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
import com.learnrun.feature.report.ResultFixtures.ready
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// T108·T146: 판정 창 규칙(FR-001·FR-003, 2026-11-04)을 실제 판정 엔진으로 계산해 판정 카드·페이스 흐름 카드에 보이는지 본다.
// 7:30 목표(범위 7:15~7:45)로 30분 달린 기록이다.
@RunWith(AndroidJUnit4::class)
class PaceJudgementScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val pace730 = PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0)

    /** 30초마다 [paceAt](분 → 초/km)으로 30분 달린 기록을 기본 규칙으로 판정한다. */
    private fun judged(paceAt: (Double) -> Double): RunRecord {
        val route = ReportTracks.route(STARTED_AT, List(60) { i -> Leg(30, paceAt(i * 0.5 + 0.25)) })
        val tracking = ReportTracks.tracking(route).copy(completed = true)
        val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = pace730)
        val result =
            ReportJudgementEngine(ReportGoldenSamples.clock())
                .evaluate(start, TrackingResult(tracking), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)
        return ResultFixtures
            .record(tracking = tracking, report = ReportRecordMapper.toReport(result))
            .copy(start = start)
    }

    private fun show(record: RunRecord) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(state = ready(record), onKeep = {}, onDiscard = {}, onClose = {}, onOpenAssessment = {})
            }
        }
    }

    @Test
    fun `완만하게_처진_러닝은_통과이고_후반_페이스_줄은_지킨_것으로_보인다`() {
        show(judged { m -> 438.0 + 28.0 * m / 30 })

        composeRule.onNodeWithText("목표 페이스 유지 100% · 70% 이상").assertExists()
        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.check(JudgeCheckKind.LATE_PACE)).performScrollTo().assertExists()
        composeRule.onNodeWithText("/km보다 느려지지 않았어요", substring = true).assertExists()
        composeRule.onNodeWithTag(ResultTestTags.FAIL_REASON).assertDoesNotExist()
    }

    @Test
    fun `후반에_크게_꺾인_러닝은_비율이_기준을_넘어도_실패이고_후반_페이스가_실패_이유다`() {
        show(judged { m -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 })

        composeRule.onNodeWithText("후반 페이스").performScrollTo().assertExists()
        composeRule.onNodeWithText("페이스가 기준보다 느려졌어요", substring = true).assertExists()
        composeRule
            .onNode(hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.LATE_PACE))))
            .assertExists()
        composeRule.onNodeWithText("후반 페이스가 기준보다 느려졌어요").assertExists()
        composeRule.onNodeWithText("통과").assertDoesNotExist()
    }

    @Test
    fun `판정_그래프는_판정_카드_아래_경로_지도_위에_한_줄_요약과_함께_보인다`() {
        show(judged { m -> 438.0 + 28.0 * m / 30 })

        val verdict = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.VERDICT)).getUnclippedBoundsInRoot()
        val flow = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PACE_FLOW)).getUnclippedBoundsInRoot()
        val route = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.ROUTE)).getUnclippedBoundsInRoot()
        assertTrue(verdict.top < flow.top && flow.top < route.top)
        composeRule.onNodeWithText("페이스 흐름").assertExists()
        composeRule.onNodeWithTag(PaceFlowChartTestTags.CHART, useUnmergedTree = true).assertExists()
        // 판정 카드 "목표 페이스 유지 N%"와 같은 말이라 페이스 흐름 요약에 두지 않는다(2026-11-16).
        composeRule.onNodeWithText("목표 페이스를 100% 유지했어요").assertDoesNotExist()
    }
}
