package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.feature.report.ResultFixtures.ready
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T028: 판정 줄의 "구간 페이스 고르기" 지표(FR-002). 통과에 쓰지 않고 0~100 점수로 바꾸지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SplitEvennessIndicatorTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(state: ResultUiState) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(state = state, onKeep = {}, onDiscard = {}, onClose = {}, onOpenAssessment = {})
            }
        }
    }

    @Test
    fun `G03 들쭉날쭉한 구간은 통과로 보이고 지표만 들쭉날쭉이다`() {
        val expected = ReportGoldenSamples.of(ReportGoldenSampleId.G03_UNEVEN_SPLITS).expected
        show(ready(record(report = report(ratio = expected.inRangeTimeRatio, cv = expected.splitPaceCv, passed = expected.passed))))

        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithText("목표 페이스를 지킨 시간 96% · 기준 70%").assertExists()
        composeRule.onNodeWithText("구간 페이스 고르기").assertExists()
        composeRule.onNodeWithText("구간 페이스 차이 8% · 들쭉날쭉").assertExists()
    }

    @Test
    fun `완주 구간 2개 미만이면 지표 줄이 없고 점수로 바꾼 값도 없다`() {
        show(ready(record(report = report(ratio = 0.88, cv = null, passed = true))))

        composeRule.onAllNodesWithText("구간 페이스 고르기").assertCountEquals(0)
        composeRule.onAllNodes(hasText("구간 페이스 차이", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("점수", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `인터벌 기록은 변동계수가 있어도 지표 줄이 없다`() {
        show(ready(ResultFixtures.intervalRecord(cv = 0.0817)))

        composeRule.onAllNodesWithText("구간 페이스 고르기").assertCountEquals(0)
    }

    @Test
    fun `고름 정도는 report-rules 경계로 나눈다`() {
        assertEquals(SplitEvennessLine(3, SplitEvenness.EVEN), ResultUiStateFactory.evenness(0.039))
        assertEquals(SplitEvennessLine(4, SplitEvenness.NORMAL), ResultUiStateFactory.evenness(0.04))
        assertEquals(SplitEvennessLine(7, SplitEvenness.NORMAL), ResultUiStateFactory.evenness(0.0799))
        assertEquals(SplitEvennessLine(8, SplitEvenness.UNEVEN), ResultUiStateFactory.evenness(0.08))
    }
}
