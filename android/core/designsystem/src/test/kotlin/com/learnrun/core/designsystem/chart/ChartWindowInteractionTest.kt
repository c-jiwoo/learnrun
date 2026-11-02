package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartWindowInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val window = ChartTimeWindow(ChartRange(0.0, 2700.0))
    private val cursor = ChartCursorState()
    private val scroll = androidx.compose.foundation.ScrollState(0)

    private fun show() {
        val gap = ChartInterruption(229.0, 243.0, ChartInterruptionKind.MISSING, ChartPoint(229.0, 170.0), ChartPoint(243.0, 170.0))
        val charts =
            listOf("pace", "cadence", "heart").map { key ->
                SyncedMetricChart(
                    key,
                    key,
                    listOf(
                        LineChartSeries(
                            key,
                            key,
                            listOf(
                                ChartPoint(0.0, 170.0),
                                ChartPoint(229.0, 170.0),
                                ChartPoint(236.0, null),
                                ChartPoint(243.0, 170.0),
                                ChartPoint(2700.0, 170.0),
                            ),
                        ),
                    ),
                    key,
                    yAxis = ChartAxis(ChartRange(160.0, 180.0)),
                    interruptions = listOf(gap),
                    valueAt = { "170" },
                )
            }
        compose.setContent {
            LearnRunTheme {
                Column(Modifier.verticalScroll(scroll)) {
                    ChartTimeControls("${window.range.min} – ${window.range.max}", window.minutes == 10, {
                        window.selectMinutes(if (it) 10 else 5)
                        cursor.clear()
                    })
                    SyncedMetricCharts(
                        charts,
                        window.range,
                        { it.toInt().toString() },
                        cursor = cursor,
                        timeWindow = window,
                        selectionOnly = true,
                    )
                }
            }
        }
    }

    private fun chart() = compose.onNodeWithTag(SyncedMetricChartsTestTags.chart("pace"), true)

    @Test fun `tap shows only selected notice and dismiss does not move charts`() {
        show()
        compose.onNodeWithTag("chart_notice_pace", true).assertDoesNotExist()
        val bounds = chart().fetchSemanticsNode().boundsInRoot
        val plot = chart().fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart().performTouchInput { click(Offset(plot.left + plot.width * 236f / 600, plot.center.y)) }
        compose.onNodeWithTag("chart_notice_pace", true).assertExists()
        compose.onNodeWithTag("chart_notice_cadence", true).assertDoesNotExist()
        compose.onNodeWithTag(SyncedMetricChartsTestTags.value("pace"), true).assertTextEquals("—")
        assertEquals(bounds, chart().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("chart_notice_close_pace", true).performClick()
        compose.onNodeWithTag("chart_notice_pace", true).assertDoesNotExist()
        compose.runOnIdle { assertNull(cursor.x) }
    }

    @Test fun `horizontal pan clears selection and switch changes time span`() {
        show()
        val plot = chart().fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart().performTouchInput { swipe(Offset(plot.right - 5, plot.center.y), Offset(plot.center.x, plot.center.y), 250) }
        compose.runOnIdle {
            assertTrue(window.start > 200)
            assertNull(cursor.x)
            assertEquals(0, scroll.value)
        }
        compose.onNodeWithTag("chart_time_toggle", true).performClick()
        compose.runOnIdle { assertEquals(300.0, window.span, 0.0) }
    }

    @Test fun `long press inspects values without moving time window`() {
        show()
        val plot = chart().fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart().performTouchInput {
            down(Offset(plot.left + plot.width * .7f, plot.center.y))
            advanceEventTime(700)
            moveTo(Offset(plot.left + plot.width * .85f, plot.center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(0.0, window.start, 0.0)
            assertNotNull(cursor.x)
            assertTrue(cursor.x!! > 400)
        }
    }

    @Test fun `vertical swipe scrolls parent and leaves window and cursor alone`() {
        show()
        val plot = chart().fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        chart().performTouchInput { swipe(Offset(plot.center.x, plot.bottom), Offset(plot.center.x, plot.top), 250) }
        compose.runOnIdle {
            assertEquals(0.0, window.start, 0.0)
            assertNull(cursor.x)
            assertTrue(scroll.value > 0)
        }
    }
}
