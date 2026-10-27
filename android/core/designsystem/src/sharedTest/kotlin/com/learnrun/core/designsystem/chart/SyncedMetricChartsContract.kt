package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 009 쌓인 지표 차트와 공유 커서(T066). 같은 계약을 Robolectric과 기기에서 확인한다. */
abstract class SyncedMetricChartsContract {
    @get:Rule
    val compose = createComposeRule()

    private fun flat(
        key: String,
        y: Double,
    ) = LineChartSeries(key, key, listOf(ChartPoint(0.0, y), ChartPoint(10.0, y)))

    private fun charts(
        values: MutableList<Double> = mutableListOf(),
        elevationEmpty: Boolean = false,
    ) = listOf(
        SyncedMetricChart(
            key = "pace",
            title = "페이스",
            series = listOf(flat("pace", 360.0)),
            contentDescription = "페이스 그래프",
            // y 축 글자 폭이 달라도 plot 왼쪽은 같아야 한다.
            yAxis = ChartAxis(ChartRange(300.0, 420.0), formatter = { "${it.toInt()}초/킬로미터" }),
            valueAt = { x ->
                values += x
                "페이스 ${x.toInt()}"
            },
        ),
        SyncedMetricChart(
            key = "cadence",
            title = "케이던스",
            series = listOf(flat("cadence", 170.0)),
            contentDescription = "케이던스 그래프",
            yAxis = ChartAxis(ChartRange(150.0, 190.0), formatter = { it.toInt().toString() }),
            valueAt = { x -> "케이던스 ${x.toInt()}" },
        ),
        SyncedMetricChart(
            key = "elevation",
            title = "고도",
            series = if (elevationEmpty) emptyList() else listOf(flat("elevation", 30.0)),
            contentDescription = "고도 그래프",
            emptyText = "없음",
            valueAt = { null },
        ),
    )

    @Test
    fun stacked_charts_share_one_time_axis_and_one_cursor() {
        val cursor = ChartCursorState()
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                SyncedMetricCharts(
                    charts = charts(),
                    xRange = ChartRange(0.0, 10.0),
                    xFormatter = { "${it.toInt()}분" },
                    cursor = cursor,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        val pace = compose.onNodeWithTag(SyncedMetricChartsTestTags.chart("pace"), useUnmergedTree = true)
        val cadence = compose.onNodeWithTag(SyncedMetricChartsTestTags.chart("cadence"), useUnmergedTree = true)
        val pacePlot = pace.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        val cadencePlot = cadence.fetchSemanticsNode().config[ChartSemantics.PlotBounds]
        assertEquals(pacePlot.left, cadencePlot.left, 0.5f)
        assertEquals(pacePlot.right, cadencePlot.right, 0.5f)

        // 케이던스 차트 가운데를 누르면 모든 차트가 같은 시각(5분)의 값을 보인다.
        cadence.performTouchInput {
            click(
                Offset(cadencePlot.center.x, cadencePlot.center.y),
            )
        }
        compose.waitForIdle()
        assertEquals(5.0, cursor.x!!, 0.1)
        compose.onNodeWithTag(SyncedMetricChartsTestTags.CURSOR_TIME, useUnmergedTree = true).assertTextEquals("5분")
        compose.onNodeWithTag(SyncedMetricChartsTestTags.value("pace"), useUnmergedTree = true).assertTextEquals("페이스 5")
        compose.onNodeWithTag(SyncedMetricChartsTestTags.value("cadence"), useUnmergedTree = true).assertTextEquals("케이던스 5")

        // 페이스 차트에서 오른쪽 끝 근처로 끌면 커서가 따라간다.
        pace.performTouchInput {
            swipe(
                Offset(pacePlot.left + pacePlot.width * 0.2f, pacePlot.center.y),
                Offset(pacePlot.left + pacePlot.width * 0.95f, pacePlot.center.y),
            )
        }
        compose.waitForIdle()
        assertEquals(9.5, cursor.x!!, 0.2)
        compose.onNodeWithTag(SyncedMetricChartsTestTags.value("cadence"), useUnmergedTree = true).assertTextEquals("케이던스 9")
    }

    @Test
    fun metric_without_values_shows_empty_text_instead_of_chart() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                SyncedMetricCharts(
                    charts = charts(elevationEmpty = true),
                    xRange = ChartRange(0.0, 10.0),
                    xFormatter = { "${it.toInt()}분" },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        compose.onNodeWithText("고도", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(SyncedMetricChartsTestTags.empty("elevation"), useUnmergedTree = true).assertTextEquals("없음")
        compose.onNodeWithTag(SyncedMetricChartsTestTags.chart("elevation"), useUnmergedTree = true).assertDoesNotExist()
    }
}
