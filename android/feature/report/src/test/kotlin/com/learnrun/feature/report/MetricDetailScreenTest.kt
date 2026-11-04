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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

// T063: 지표별 차트 세로 쌓기·한 차트에 한 지표, 20분 지점 탭 → 커서와 모든 지표 값, 인터벌·맞바람 띠, 고도 없음 "없음",
// 심박을 나중에 채우면 빈 구간이 채워짐(FR-022~FR-027).
// 같은 내용의 기기 테스트는 androidTest/MetricDetailScreenTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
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
    fun `지표마다 차트를 따로 위아래로 쌓고 한 차트에는 한 지표 선만 그린다`() {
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
    fun `20분 지점을 누르면 커서 시각과 모든 지표 값이 함께 보인다`() {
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
    fun `띠는 기록 구간 목록 그대로 모든 차트에 칠하고 인터벌이면 빠른·회복 띠가 더해진다`() {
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
    fun `고도가 없으면 고도 칸에 없음을 보인다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        compose
            .onNodeWithTag(SyncedMetricChartsTestTags.empty(Metric.ELEVATION.name), useUnmergedTree = true)
            .performScrollTo()
            .assertTextEquals("없음")
        chart(Metric.ELEVATION).assertDoesNotExist()
    }

    @Test
    fun `심박을 나중에 채우면 빈 구간이 이어지고 다른 지표는 그대로다`() {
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

    @Test
    fun `측정 공백을 누르면 수치 대신 사유를 보이고 다른 지표 값은 유지한다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        advanceWindows(2)
        chart(Metric.HEART_RATE).performScrollTo()
        val plot = chart(Metric.HEART_RATE).fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart(Metric.HEART_RATE).performTouchInput { click(Offset(plot.left + plot.width * 0.3f, plot.center.y)) }
        compose.waitForIdle()
        value(Metric.HEART_RATE).assertTextEquals("—")
        value(Metric.CADENCE).assertTextEquals("170 spm")
        compose.onAllNodesWithText("점선은 측정값 없이", substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `일시정지 중에는 측정점이 남아 있어도 숫자 대신 정지 사유를 표시한다`() {
        show(MetricDetailUiState.Ready(data(), heartRateRecorded = true))
        advanceWindows(6)
        chart(Metric.PACE).performScrollTo()
        val plot = chart(Metric.PACE).fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart(Metric.PACE).performTouchInput { click(Offset(plot.left + plot.width * 0.05f, plot.center.y)) }
        compose.waitForIdle()
        value(Metric.PACE).assertTextEquals("—")
        value(Metric.CADENCE).assertTextEquals("—")
        compose.onAllNodesWithText("멈춘 구간은 선을 잇지 않아요", substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    // S15P31E104-428: 페이스 변화가 1초 미만이어도 세로축 글자 3개가 서로 달라야 한다.
    private fun paceOnly(value: (Double) -> Double): MetricDetailUiState =
        MetricDetailUiState.Ready(
            ChartData(
                series = mapOf(Metric.PACE to series(Metric.PACE, value = value), Metric.CADENCE to series(Metric.CADENCE) { 170.0 }),
                bands = emptyList(),
                timeAxis = TimeRange(start, end),
            ),
            heartRateRecorded = false,
        )

    private fun yLabels(metric: Metric): List<String> = chart(metric).fetchSemanticsNode().config[ChartSemantics.YAxisLabels]

    @Test
    fun `페이스 변화가 1초 미만이면 축을 넓혀 같은 축 글자를 반복하지 않는다`() {
        show(paceOnly { 458.1 + (it.toInt() % 2) * 0.5 })
        val labels = yLabels(Metric.PACE)
        assertEquals(3, labels.distinct().size)
        assertEquals("7'38\"", labels[1])
    }

    @Test
    fun `값이 모두 같아도 축 글자가 서로 다르다`() {
        show(paceOnly { 458.0 })
        assertEquals(listOf("7'23\"", "7'38\"", "7'53\""), yLabels(Metric.PACE))
        assertEquals(3, yLabels(Metric.CADENCE).distinct().size)
    }

    @Test
    fun `정상 범위면 값 범위 그대로 축 글자를 보인다`() {
        show(paceOnly { 330.0 + it * 2.25 })
        val labels = yLabels(Metric.PACE)
        assertEquals(3, labels.distinct().size)
        assertEquals("5'30\"", labels.first())
        assertEquals("7'00\"", labels.last())
    }
}
