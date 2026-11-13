package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S15P31E104-585: 값 차이가 표시 단위보다 작으면 눈금 셋이 같은 글자가 됐다(QA 4차 F54, 성장세 "10:00" 세 번·같은 날짜 세 번).
 * 바로 앞 눈금과 같은 글자는 한 번만 둔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ChartAxisLabelsRobolectricTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        points: List<ChartPoint>,
        xFormatter: (Double) -> String,
        yFormatter: (Double) -> String,
    ) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LineChart(
                    series = listOf(LineChartSeries("growth", "측정 지속 시간", points)),
                    contentDescription = "측정 지속 시간",
                    xAxis = ChartAxis(formatter = xFormatter),
                    yAxis = ChartAxis(formatter = yFormatter),
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }
    }

    private fun labels() = compose.onNodeWithTag("chart").fetchSemanticsNode().config

    @Test
    fun `같은 글자가 되는 눈금은 한 번만 둔다`() {
        // 같은 날 두 측정이 모두 10:00(600초와 600.4초)인 성장세와 같다.
        show(
            points = listOf(ChartPoint(0.0, 600.0), ChartPoint(3_600_000.0, 600.4)),
            xFormatter = { "2026-11-13" },
            yFormatter = { seconds -> "%d:%02d".format(seconds.toLong() / 60, seconds.toLong() % 60) },
        )

        assertEquals(listOf("10:00"), labels()[ChartSemantics.YAxisLabels])
        assertEquals(listOf("2026-11-13"), labels()[ChartSemantics.XAxisLabels])
    }

    @Test
    fun `글자가 서로 다르면 눈금 셋을 그대로 둔다`() {
        show(
            points = listOf(ChartPoint(0.0, 540.0), ChartPoint(2.0, 660.0)),
            xFormatter = { "d${it.toInt()}" },
            yFormatter = { seconds -> "%d:%02d".format(seconds.toLong() / 60, seconds.toLong() % 60) },
        )

        assertEquals(listOf("9:00", "10:00", "11:00"), labels()[ChartSemantics.YAxisLabels])
        assertEquals(listOf("d0", "d1", "d2"), labels()[ChartSemantics.XAxisLabels])
    }

    @Test
    fun `막대 라벨은 이웃과 같아도 막대마다 둔다`() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                BarChart(
                    bars = listOf(BarChartItem("1", 2.0), BarChartItem("1", 3.0), BarChartItem("2", 4.0)),
                    contentDescription = "주간 거리",
                    modifier = Modifier.size(300.dp, 200.dp).testTag("chart"),
                )
            }
        }

        assertEquals(listOf("1", "1", "2"), labels()[ChartSemantics.XAxisLabels])
    }
}
