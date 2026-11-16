package com.learnrun.feature.records

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.GrowthJourneyBest
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.feature.records.growth.GrowthSamples
import com.learnrun.feature.records.growth.GrowthScreen
import com.learnrun.feature.records.growth.GrowthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GrowthScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun totalsCardComesFirstThenCompareAndChart() {
        compose.setContent {
            LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.duration()), {}) }
        }

        // 누적 기록이 맨 위, 그 아래 변화 카드(시간 고정은 "거리 변화"), 성장 곡선 순이다.
        compose.onNodeWithTag("growth_totals").assertIsDisplayed()
        val totals = compose.onNodeWithTag("growth_totals").getUnclippedBoundsInRoot().top
        val compare = compose.onNodeWithTag("growth_compare").getUnclippedBoundsInRoot().top
        val chart = compose.onNodeWithTag("growth_chart_card").getUnclippedBoundsInRoot().top
        assertTrue("누적 기록이 변화 카드보다 위", totals < compare)
        assertTrue("변화 카드가 성장 곡선보다 위", compare < chart)
        compose.onNodeWithText("누적 기록").assertIsDisplayed()
        compose.onNodeWithText("거리 변화").assertIsDisplayed()
    }

    @Test
    fun historyToggleShowsOlderRowAndRowOpensPastGoalInSameScreen() {
        var state by mutableStateOf(GrowthState(withBests(GrowthSamples.duration())))
        var opened: Id? = null
        var closed = false
        compose.setContent {
            LearnRunTheme {
                GrowthScreen(
                    state = state,
                    onBack = {},
                    onOpenPastGoal = { opened = it },
                    onClosePastGoal = { closed = true },
                )
            }
        }

        // 끝난 여정 3개 중 최근 2개만 보이고, 펼치기 버튼으로 나머지를 연다.
        compose.onNodeWithTag("growth_history_row_1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("growth_history_row_2").assertDoesNotExist()
        compose
            .onNodeWithTag("growth_history_toggle")
            .performScrollTo()
            .assert(hasText("더 보기"))
            .performClick()
        compose.onNodeWithTag("growth_history_toggle").assert(hasText("접기"))

        // 가장 오래 전에 끝난 줄(6/1 ~ 7/12, 10km)을 누르면 그 여정 id를 넘긴다.
        compose.onNodeWithTag("growth_history_row_2").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(GrowthSamples.oldestJourney, opened) }

        // 이전 목표 기록은 같은 화면에서 보이고, 위쪽 뒤로 가기는 성장세로 돌아오게 한다.
        state = GrowthSamples.past()
        compose.onNodeWithText("이전 목표 기록").assertIsDisplayed()
        compose.onNodeWithTag("growth_past_head").assertIsDisplayed()
        compose.onNodeWithTag("growth_history").assertDoesNotExist()
        compose.onNodeWithTag("growth_chart").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("뒤로").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test
    fun historyWithTwoRowsHasNoToggleAndSkipsJourneyWithoutBest() {
        val view = withBests(GrowthSamples.duration())
        compose.setContent {
            LearnRunTheme { GrowthScreen(GrowthState(view.copy(journeyBests = view.journeyBests - GrowthSamples.olderJourney)), {}) }
        }

        // 최고 기록이 없는 여정은 빠져 2줄만 남고, 2줄 이하면 펼치기 버튼이 없다.
        compose.onNodeWithTag("growth_history_row_1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("growth_history_row_2").assertDoesNotExist()
        compose.onNodeWithTag("growth_history_toggle").assertDoesNotExist()
    }

    @Test
    fun recordWithoutFinishShowsPreviewInsteadOfChart() {
        compose.setContent {
            LearnRunTheme { GrowthScreen(GrowthState(GrowthSamples.beforeFinish()), {}) }
        }

        // 예상 기록만 있으면 그래프 선을 그리지 않고 흐린 예시와 완주 안내만 둔다.
        compose.onNodeWithTag("growth_chart").assertDoesNotExist()
        compose.onNodeWithTag("growth_chart_preview").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("첫 완주를 기다리고 있어요").assertExists()
        compose.onNodeWithTag("growth_first_goal").performScrollTo().assertIsDisplayed()
    }

    private fun withBests(view: GrowthView): GrowthView =
        view.copy(
            journeyBests =
                mapOf(
                    GrowthSamples.distanceJourney to GrowthJourneyBest(GrowthMetric.DISTANCE, 5_000.0),
                    GrowthSamples.olderJourney to GrowthJourneyBest(GrowthMetric.DISTANCE, 5_000.0),
                    GrowthSamples.oldestJourney to GrowthJourneyBest(GrowthMetric.DISTANCE, 10_000.0),
                ),
        )
}
