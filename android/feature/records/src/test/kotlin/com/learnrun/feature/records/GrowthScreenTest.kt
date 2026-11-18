package com.learnrun.feature.records

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.learnrun.core.designsystem.chart.ChartSemantics
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.records.GrowthBodySignals
import com.learnrun.core.domain.records.GrowthJourney
import com.learnrun.core.domain.records.GrowthJourneyBest
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthMonthlyBody
import com.learnrun.core.domain.records.GrowthSeries
import com.learnrun.core.domain.records.GrowthStartGoal
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.SeriesKey
import com.learnrun.feature.records.growth.GrowthPastState
import com.learnrun.feature.records.growth.GrowthSamples
import com.learnrun.feature.records.growth.GrowthScreen
import com.learnrun.feature.records.growth.GrowthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class GrowthScreenTest {
    @get:Rule val compose = createComposeRule()

    private var backs = 0
    private var retries = 0
    private var closes = 0
    private val opened = mutableListOf<Id>()

    private fun show(state: GrowthState) {
        compose.setContent {
            LearnRunTheme {
                GrowthScreen(
                    state = state,
                    onBack = { backs++ },
                    onRetry = { retries++ },
                    onOpenPastGoal = { opened += it },
                    onClosePastGoal = { closes++ },
                )
            }
        }
    }

    private fun show(view: GrowthView) = show(GrowthState(view))

    /** [tag] 노드 아래에 있는 글자 하나. 같은 글자가 다른 카드에도 있을 수 있어 카드로 좁힌다. */
    private fun textIn(
        tag: String,
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction =
        compose.onNode(hasText(text, substring = substring) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)

    private fun chartDescription(): String =
        compose
            .onNodeWithTag("growth_chart")
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .joinToString()

    private fun top(tag: String): Float =
        compose
            .onNodeWithTag(tag)
            .fetchSemanticsNode()
            .positionInRoot.y

    // ---- 불러오기·실패 ----

    @Test
    fun `loading state shows loading message only`() {
        show(GrowthState())
        compose.onNodeWithText("성장세를 불러오고 있어요").assertExists()
        compose.onNodeWithTag("growth_totals").assertDoesNotExist()
        compose.onNodeWithTag("growth_compare").assertDoesNotExist()
        compose.onNodeWithText("다시 시도").assertDoesNotExist()
    }

    @Test
    fun `failure shows message and retry calls onRetry`() {
        show(GrowthState(failed = true))
        compose.onNodeWithText("성장세를 불러오지 못했어요").assertExists()
        compose.onNodeWithText("다시 시도").performClick()
        assertEquals(1, retries)
        compose.onNodeWithTag("growth_compare").assertDoesNotExist()
    }

    @Test
    fun `top bar back calls onBack on the main growth view`() {
        show(GrowthSamples.duration())
        compose.onNodeWithText("성장세").assertExists()
        compose.onNodeWithContentDescription("뒤로").performClick()
        assertEquals(1, backs)
        assertEquals(0, closes)
    }

    // ---- 카드 구성 ----

    @Test
    fun `cards are ordered totals compare chart pace cadence history`() {
        show(historyView(allBests()))
        val order =
            listOf(
                "growth_totals",
                "growth_compare",
                "growth_chart_card",
                "growth_body_pace",
                "growth_body_cadence",
                "growth_history",
            ).map(::top)
        assertEquals(order.sorted(), order)
        assertTrue(order.toString(), order.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `no axis selector and no sustained or moving time series`() {
        show(GrowthSamples.duration())
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertCountEquals(0)
        compose.onAllNodesWithText("측정 지속 시간", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("도전 이동 시간", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("시간 고정", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("거리 고정", substring = true).assertCountEquals(0)
    }

    @Test
    fun `assessment sustained series alone is not drawn as growth`() {
        show(GrowthSamples.emptyDuration())
        compose.onAllNodesWithText("측정 지속 시간", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("growth_chart").assertDoesNotExist()
        compose.onNodeWithTag("growth_compare_first", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- 변화 카드 ----

    @Test
    fun `duration compare card shows distance change with first record pill and plus km delta`() {
        show(GrowthSamples.duration())
        textIn("growth_compare", "거리 변화").assertExists()
        textIn("growth_compare", "시간 변화").assertDoesNotExist()
        textIn("growth_compare_first", "3.62").assertExists()
        textIn("growth_compare_latest", "4.48").assertExists()
        textIn("growth_compare", "처음 기록").assertExists()
        textIn("growth_compare", "+0.86km").assertExists()
        compose.onNodeWithTag("growth_first_goal").assertDoesNotExist()
    }

    @Test
    fun `record compare card shows time change with minus delta for a faster finish`() {
        show(GrowthSamples.record())
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_compare", "거리 변화").assertDoesNotExist()
        textIn("growth_compare_first", "38:40").assertExists()
        textIn("growth_compare_latest", "33:12").assertExists()
        textIn("growth_compare", "처음 기록").assertExists()
        textIn("growth_compare", "−5:28").assertExists()
    }

    @Test
    fun `slower record shows plus time delta`() {
        val base = GrowthSamples.record()
        val line = base.series.single()
        val points = line.points.map { if (it.value == 1_992_000.0) it.copy(value = 2_360_000.0) else it }
        show(base.copy(series = listOf(line.copy(points = points))))
        // 38:40 → 39:20, 40초 느려졌다.
        textIn("growth_compare_latest", "39:20").assertExists()
        textIn("growth_compare", "+0:40").assertExists()
    }

    @Test
    fun `single value keeps the stage 1 goal and draws the point with a next record slot`() {
        val base = GrowthSamples.duration()
        val line = base.series.single()
        show(base.copy(series = listOf(line.copy(points = line.points.takeLast(1)))))
        // 비교는 값이 두 개부터라 변화 카드는 기록이 없을 때처럼 첫 스테이지 목표를 보인다.
        textIn("growth_first_goal", "스테이지 1 목표").assertExists()
        textIn("growth_first_goal", "4.15").assertExists()
        textIn("growth_compare", "처음 기록").assertDoesNotExist()
        compose.onNodeWithTag("growth_compare_delta", useUnmergedTree = true).assertDoesNotExist()
        // 곡선 카드는 빈 상태가 아니라 내 점과 다음 기록 자리다. 안내 문구는 없다.
        compose.onNodeWithTag("growth_chart").assertExists()
        compose.onNodeWithTag("growth_chart_preview").assertDoesNotExist()
        compose.onNodeWithTag("growth_chart_next_slot").assertExists()
        textIn("growth_chart_card", "다음 기록").assertExists()
        textIn("growth_chart_card", "이어져요", substring = true).assertDoesNotExist()
    }

    @Test
    fun `two values draw the curve without a next record slot`() {
        val base = GrowthSamples.duration()
        val line = base.series.single()
        show(base.copy(series = listOf(line.copy(points = line.points.takeLast(2)))))
        compose.onNodeWithTag("growth_chart_next_slot").assertDoesNotExist()
        textIn("growth_chart_card", "다음 기록").assertDoesNotExist()
        compose.onNodeWithTag("growth_first_goal").assertDoesNotExist()
    }

    @Test
    fun `past goal screen with one value still shows that value as its first record`() {
        val loaded = GrowthSamples.past()
        val past = checkNotNull(loaded.past)
        val view = checkNotNull(past.view)
        val line = view.series.single()
        show(loaded.copy(past = past.copy(view = view.copy(series = listOf(line.copy(points = line.points.takeLast(1)))))))
        // 비교 모양 그대로 오른쪽만 비워 둔다. 두 줄 안내는 없다.
        textIn("growth_compare_first", "33:40").assertExists()
        textIn("growth_compare", "처음 기록").assertExists()
        compose.onNode(hasTestTag("growth_compare_next") and hasText("–"), useUnmergedTree = true).assertExists()
        textIn("growth_compare", "다음 기록").assertExists()
        textIn("growth_compare", "기록이 하나 더 쌓이면", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("growth_chart_next_slot").assertExists()
    }

    @Test
    fun `duration without challenge values shows stage 1 goal and empty chart preview`() {
        show(GrowthSamples.emptyDuration())
        textIn("growth_compare", "거리 변화").assertExists()
        textIn("growth_first_goal", "스테이지 1 목표").assertExists()
        textIn("growth_first_goal", "30분 동안").assertExists()
        textIn("growth_first_goal", "4.15").assertExists()
        textIn("growth_compare", "처음 기록").assertDoesNotExist()
        compose.onNodeWithTag("growth_chart").assertDoesNotExist()
        textIn("growth_chart_preview", "첫 기록 도전을 기다리고 있어요").assertExists()
        textIn("growth_chart_preview", "스테이지 1 목표 4.15km").assertExists()
    }

    @Test
    fun `record without finished challenge shows stage 1 goal time`() {
        show(GrowthSamples.beforeFinish())
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_first_goal", "스테이지 1 목표").assertExists()
        textIn("growth_first_goal", "5km를").assertExists()
        textIn("growth_first_goal", "43:53").assertExists()
        textIn("growth_first_goal", "안에").assertExists()
        textIn("growth_chart_preview", "첫 완주를 기다리고 있어요").assertExists()
        textIn("growth_chart_preview", "스테이지 1 목표 43:53").assertExists()
    }

    // ---- 성장 곡선 ----

    @Test
    fun `chart shows up to eight points and swiping shows earlier records`() {
        show(tenPoints())
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 8))
        var description = chartDescription()
        assertTrue(description, description.contains("10월 3일:"))
        assertTrue(description, description.contains("10월 10일:"))
        assertFalse(description, description.contains("10월 1일:"))
        assertFalse(description, description.contains("10월 2일:"))
        textIn("growth_chart_card", "옆으로 밀면 이전 기록을 볼 수 있어요").assertExists()
        compose.onNodeWithTag("growth_point_tooltip", useUnmergedTree = true).assertDoesNotExist()

        chart.performTouchInput { swipeRight() }
        compose.waitForIdle()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 2))
        description = chartDescription()
        assertTrue(description, description.contains("10월 1일:"))
        assertFalse(description, description.contains("10월 3일:"))
    }

    @Test
    fun `refreshed growth view keeps the earlier page`() {
        var state by mutableStateOf(GrowthState(tenPoints()))
        compose.setContent { LearnRunTheme { GrowthScreen(state = state, onBack = {}) } }
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        chart.performTouchInput { swipeRight() }
        compose.waitForIdle()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 2))

        // 동기화로 같은 계열에 더 이른 기록 하나가 더 들어온 새 성장세가 온다.
        state = GrowthState(withOlderPoint(tenPoints()))
        compose.waitForIdle()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 3))
        val description = chartDescription()
        assertTrue(description, description.contains("9월 30일:"))
        assertTrue(description, description.contains("10월 1일:"))
        assertFalse(description, description.contains("10월 3일:"))
    }

    @Test
    fun `refreshed growth view keeps the selected point tooltip`() {
        val view = tenPoints().let { it.copy(series = it.series.map { line -> line.copy(points = line.points.takeLast(8)) }) }
        var state by mutableStateOf(GrowthState(view))
        compose.setContent { LearnRunTheme { GrowthScreen(state = state, onBack = {}) } }
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        val values = (2 until 10).map { 3_000.0 + it * 100.0 }
        chart.performTouchInput { click(pointOffset(chart.plotBounds(), 0, values)) }
        compose.waitForIdle()
        textIn("growth_point_tooltip", "10.3").assertExists()

        // 값은 같지만 새로 만든 성장세가 와도 고른 기록이 남아 있으면 말풍선을 그대로 둔다.
        state = GrowthState(view.copy(series = view.series.map { it.copy(points = it.points.toList()) }))
        compose.waitForIdle()
        textIn("growth_point_tooltip", "10.3").assertExists()

        // 고른 기록이 빠지면 말풍선을 닫는다.
        state = GrowthState(view.copy(series = view.series.map { it.copy(points = it.points.drop(1)) }))
        compose.waitForIdle()
        compose.onNodeWithTag("growth_point_tooltip", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `eight or fewer points have no swipe hint and tapping a point shows its tooltip`() {
        val view = tenPoints().let { it.copy(series = it.series.map { line -> line.copy(points = line.points.takeLast(8)) }) }
        show(view)
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 8))
        compose.onNodeWithText("옆으로 밀면 이전 기록을 볼 수 있어요").assertDoesNotExist()

        val values = (2 until 10).map { 3_000.0 + it * 100.0 }
        chart.performTouchInput { click(pointOffset(chart.plotBounds(), 0, values)) }
        compose.waitForIdle()
        textIn("growth_point_tooltip", "10.3").assertExists()
        textIn("growth_point_tooltip", "3.2km").assertExists()
        textIn("growth_point_tooltip", "통과").assertExists()
    }

    @Test
    fun `incomplete challenge without partial distance is left out of the chart`() {
        show(GrowthSamples.duration())
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        // 10월 27일 기록은 고정 시간을 못 채웠고 멈출 때까지 달린 거리가 없다.
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 7))
        assertFalse(chartDescription().contains("10월 27일:"))
    }

    @Test
    fun `incomplete challenge with partial distance is drawn as a failed point at that distance`() {
        val base = GrowthSamples.duration()
        val line = base.series.single()
        val points =
            line.points.map {
                if (it.valueState == GrowthValueState.INCOMPLETE) it.copy(partialDistanceMeters = 2_500.0) else it
            }
        show(base.copy(series = listOf(line.copy(points = points))))
        val chart = compose.onNodeWithTag("growth_chart").performScrollTo()
        chart.assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 8))
        val description = chartDescription()
        assertTrue(description, description.contains("10월 27일:"))
        assertTrue(description, description.contains("2.5km"))
        // 멈출 때까지 달린 거리는 그래프 높이에만 쓰고 비교 카드에는 쓰지 않는다.
        textIn("growth_compare_first", "3.62").assertExists()
        textIn("growth_compare_latest", "4.48").assertExists()

        val chartValues = points.map { it.value ?: it.partialDistanceMeters!! }
        val incomplete = points.indexOfFirst { it.valueState == GrowthValueState.INCOMPLETE }
        assertEquals(JudgementStatus.FAILED, points[incomplete].judgementState)
        chart.performTouchInput { click(pointOffset(chart.plotBounds(), incomplete, chartValues)) }
        compose.waitForIdle()
        textIn("growth_point_tooltip", "10.27").assertExists()
        textIn("growth_point_tooltip", "2.5km").assertExists()
        textIn("growth_point_tooltip", "실패").assertExists()
    }

    // ---- 평균 페이스·케이던스 ----

    @Test
    fun `pace and cadence cards are hidden without month data`() {
        show(GrowthSamples.duration().copy(bodySignals = null))
        compose.onNodeWithTag("growth_body_pace").assertDoesNotExist()
        compose.onNodeWithTag("growth_body_cadence").assertDoesNotExist()
        compose.onNodeWithText("평균 페이스").assertDoesNotExist()
        compose.onNodeWithText("케이던스").assertDoesNotExist()
    }

    @Test
    fun `pace and cadence cards show monthly line without delta pill`() {
        show(GrowthSamples.duration())
        compose.onNodeWithTag("growth_body_pace").performScrollTo()
        textIn("growth_body_pace", "평균 페이스").assertExists()
        textIn("growth_body_cadence", "케이던스").assertExists()
        compose
            .onNode(hasContentDescription("평균 페이스 9월 8'17\"에서 11월 6'42\""), useUnmergedTree = true)
            .assertExists()
        compose.onNode(hasContentDescription("케이던스 9월 148에서 11월 157"), useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("빨라졌어요", substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText("늘었어요", substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("growth_body_pace_delta") or hasTestTag("growth_body_cadence_delta")).assertCountEquals(0)
    }

    @Test
    fun `only the card with month values is shown`() {
        val signals =
            GrowthBodySignals(
                GrowthMonthlyBody(YearMonth.of(2026, 9), paceSecPerKm = null, cadenceSpm = 148.0),
                GrowthMonthlyBody(YearMonth.of(2026, 11), paceSecPerKm = null, cadenceSpm = 157.0),
            )
        show(GrowthSamples.duration().copy(bodySignals = signals))
        compose.onNodeWithTag("growth_body_pace").assertDoesNotExist()
        compose.onNodeWithTag("growth_body_cadence").assertExists()
    }

    // ---- 누적 기록 ----

    @Test
    fun `totals card shows run count distance and promotions`() {
        show(GrowthSamples.duration())
        textIn("growth_totals", "누적 기록").assertExists()
        compose.onNode(hasContentDescription("달린 횟수 14회"), useUnmergedTree = true).assertExists()
        compose.onNode(hasContentDescription("총 거리 52.3km"), useUnmergedTree = true).assertExists()
        compose.onNode(hasContentDescription("승급 3회"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `totals card is hidden without totals`() {
        show(GrowthSamples.duration().copy(totals = null))
        compose.onNodeWithTag("growth_totals").assertDoesNotExist()
        compose.onNodeWithTag("growth_compare").assertExists()
    }

    // ---- 버티기 여정: 다른 여정과 같은 모양 ----

    @Test
    fun `hold journey on fixed time shows continuous time as time change and draws the curve`() {
        show(holdView(Axis.DURATION, GrowthMetric.CONTINUOUS_TIME, listOf(580_000.0, 640_000.0, 860_000.0)))
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_compare", "거리 변화").assertDoesNotExist()
        textIn("growth_compare_first", "9:40").assertExists()
        textIn("growth_compare_latest", "14:20").assertExists()
        // 이어 달린 시간은 길수록 좋다. 늘어난 만큼 "+"다.
        textIn("growth_compare", "+4:40").assertExists()
        compose.onNodeWithTag("growth_chart").assertExists()
        compose.onNodeWithTag("growth_chart_preview").assertDoesNotExist()
        compose.onNodeWithText("버티기", substring = true).assertDoesNotExist()
        compose.onNodeWithText("쉬지 않고", substring = true).assertDoesNotExist()
    }

    @Test
    fun `shorter continuous time shows a minus delta`() {
        show(holdView(Axis.DURATION, GrowthMetric.CONTINUOUS_TIME, listOf(640_000.0, 610_000.0)))
        textIn("growth_compare_first", "10:40").assertExists()
        textIn("growth_compare_latest", "10:10").assertExists()
        textIn("growth_compare", "−0:30").assertExists()
        textIn("growth_compare", "+0:30").assertDoesNotExist()
    }

    @Test
    fun `ended hold journey opens its own continuous values in the past goal screen`() {
        val hold =
            GrowthJourney(
                DURATION_JOURNEY,
                JourneyKind.HOLD,
                Axis.DURATION,
                Goal(Axis.DURATION, durationMs = FIXED_30),
                instant(8, 23),
                instant(9, 20),
            )
        val view = holdView(Axis.DURATION, GrowthMetric.CONTINUOUS_TIME, listOf(580_000.0, 1_690_000.0))
        show(GrowthState(view = GrowthSamples.duration(), past = GrowthPastState(hold, Axis.DURATION, 30, instant(9, 20), view)))
        compose.onNodeWithText("이전 목표 기록").assertExists()
        textIn("growth_past_head", "30분").assertExists()
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_compare_first", "9:40").assertExists()
        textIn("growth_compare_latest", "28:10").assertExists()
        compose.onNodeWithTag("growth_chart_card").assertExists()
        compose.onNodeWithText("이 목표로 남긴 기록이 없어요").assertDoesNotExist()
    }

    @Test
    fun `hold journey on fixed distance shows continuous distance as distance change`() {
        show(holdView(Axis.RECORD, GrowthMetric.CONTINUOUS_DISTANCE, listOf(1_220.0, 1_280.0, 1_600.0)))
        textIn("growth_compare", "거리 변화").assertExists()
        textIn("growth_compare", "시간 변화").assertDoesNotExist()
        textIn("growth_compare_first", "1.22").assertExists()
        textIn("growth_compare_latest", "1.6").assertExists()
        textIn("growth_compare", "+0.38km").assertExists()
        compose.onNodeWithTag("growth_chart").assertExists()
        compose.onNodeWithText("첫 완주를 기다리고 있어요").assertDoesNotExist()
    }

    @Test
    fun `hold journey without values waits for the first challenge with the stage 1 goal`() {
        val view = holdView(Axis.DURATION, GrowthMetric.CONTINUOUS_TIME, emptyList())
        show(view.copy(startGoal = GrowthStartGoal(1, Goal(Axis.DURATION, durationMs = 540_000))))
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_first_goal", "9:00").assertExists()
        textIn("growth_chart_preview", "첫 기록 도전을 기다리고 있어요").assertExists()
    }

    @Test
    fun `hold stage 1 goal reads like the other journeys with the stage pace`() {
        val pace = PaceRange(500.0, 530.0)
        val time = holdView(Axis.DURATION, GrowthMetric.CONTINUOUS_TIME, emptyList())
        show(time.copy(startGoal = GrowthStartGoal(1, Goal(Axis.DURATION, durationMs = 540_000), pace)))
        // 늘리기 "30분 동안 4.15km"처럼 9분과 1단계 페이스 가운데로 낸 거리 하나만 둔다.
        textIn("growth_first_goal", "9분 동안").assertExists()
        textIn("growth_first_goal", "1.05").assertExists()
        textIn("growth_first_goal", "약", substring = true).assertDoesNotExist()
    }

    @Test
    fun `distance hold stage 1 goal reads like reduce with the stage pace`() {
        val pace = PaceRange(500.0, 530.0)
        val distance = holdView(Axis.RECORD, GrowthMetric.CONTINUOUS_DISTANCE, emptyList())
        show(distance.copy(startGoal = GrowthStartGoal(1, Goal(Axis.DISTANCE, distanceMeters = 1_100.0), pace)))
        // 줄이기 "5km를 43:53 안에"처럼 1.1km와 페이스 가운데로 낸 시간 하나만 둔다.
        textIn("growth_compare", "거리 변화").assertExists()
        textIn("growth_first_goal", "1.1km를").assertExists()
        textIn("growth_first_goal", "9:26").assertExists()
        textIn("growth_first_goal", "안에").assertExists()
    }

    @Test
    fun `ended hold journey shows its goal and longest continuous value in past goals`() {
        val hold =
            GrowthJourney(
                DURATION_JOURNEY,
                JourneyKind.HOLD,
                Axis.DURATION,
                Goal(Axis.DURATION, durationMs = FIXED_30),
                instant(8, 23),
                instant(9, 20),
            )
        val current = GrowthSamples.journeys.getValue(GrowthSamples.currentJourney)
        show(
            GrowthSamples.duration().copy(
                journeys = listOf(current, hold).associateBy { it.id },
                journeyBests = mapOf(DURATION_JOURNEY to GrowthJourneyBest(GrowthMetric.CONTINUOUS_TIME, 1_690_000.0)),
            ),
        )
        textIn("growth_history_row_0", "30분 러닝").assertExists()
        textIn("growth_history_row_0", "28:10").assertExists()
    }

    @Test
    fun `ended hold journey on fixed distance shows its goal and longest continuous distance in past goals`() {
        val hold =
            GrowthJourney(
                DURATION_JOURNEY,
                JourneyKind.HOLD,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                instant(8, 23),
                instant(9, 20),
            )
        val current = GrowthSamples.journeys.getValue(GrowthSamples.currentJourney)
        show(
            GrowthSamples.duration().copy(
                journeys = listOf(current, hold).associateBy { it.id },
                journeyBests = mapOf(DURATION_JOURNEY to GrowthJourneyBest(GrowthMetric.CONTINUOUS_DISTANCE, 4_820.0)),
            ),
        )
        textIn("growth_history_row_0", "5km 러닝").assertExists()
        textIn("growth_history_row_0", "4.82km").assertExists()
    }

    // ---- 지난 목표 ----

    @Test
    fun `past goals show best record phrases and hide journeys without a best`() {
        show(historyView(allBests()))
        textIn("growth_history", "지난 목표").assertExists()
        // 최근에 끝난 30분 여정이 맨 위, 기록 없는 여정은 빠지고 그 다음은 5km 여정이다.
        textIn("growth_history_row_0", "30분 동안").assertExists()
        textIn("growth_history_row_0", "4.21km").assertExists()
        textIn("growth_history_row_1", "5km를").assertExists()
        textIn("growth_history_row_1", "33:40").assertExists()
        textIn("growth_history_row_1", "에").assertExists()
        compose.onNodeWithTag("growth_history_row_2").assertDoesNotExist()
        // 지금 진행 중인 여정은 지난 목표가 아니다.
        textIn("growth_history", "4.15km", substring = true).assertDoesNotExist()
    }

    @Test
    fun `toggle shows more rows then folds`() {
        show(historyView(allBests()))
        textIn("growth_history_toggle", "더 보기").assertExists()

        compose.onNodeWithTag("growth_history_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("growth_history_row_2").assertExists()
        textIn("growth_history_row_2", "10km를").assertExists()
        textIn("growth_history_row_2", "1:11:30").assertExists()
        textIn("growth_history_toggle", "접기").assertExists()

        compose.onNodeWithTag("growth_history_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("growth_history_row_2").assertDoesNotExist()
        textIn("growth_history_toggle", "더 보기").assertExists()
    }

    @Test
    fun `two or fewer rows have no toggle`() {
        show(historyView(allBests() - oldestJourney()))
        compose.onNodeWithTag("growth_history_row_1").assertExists()
        compose.onNodeWithTag("growth_history_toggle").assertDoesNotExist()
    }

    @Test
    fun `history card is hidden when no ended journey has a best`() {
        show(historyView(emptyMap()))
        compose.onNodeWithTag("growth_history").assertDoesNotExist()
        compose.onNodeWithText("지난 목표").assertDoesNotExist()
    }

    @Test
    fun `clicking a row opens that past goal`() {
        show(historyView(allBests()))
        compose
            .onNodeWithTag("growth_history_row_0")
            .performScrollTo()
            .assertHasClickAction()
            .performClick()
        compose.onNodeWithTag("growth_history_row_1").performScrollTo().performClick()
        assertEquals(listOf(DURATION_JOURNEY, GrowthSamples.distanceJourney), opened)
    }

    // ---- 이전 목표 기록 ----

    @Test
    fun `past goal view shows header and its values and back closes it`() {
        show(GrowthSamples.past())
        compose.onNodeWithText("이전 목표 기록").assertExists()
        compose.onNodeWithText("성장세").assertDoesNotExist()
        textIn("growth_past_head", "거리 고정").assertExists()
        textIn("growth_past_head", "5km").assertExists()
        textIn("growth_past_head", "스테이지 3까지").assertExists()
        textIn("growth_compare", "시간 변화").assertExists()
        textIn("growth_compare_first", "36:10").assertExists()
        textIn("growth_compare_latest", "33:40").assertExists()
        textIn("growth_compare", "−2:30").assertExists()
        compose.onNodeWithTag("growth_chart_card").assertExists()
        compose.onNodeWithTag("growth_first_goal").assertDoesNotExist()
        compose.onNodeWithTag("growth_history").assertDoesNotExist()
        compose.onNodeWithTag("growth_totals").assertDoesNotExist()
        compose.onNodeWithTag("growth_body_pace").assertDoesNotExist()

        compose.onNodeWithContentDescription("뒤로").assertHasClickAction().performClick()
        assertEquals(1, closes)
        assertEquals(0, backs)
    }

    @Test
    fun `past goal without records shows empty note and no chart`() {
        val state = GrowthSamples.past()
        val past = state.past!!
        val empty = past.view!!.let { view -> view.copy(series = view.series.map { it.copy(points = emptyList()) }) }
        show(state.copy(past = past.copy(view = empty)))
        textIn("growth_compare", "이 목표로 남긴 기록이 없어요").assertExists()
        compose.onNodeWithTag("growth_chart_card").assertDoesNotExist()
        compose.onNodeWithTag("growth_first_goal").assertDoesNotExist()
    }

    @Test
    fun `past goal loading keeps the header`() {
        val loaded = GrowthSamples.past()
        val loading: GrowthPastState = loaded.past!!.copy(view = null)
        show(loaded.copy(past = loading))
        compose.onNodeWithTag("growth_past_head").assertExists()
        compose.onNodeWithText("성장세를 불러오고 있어요").assertExists()
    }

    @Test
    fun `past goal failure retries`() {
        val loaded = GrowthSamples.past()
        show(loaded.copy(past = loaded.past!!.copy(view = null, failed = true)))
        compose.onNodeWithTag("growth_past_head").assertExists()
        compose.onNodeWithText("다시 시도").performClick()
        assertEquals(1, retries)
    }

    // ---- 표본 ----

    private fun SemanticsNodeInteraction.plotBounds(): Rect = fetchSemanticsNode().config[ChartSemantics.PlotBounds]

    /** 지금 여정이 버티기인 성장세. 점은 쉬지 않고 이어 달린 값만 있다. */
    private fun holdView(
        axis: Axis,
        metric: GrowthMetric,
        values: List<Double>,
    ): GrowthView {
        val key = SeriesKey(axis, metric, null, null)
        val points =
            values.mapIndexed { index, value ->
                GrowthSamples.point(key, index, LocalDate.of(2026, 10, 1 + index * 7), value)
            }
        val goal = if (axis == Axis.DURATION) Goal(axis, durationMs = FIXED_30) else Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
        val journeyAxis = if (axis == Axis.DURATION) Axis.DURATION else Axis.DISTANCE
        val journey = GrowthJourney(GrowthSamples.currentJourney, JourneyKind.HOLD, journeyAxis, goal, instant(9, 20), null)
        return GrowthView(
            axis = axis,
            targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
            availableAxes = listOf(axis),
            availableTargetDistancesMeters = emptyList(),
            series = if (points.isEmpty()) emptyList() else listOf(GrowthSeries(key, points, true)),
            ladderHistory = emptyList(),
            journeys = mapOf(journey.id to journey),
        )
    }

    /** 시간 고정 30분 기록 10개. 10월 1일부터 하루씩, 3.0km부터 0.1km씩 는다. */
    private fun tenPoints(): GrowthView {
        val key = SeriesKey(Axis.DURATION, GrowthMetric.FIXED_TIME_DISTANCE, null, null, FIXED_30)
        val points =
            (0 until 10).map { index ->
                GrowthSamples.point(key, index, LocalDate.of(2026, 10, index + 1), 3_000.0 + index * 100.0)
            }
        return GrowthSamples.duration().copy(series = listOf(GrowthSeries(key, points, true)))
    }

    /** [view] 계열 맨 앞에 9월 30일 기록 하나를 더한다. */
    private fun withOlderPoint(view: GrowthView): GrowthView =
        view.copy(
            series =
                view.series.map { line ->
                    val older = GrowthSamples.point(line.key, 50, LocalDate.of(2026, 9, 30), 2_900.0)
                    line.copy(points = listOf(older) + line.points)
                },
        )

    /**
     * 끝난 여정 넷: 30분(9/20 끝), 5km(8/23 끝), 기록 없는 5km(7/12 끝), 10km(6/1 끝). 지금 여정은 끝나지 않았다.
     * [bests]가 없는 여정은 지난 목표에서 빠진다.
     */
    private fun historyView(bests: Map<Id, GrowthJourneyBest>): GrowthView {
        val current = GrowthSamples.journeys.getValue(GrowthSamples.currentJourney)
        val thirty =
            GrowthJourney(
                DURATION_JOURNEY,
                JourneyKind.EXTEND,
                Axis.DURATION,
                Goal(Axis.DURATION, durationMs = FIXED_30),
                instant(8, 23),
                instant(9, 20),
            )
        val five =
            GrowthJourney(
                GrowthSamples.distanceJourney,
                JourneyKind.HOLD,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                instant(7, 12),
                instant(8, 23),
            )
        val noBest =
            GrowthJourney(
                GrowthSamples.olderJourney,
                JourneyKind.HOLD,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                instant(6, 1),
                instant(7, 12),
            )
        val ten =
            GrowthJourney(
                oldestJourney(),
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                instant(5, 1),
                instant(6, 1),
            )
        val journeys = listOf(current, ten, noBest, thirty, five).associateBy { it.id }
        return GrowthSamples.duration().copy(journeys = journeys, journeyBests = bests)
    }

    private fun allBests(): Map<Id, GrowthJourneyBest> =
        mapOf(
            DURATION_JOURNEY to GrowthJourneyBest(GrowthMetric.FIXED_TIME_DISTANCE, 4_210.0),
            GrowthSamples.distanceJourney to GrowthJourneyBest(GrowthMetric.RECORD_ACTUAL, 2_020_000.0),
            oldestJourney() to GrowthJourneyBest(GrowthMetric.RECORD_ACTUAL, 4_290_000.0),
        )

    private fun oldestJourney(): Id = GrowthSamples.oldestJourney

    private fun instant(
        month: Int,
        day: Int,
    ): Instant =
        LocalDate
            .of(2026, month, day)
            .atTime(12, 0)
            .atZone(ZoneId.of("Asia/Seoul"))
            .toInstant()

    /** 성장 곡선이 [index]번째 점을 찍는 자리. 화면의 x 여유(0.45칸)와 y 여유(값 폭의 20%)를 그대로 따른다. */
    private fun pointOffset(
        bounds: Rect,
        index: Int,
        values: List<Double>,
    ): Offset {
        val xMin = -X_PADDING
        val xMax = values.size - 1 + X_PADDING
        val low = values.min()
        val high = values.max()
        val span = high - low
        val pad = if (span > 0) span * Y_PADDING else max(abs(high) * Y_PADDING_SINGLE, 1.0)
        val yMin = low - pad
        val yMax = high + pad
        val x = bounds.left + ((index - xMin) / (xMax - xMin) * bounds.width).toFloat()
        val y = bounds.bottom - ((values[index] - yMin) / (yMax - yMin) * bounds.height).toFloat()
        return Offset(x, y)
    }

    private companion object {
        const val FIXED_30 = 1_800_000L
        const val X_PADDING = 0.45
        const val Y_PADDING = 0.2
        const val Y_PADDING_SINGLE = 0.05
        val DURATION_JOURNEY: Id = GrowthSamples.id(5)
    }
}
