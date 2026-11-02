package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 009 지표 그래프용 [LineChart] 옵션(T065): 배경 띠, 바깥 커서, 점 없는 긴 계열. 같은 계약을 Robolectric과 기기에서 확인한다. */
abstract class LineChartOptionsContract {
    @Test
    fun metric_lines_are_clipped_at_all_four_plot_edges() {
        var lineColor = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                lineColor = LearnRunTheme.colors.primaryText
                LineChart(
                    series =
                        listOf(
                            LineChartSeries("horizontal", "horizontal", listOf(ChartPoint(-1.0, 2.0), ChartPoint(11.0, 2.0))),
                            LineChartSeries("vertical", "vertical", listOf(ChartPoint(5.0, -1.0), ChartPoint(5.0, 5.0))),
                        ),
                    contentDescription = "경계 확인",
                    xAxis = ChartAxis(ChartRange(0.0, 10.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 4.0)),
                    showMarkers = false,
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val image = node.captureToImage().toPixelMap()

        fun isLine(
            x: Int,
            y: Int,
        ): Boolean {
            val c = image[x, y]
            return kotlin.math.abs(c.red - lineColor.red) < 0.1f && kotlin.math.abs(c.green - lineColor.green) < 0.1f &&
                kotlin.math.abs(c.blue - lineColor.blue) < 0.1f
        }
        val x = plot.center.x.toInt()
        val y = plot.center.y.toInt()
        assertTrue("유효한 선은 plot 안에 남아야 한다", isLine(x, y))
        assertTrue("세로축 왼쪽에는 선이 없어야 한다", !isLine((plot.left - 2).toInt(), y))
        assertTrue("오른쪽 경계를 넘지 않아야 한다", !isLine((plot.right + 2).toInt(), y))
        assertTrue("위 경계를 넘지 않아야 한다", !isLine(x, (plot.top - 2).toInt()))
        assertTrue("가로축 아래에는 선이 없어야 한다", !isLine(x, (plot.bottom + 2).toInt()))
    }

    @Test
    fun reversed_axis_updates_cached_line_and_band_without_changing_values() {
        val reversed = mutableStateOf(false)
        val series = listOf(flat("pace", 1.0))
        var surface = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                surface = LearnRunTheme.colors.surface
                LineChart(
                    series = series,
                    contentDescription = "axis direction",
                    xAxis = ChartAxis(ChartRange(0.0, 10.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 4.0), reversed = reversed.value),
                    yBands = listOf(ChartYBand(3.5, 4.0, ChartBandColor.TARGET)),
                    showMarkers = false,
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val x = (plot.left + plot.width * 0.75f).toInt()
        val upperY = (plot.top + plot.height * 0.25f).toInt()
        val lowerY = (plot.top + plot.height * 0.9375f).toInt()
        assertEquals(surface, node.captureToImage().toPixelMap()[x, upperY])
        compose.runOnIdle { reversed.value = true }
        compose.waitForIdle()
        node.assert(SemanticsMatcher.expectValue(ChartSemantics.YReversed, true))
        val pixels = node.captureToImage().toPixelMap()
        assertNotEquals("같은 계열 캐시의 선도 위쪽으로 이동해야 한다", surface, pixels[x, upperY])
        assertNotEquals("반전된 y 띠는 아래에 그려져야 한다", surface, pixels[x, lowerY])
        assertEquals(listOf(1.0, 1.0), series.single().points.map { it.y })
    }

    @get:Rule
    val compose = createComposeRule()

    private fun flat(
        key: String,
        y: Double,
    ) = LineChartSeries(key, key, listOf(ChartPoint(0.0, y), ChartPoint(10.0, y)))

    @Test
    fun short_missing_bridge_has_contrast_and_visible_dash_gaps() {
        var gapColor = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                gapColor = LearnRunTheme.colors.cautionText
                LineChart(
                    series =
                        listOf(
                            LineChartSeries(
                                "pace",
                                "pace",
                                listOf(
                                    ChartPoint(0.0, 1.0),
                                    ChartPoint(4.8, 1.0),
                                    ChartPoint(5.0, null),
                                    ChartPoint(5.2, 1.0),
                                    ChartPoint(10.0, 1.0),
                                ),
                            ),
                        ),
                    contentDescription = "short gap",
                    xAxis = ChartAxis(ChartRange(0.0, 10.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 2.0)),
                    interruptions =
                        listOf(
                            ChartInterruption(4.8, 5.2, ChartInterruptionKind.MISSING, ChartPoint(4.8, 1.0), ChartPoint(5.2, 1.0)),
                        ),
                    showMarkers = false,
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val pixels = node.captureToImage().toPixelMap()
        val y = (plot.bottom - plot.height / 2).toInt()
        val colored =
            ((plot.left + plot.width * 0.48f).toInt()..(plot.left + plot.width * 0.52f).toInt()).map { x ->
                val pixel = pixels[x, y]
                kotlin.math.abs(pixel.red - gapColor.red) < 0.2f && kotlin.math.abs(pixel.green - gapColor.green) < 0.2f &&
                    kotlin.math.abs(pixel.blue - gapColor.blue) < 0.2f
            }
        assertTrue("공백 연결선은 대비가 높은 색이어야 한다", colored.any { it })
        assertTrue("짧은 연결선에도 대시 사이 빈 부분이 있어야 한다", colored.zipWithNext().any { (a, b) -> a && !b })
        assertTrue("빈 부분 뒤 대시가 다시 보여야 한다", colored.zipWithNext().any { (a, b) -> !a && b })
    }

    @Test
    fun x_and_y_bands_fill_the_background_under_the_line() {
        var surface = Color.Unspecified
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                surface = LearnRunTheme.colors.surface
                LineChart(
                    series = listOf(flat("pace", 1.0)),
                    contentDescription = "페이스",
                    xAxis = ChartAxis(ChartRange(0.0, 10.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 4.0)),
                    xBands = listOf(ChartXBand(0.0, 5.0, ChartBandColor.CAUTION)),
                    yBands = listOf(ChartYBand(3.0, 4.0, ChartBandColor.TARGET)),
                    showMarkers = false,
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node =
            compose
                .onNodeWithTag("chart")
                .assert(SemanticsMatcher.expectValue(ChartSemantics.XBandCount, 1))
                .assert(SemanticsMatcher.expectValue(ChartSemantics.YBandCount, 1))
        val image = node.captureToImage().toPixelMap()
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val midY = (plot.bottom - plot.height / 2).toInt()
        // x 띠 안(왼쪽 절반)과 밖(오른쪽 절반)
        val inX = image[(plot.left + plot.width / 4).toInt(), midY]
        val outX = image[(plot.left + plot.width * 3 / 4).toInt(), midY]
        assertNotEquals(surface, inX)
        assertEquals(surface, outX)
        // y 띠 안(위 1/4, x 띠 밖)
        val inY = image[(plot.left + plot.width * 3 / 4).toInt(), (plot.top + plot.height / 8).toInt()]
        assertNotEquals(surface, inY)
        assertNotEquals(inX, inY)
    }

    @Test
    fun cursor_is_drawn_from_outside_value_and_follows_it() {
        var cursorColor = Color.Unspecified
        val cursor = ChartCursorState(2.5)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                cursorColor = LearnRunTheme.colors.textPrimary
                LineChart(
                    series = listOf(flat("pace", 1.0)),
                    contentDescription = "페이스",
                    xAxis = ChartAxis(ChartRange(0.0, 10.0)),
                    yAxis = ChartAxis(ChartRange(0.0, 4.0)),
                    cursorX = { cursor.x },
                    showMarkers = false,
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
        val node = compose.onNodeWithTag("chart")
        val plot = node.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val y = (plot.top + plot.height / 2).toInt()
        val first = (plot.left + plot.width / 4).toInt()
        val second = (plot.left + plot.width * 3 / 4).toInt()
        node.captureToImage().toPixelMap().let { image ->
            assertEquals(cursorColor, image[first, y])
            assertNotEquals(cursorColor, image[second, y])
        }
        compose.runOnIdle { cursor.x = 7.5 }
        compose.waitForIdle()
        node.captureToImage().toPixelMap().let { image ->
            assertNotEquals(cursorColor, image[first, y])
            assertEquals(cursorColor, image[second, y])
        }
    }

    @Test
    fun hidden_markers_and_summary_description_for_long_series() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LineChart(
                    series = listOf(LineChartSeries("hr", "심박", (0..599).map { ChartPoint(it.toDouble(), 100.0 + it % 9) })),
                    contentDescription = "심박 그래프",
                    showMarkers = false,
                    describePoints = false,
                    modifier = Modifier.testTag("chart"),
                )
            }
        }
        compose
            .onNodeWithTag("chart")
            .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, 599))
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("심박 그래프. 심박")),
            )
    }
}
