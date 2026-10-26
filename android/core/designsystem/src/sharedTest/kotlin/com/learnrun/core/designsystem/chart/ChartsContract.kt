package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 같은 계약을 Robolectric과 기기에서 확인한다. */
abstract class ChartsContract {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun different_keys_and_estimates_never_connect_and_null_points_are_omitted() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LineChart(
                    series =
                        listOf(
                            LineChartSeries("first", "측정", listOf(ChartPoint(0.0, 1.0), ChartPoint(1.0, 2.0))),
                            LineChartSeries("second", "다른 구성", listOf(ChartPoint(2.0, 3.0))),
                            LineChartSeries(
                                "estimate",
                                "예상",
                                listOf(ChartPoint(3.0, 4.0), ChartPoint(4.0, null), ChartPoint(5.0, 6.0)),
                                connectPoints = false,
                            ),
                        ),
                    contentDescription = "성장세",
                    modifier = Modifier.testTag("chart"),
                )
            }
        }
        compose
            .onNodeWithTag("chart")
            .assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 5))
            .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, 1))
        compose.onNodeWithContentDescription("예상", substring = true).assertExists()
    }

    @Test
    fun zero_bars_have_a_visible_baseline_and_formatted_accessible_values() {
        var barColor = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                barColor = LearnRunTheme.colors.primaryText
                BarChart(
                    bars = listOf(BarChartItem("월", 0.0), BarChartItem("화", null), BarChartItem("수", 3.0)),
                    contentDescription = "요일별 거리",
                    valueFormatter = { "$it km" },
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        compose
            .onNodeWithTag("chart")
            .assert(SemanticsMatcher.expectValue(ChartSemantics.BarCount, 2))
        compose.onNodeWithContentDescription("월: 0.0 km", substring = true).assertExists()
        compose.onNodeWithContentDescription("화:", substring = true).assertDoesNotExist()
        val node = compose.onNodeWithTag("chart")
        val image = node.captureToImage().toPixelMap()
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val y = (plot.bottom - 1).toInt()
        assertEquals(barColor, image[(plot.left + plot.width / 6).toInt(), y])
        assertTrue(image[plot.center.x.toInt(), y] != barColor)
    }

    @Test
    fun markers_and_axis_formatters_are_accessible_and_overlay_is_composed() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LineChart(
                    series =
                        listOf(
                            LineChartSeries(
                                "weight",
                                "체중",
                                listOf(
                                    ChartPoint(0.0, 70.0, "직접 입력", ChartMarker.CIRCLE),
                                    ChartPoint(1.0, 71.0, "Health Connect", ChartMarker.SQUARE),
                                    ChartPoint(2.0, 72.0, "예상", ChartMarker.DIAMOND),
                                ),
                            ),
                        ),
                    contentDescription = "체중 추이",
                    xAxis = ChartAxis(formatter = { "날짜 $it" }),
                    yAxis = ChartAxis(formatter = { "$it kg" }),
                    overlay = { plot ->
                        assertTrue(plot.bounds.width > 0f)
                        androidx.compose.foundation.layout
                            .Box(Modifier.testTag("cursor-slot"))
                    },
                )
            }
        }
        compose.onNodeWithContentDescription("직접 입력", substring = true).assertExists()
        compose.onNodeWithContentDescription("Health Connect", substring = true).assertExists()
        compose.onNodeWithContentDescription("날짜 0.0", substring = true).assertExists()
        compose.onNodeWithContentDescription("70.0 kg", substring = true).assertExists()
        compose.onNodeWithTag("cursor-slot", useUnmergedTree = true).assertExists()
    }

    @Test
    fun canvas_draws_a_line_but_leaves_the_estimate_gap_empty() {
        var lineColor = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                lineColor = LearnRunTheme.colors.primaryText
                LineChart(
                    series =
                        listOf(
                            LineChartSeries("actual", "실측", listOf(ChartPoint(0.0, 1.0), ChartPoint(2.0, 1.0))),
                            LineChartSeries("estimate", "예상", listOf(ChartPoint(0.0, 3.0), ChartPoint(2.0, 3.0)), connectPoints = false),
                        ),
                    contentDescription = "선 분리",
                    xAxis = ChartAxis(ChartRange(0.0, 2.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 4.0)),
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val image = node.captureToImage().toPixelMap()
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val centerX = plot.center.x.toInt()
        val actualY = (plot.bottom - plot.height / 4).toInt()
        val estimateY = (plot.bottom - plot.height * 3 / 4).toInt()
        assertEquals(lineColor, image[centerX, actualY])
        assertTrue(image[centerX, estimateY] != lineColor)
    }

    @Test
    fun canvas_uses_different_marker_silhouettes() {
        var markerColor = Color.Unspecified
        var radius = 0f
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                markerColor = LearnRunTheme.colors.primaryText
                radius = with(LocalDensity.current) { LearnRunTheme.sizes.chartMarker.toPx() / 2 }
                LineChart(
                    listOf(
                        LineChartSeries(
                            "markers",
                            "출처",
                            listOf(
                                ChartPoint(1.0, 1.0, marker = ChartMarker.CIRCLE),
                                ChartPoint(2.0, 1.0, marker = ChartMarker.SQUARE),
                                ChartPoint(3.0, 1.0, marker = ChartMarker.DIAMOND),
                            ),
                            connectPoints = false,
                        ),
                    ),
                    "출처별 점",
                    Modifier.size(300.dp, 200.dp).testTag("chart"),
                    xAxis = ChartAxis(ChartRange(0.0, 4.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 2.0)),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val image = node.captureToImage().toPixelMap()
        val bounds = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val y = bounds.center.y
        val centers = (1..3).map { bounds.left + bounds.width * it / 4 }
        centers.forEach { assertEquals(markerColor, image[it.toInt(), y.toInt()]) }
        val pixelCounts =
            centers.map { center ->
                var count = 0
                for (px in (center - radius - 1).toInt()..(center + radius + 1).toInt()) {
                    for (py in (y - radius - 1).toInt()..(y + radius + 1).toInt()) {
                        if (image[px, py] == markerColor) count++
                    }
                }
                count
            }
        // 같은 지름의 사각형 > 원 > 마름모 면적을 실제 픽셀로 확인한다.
        assertTrue(pixelCounts[1] > pixelCounts[0])
        assertTrue(pixelCounts[0] > pixelCounts[2])
    }

    @Test
    fun empty_chart_explains_that_there_are_no_records() {
        compose.setContent { LearnRunTheme { LineChart(emptyList(), "성장세", Modifier.testTag("empty")) } }
        compose.onNodeWithContentDescription("표시할 기록이 없어요", substring = true).assertExists()
        compose.onNodeWithTag("empty").assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 0))
    }
}
