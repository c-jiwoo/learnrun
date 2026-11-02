package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.chart.ChartSemantics
import com.learnrun.core.designsystem.chart.SyncedMetricChartsTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartPoint
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import com.learnrun.core.domain.report.chart.ValueRange
import com.learnrun.feature.report.charts.MetricDetailScreen
import com.learnrun.feature.report.charts.MetricDetailTestTags
import com.learnrun.feature.report.charts.MetricDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

// T063: 지표별 차트 세로 쌓기·한 차트에 한 지표, 20분 지점 탭 → 커서와 모든 지표 값, 인터벌·맞바람 띠, 고도 없음 "없음",
// 심박을 나중에 채우면 빈 구간이 채워짐(FR-022~FR-027).
// 기기 테스트. 에뮬레이터가 없어 지금은 컴파일만 하고, 같은 내용을 test/의 Robolectric 테스트로 돌린다.
@RunWith(AndroidJUnit4::class)
class MetricDetailScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val start: Instant = Instant.parse("2026-10-27T00:00:00Z")
    private val end: Instant = start.plus(Duration.ofMinutes(40))

    private fun at(minutes: Long): Instant = start.plus(Duration.ofMinutes(minutes))

    // 30초마다 한 점. value(분)으로 값을 만든다. 20분 정각에도 점이 있다.
    private fun series(
        metric: Metric,
        from: Long = 0,
        to: Long = 40,
        gaps: List<TimeRange> = emptyList(),
        value: (Double) -> Double,
    ): Series {
        val points =
            (from * 2..to * 2)
                .map { start.plusSeconds(it * 30) }
                .filter { time -> gaps.none { time > it.start && time < it.end } }
                .map { ChartPoint(it, value(Duration.between(start, it).toSeconds() / 60.0)) }
        return Series(metric, points, points, gaps)
    }

    private val heartGap = TimeRange(at(10), at(15))

    private fun data(
        heartFilled: Boolean = false,
        intervals: Boolean = false,
    ): ChartData {
        val bands =
            buildList {
                add(Band(BandKind.TARGET_RANGE, start, end, ValueRange(350.0, 370.0)))
                add(Band(BandKind.FIRST_KM, start, at(6)))
                add(Band(BandKind.AFTER_FATIGUE, at(15), end))
                add(Band(BandKind.HEADWIND, at(23), at(25)))
                add(Band(BandKind.PAUSE, at(30), at(31)))
                if (intervals) {
                    add(Band(BandKind.FAST, at(5), at(8)))
                    add(Band(BandKind.RECOVERY, at(8), at(10)))
                }
            }.sortedBy { it.start }
        return ChartData(
            series =
                mapOf(
                    Metric.PACE to series(Metric.PACE) { 360.0 },
                    Metric.GAP to series(Metric.GAP) { 355.0 },
                    Metric.CADENCE to series(Metric.CADENCE) { 170.0 },
                    Metric.HEART_RATE to
                        series(Metric.HEART_RATE, gaps = if (heartFilled) emptyList() else listOf(heartGap)) { 140.0 + it.toInt() / 10 },
                ),
            bands = bands,
            timeAxis = TimeRange(start, end),
        )
    }

    private var state by mutableStateOf<MetricDetailUiState>(MetricDetailUiState.Loading)

    private fun show(initial: MetricDetailUiState) {
        state = initial
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                MetricDetailScreen(state = state, onBack = {})
            }
        }
    }

    private fun chart(metric: Metric) = compose.onNodeWithTag(SyncedMetricChartsTestTags.chart(metric.name), useUnmergedTree = true)

    private fun value(metric: Metric) = compose.onNodeWithTag(SyncedMetricChartsTestTags.value(metric.name), useUnmergedTree = true)

    private fun advanceWindows(count: Int) {
        repeat(count) {
            chart(Metric.PACE).performScrollTo()
            val actions = compose.onNodeWithTag("chart_input_PACE", true).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle { actions[1].action() }
            compose.waitForIdle()
        }
    }

    @Test
    fun `지표마다_차트를_따로_위아래로_쌓고_한_차트에는_한_지표_선만_그린다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        val tops =
            listOf(Metric.PACE, Metric.GAP, Metric.CADENCE).map { metric ->
                chart(metric).performScrollTo()
                // 한 차트에 계열이 하나면 접근성 설명이 "그래프 설명. 계열 이름" 하나다.
                chart(metric).assert(
                    SemanticsMatcher("계열 하나") { node ->
                        node.config[SemanticsProperties.ContentDescription].single().count { it == '.' } == 1
                    },
                )
                chart(metric).fetchSemanticsNode().positionInRoot.y
            }
        // 스크롤 후에도 순서대로 아래에 있다.
        chart(Metric.PACE).performScrollTo()
        val pace = chart(Metric.PACE).fetchSemanticsNode().positionInRoot.y
        val cadence = chart(Metric.CADENCE).fetchSemanticsNode().positionInRoot.y
        org.junit.Assert.assertTrue("페이스 차트가 케이던스 차트 위에 있어야 한다: $tops", pace < cadence)
    }

    @Test
    fun `20분_지점을_누르면_커서_시각과_모든_지표_값이_함께_보인다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        advanceWindows(3)
        chart(Metric.PACE).performScrollTo()
        val plot = chart(Metric.PACE).fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart(Metric.PACE).performTouchInput { click(Offset(plot.left + plot.width / 2, plot.center.y)) }
        compose.waitForIdle()
        compose.onNodeWithTag(SyncedMetricChartsTestTags.CURSOR_TIME, useUnmergedTree = true).assertTextEquals("선택 20:00")
        value(Metric.PACE).assertTextEquals("6'00\"")
        value(Metric.GAP).assertTextEquals("5'55\"")
        value(Metric.CADENCE).assertTextEquals("170 spm")
        value(Metric.HEART_RATE).assertTextEquals("142 bpm")
    }

    @Test
    fun `띠는_기록_구간_목록_그대로_모든_차트에_칠하고_인터벌이면_빠른·회복_띠가_더해진다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        // 처음 1km·피로·맞바람·일시정지 4개
        chart(Metric.PACE).assert(SemanticsMatcher.expectValue(ChartSemantics.XBandCount, 3))
        chart(Metric.PACE).assert(SemanticsMatcher.expectValue(ChartSemantics.YBandCount, 0))
        chart(Metric.PACE).assert(SemanticsMatcher.expectValue(ChartSemantics.YReversed, true))
        chart(Metric.GAP).assert(SemanticsMatcher.expectValue(ChartSemantics.YReversed, true))
        chart(Metric.CADENCE).assert(SemanticsMatcher.expectValue(ChartSemantics.YReversed, false))
        chart(Metric.CADENCE).assert(SemanticsMatcher.expectValue(ChartSemantics.YBandCount, 0))
        compose.onNodeWithTag(MetricDetailTestTags.band(BandKind.HEADWIND), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(MetricDetailTestTags.band(BandKind.FAST), useUnmergedTree = true).assertDoesNotExist()

        state = MetricDetailUiState.Ready(data(intervals = true), heartRateRecorded = true)
        compose.waitForIdle()
        chart(Metric.PACE).assert(SemanticsMatcher.expectValue(ChartSemantics.XBandCount, 5))
        compose.onNodeWithTag(MetricDetailTestTags.band(BandKind.FAST), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(MetricDetailTestTags.band(BandKind.RECOVERY), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `고도가_없으면_고도_칸에_없음을_보인다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        compose
            .onNodeWithTag(SyncedMetricChartsTestTags.empty(Metric.ELEVATION.name), useUnmergedTree = true)
            .performScrollTo()
            .assertTextEquals("없음")
        chart(Metric.ELEVATION).assertDoesNotExist()
    }

    @Test
    fun `심박을_나중에_채우면_빈_구간이_이어지고_다른_지표는_그대로다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        advanceWindows(2)
        chart(Metric.HEART_RATE).performScrollTo()
        val before = chart(Metric.HEART_RATE).fetchSemanticsNode().config[ChartSemantics.SegmentCount]
        val paceBefore = chart(Metric.PACE).fetchSemanticsNode().config[ChartSemantics.SegmentCount]

        state = MetricDetailUiState.Ready(data(heartFilled = true), heartRateRecorded = true)
        compose.waitForIdle()
        val after = chart(Metric.HEART_RATE).fetchSemanticsNode().config[ChartSemantics.SegmentCount]
        // 10~15분 빈 구간 30초 점 9개가 채워지고 끊겼던 선이 이어진다.
        assertEquals(before + 10, after)
        assertEquals(paceBefore, chart(Metric.PACE).fetchSemanticsNode().config[ChartSemantics.SegmentCount])
    }
}
