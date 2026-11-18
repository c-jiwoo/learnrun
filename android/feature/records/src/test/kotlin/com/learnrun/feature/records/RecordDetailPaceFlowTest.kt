package com.learnrun.feature.records

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.chart.PaceFlowChartTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.report.judge.PaceJudgementChartBuilder
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import com.learnrun.feature.records.detail.RecordDetailScreen
import com.learnrun.feature.records.detail.RecordDetailState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T109: 011 기록 상세에서도 결과 화면과 같은 판정 그래프(009 FR-041)와 "후반 페이스" 줄이 보이는지 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecordDetailPaceFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0))

    // 7:30 목표로 30분, 20분 뒤 8:40까지 꺾인 러닝(깊이 가드 실패).
    private fun paceAt(minute: Double): Double = if (minute < 20) 445.0 else 445.0 + (minute - 20) * 7.5

    private val collapsedChart =
        PaceJudgementChartBuilder.build(
            start,
            ReportTracks.tracking(ReportTracks.route(RUN_START, List(60) { i -> Leg(30, paceAt(i * 0.5 + 0.25)) })).copy(completed = true),
            elevation = null,
        )

    private fun show(detail: RecordDetail) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                RecordDetailScreen(RecordDetailState(detail, loading = false), {}, {}, {}, {}, {})
            }
        }
    }

    @Test
    fun `판정 그래프가 있으면 페이스 흐름 카드와 그래프를 보인다`() {
        show(detailOf(fixture(RecordsScenario.DETAIL_EQUALS)).copy(paceChart = collapsedChart))

        compose.onNodeWithTag("record_pace_flow").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("페이스 흐름").assertExists()
        // 카드의 추세 요약은 빠졌다(2026-11-16). 그래프만 그린다.
        compose.onNodeWithTag(PaceFlowChartTestTags.CHART, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `깊이 가드로 실패한 기록은 후반 페이스 줄을 보인다`() {
        val detail = detailOf(fixture(RecordsScenario.DETAIL_EQUALS))
        show(detail.copy(paceChart = collapsedChart, report = detail.report?.copy(inRangeTimeRatio = 0.85, passed = false)))

        compose.onNodeWithText("후반 페이스 · 후반에 목표보다 크게 느려졌어요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `옛 규칙으로 판정한 기록은 그래프 설명을 1분 평균 페이스로 쓴다`() {
        val old =
            PaceJudgementChartBuilder.build(
                start,
                ReportTracks.tracking(ReportTracks.route(RUN_START, List(14) { Leg(30, 447.0) })).copy(completed = true),
                elevation = null,
                ruleVersion = "report-1.0.0",
            )
        show(detailOf(fixture(RecordsScenario.DETAIL_EQUALS)).copy(paceChart = old))

        compose.onNodeWithTag("record_pace_flow").performScrollTo()
        // 범례는 카드에서 빠지고(2026-11-16) 그래프 설명에만 평균 길이가 들어 있다.
        compose.onNodeWithContentDescription("1분 평균 페이스", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("3분 평균 페이스", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `판정 그래프가 없으면 카드를 그리지 않는다`() {
        show(detailOf(fixture(RecordsScenario.DETAIL_EQUALS)).copy(paceChart = null))

        compose.onNodeWithTag("record_pace_flow").assertDoesNotExist()
        compose.onNodeWithText("후반 페이스", substring = true).assertDoesNotExist()
    }
}
