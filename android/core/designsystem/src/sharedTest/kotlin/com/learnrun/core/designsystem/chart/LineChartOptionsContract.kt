package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.size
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
import org.junit.Rule
import org.junit.Test

/** 009 지표 그래프용 [LineChart] 옵션(T065): 배경 띠, 바깥 커서, 점 없는 긴 계열. 같은 계약을 Robolectric과 기기에서 확인한다. */
abstract class LineChartOptionsContract {
    @get:Rule
    val compose = createComposeRule()

    private fun flat(
        key: String,
        y: Double,
    ) = LineChartSeries(key, key, listOf(ChartPoint(0.0, y), ChartPoint(10.0, y)))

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
