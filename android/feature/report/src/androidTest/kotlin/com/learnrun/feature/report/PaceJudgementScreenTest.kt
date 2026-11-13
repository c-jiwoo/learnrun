package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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

// T108: 판정 창 규칙(FR-001·FR-003, 2026-11-04)을 실제 판정 엔진으로 계산해 결과 화면에 보이는지 본다.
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
    fun `완만하게_처진_러닝은_통과이고_후반_페이스_줄이_없다`() {
        show(judged { m -> 438.0 + 28.0 * m / 30 })

        composeRule.onNodeWithText("목표보다 느려지지 않은 시간 100% · 기준 70%").assertExists()
        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithText("후반 페이스").assertDoesNotExist()
    }

    @Test
    fun `후반에_크게_꺾인_러닝은_비율이_기준을_넘어도_실패이고_후반_페이스_줄을_보인다`() {
        show(judged { m -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 })

        composeRule.onNodeWithText("후반 페이스").performScrollTo().assertExists()
        composeRule.onNodeWithText("후반에 목표보다 크게 느려졌어요").assertExists()
        composeRule.onNodeWithText("통과").assertDoesNotExist()
    }

    @Test
    fun `판정_그래프는_판정_줄_아래_경로_지도_위에_추세_요약과_함께_보인다`() {
        show(judged { m -> 438.0 + 28.0 * m / 30 })

        val header = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.HEADER)).getUnclippedBoundsInRoot()
        val flow = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PACE_FLOW)).getUnclippedBoundsInRoot()
        val route = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.ROUTE)).getUnclippedBoundsInRoot()
        assertTrue(header.top < flow.top && flow.top < route.top)
        composeRule.onNodeWithText("페이스 흐름").assertExists()
        composeRule.onNodeWithTag(PaceFlowChartTestTags.CHART, useUnmergedTree = true).assertExists()
        composeRule
            .onNodeWithTag(PaceFlowChartTestTags.SUMMARY, useUnmergedTree = true)
            .assertTextContains("후반으로 갈수록", substring = true)
            .assertTextContains("느려졌어요", substring = true)
        composeRule.onNodeWithText("판정에서 뺀 출발 구간").assertExists()
    }

    @Test
    fun `고르게_달린_러닝은_고르게_달렸다고_요약한다`() {
        show(judged { 447.0 })

        composeRule
            .onNodeWithTag(PaceFlowChartTestTags.SUMMARY, useUnmergedTree = true)
            .assertTextContains("처음부터 끝까지 고르게 달렸어요", substring = true)
    }
}
