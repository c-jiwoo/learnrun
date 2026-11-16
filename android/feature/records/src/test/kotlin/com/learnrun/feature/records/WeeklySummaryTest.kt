package com.learnrun.feature.records

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.DailyDistance
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.SplitPaceAverage
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsListScreen
import com.learnrun.feature.records.list.RecordsListState
import com.learnrun.feature.records.summary.SummaryState
import com.learnrun.feature.records.summary.WeeklySummarySection
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklySummaryTest {
    @get:Rule val compose = createComposeRule()
    private val week = LocalDate.of(2026, 10, 19)

    @Test
    fun summaryKeepsSavedRecordRowAndDetailNavigationReachable() {
        val detail = detailOf(fixture())
        val repository = UiRecordsRepository(detail)
        var opened: Id? = null
        compose.setContent {
            LearnRunTheme {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY, currentStageNumber = 8)),
                    repository.pages.collectAsLazyPagingItems(),
                    { opened = it },
                    SummaryState(summary()),
                )
            }
        }
        compose.onNodeWithText("3.00 km").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("record_${detail.runId}"))
        compose.onNodeWithTag("record_${detail.runId}").performClick()
        assertEquals(detail.runId, opened)
    }

    @Test
    fun noRunsAtAllHidesSummaryCardsAndKeepsOneEmptyLine() {
        val pages = MutableStateFlow(PagingData.empty<RecordListItem>())
        compose.setContent {
            LearnRunTheme {
                RecordsListScreen(
                    RecordsListState(RecordsEntry(StageReadiness.READY, currentStageNumber = 1)),
                    pages.collectAsLazyPagingItems(),
                    {},
                    SummaryState(summary().copy(runCount = 0, splitPaces = emptyList())),
                )
            }
        }
        compose.onNodeWithText("아직 러닝 기록이 없어요").assertExists()
        compose.onNodeWithTag("records_seven_day_card").assertDoesNotExist()
        compose.onNodeWithText("최근 7일 기록이 없어요").assertDoesNotExist()
        compose.onNodeWithText("완성된 1km 구간 기록이 없어요").assertDoesNotExist()
        compose.onNodeWithText("나의 기록").assertDoesNotExist()
    }

    private fun summary() =
        WeeklySummary(
            LocalDateRange(week.minusDays(2), week.plusDays(4)),
            2,
            3_000.0,
            1_380_000.0,
            460.0,
            173.333333,
            1_800_000,
            listOf(SplitPaceAverage(0, 360.0, 2), SplitPaceAverage(1, 480.0, 1)),
            week,
            (0L..6L).map { DailyDistance(week.plusDays(it), if (it in listOf(0L, 2L, 4L)) 2_000.0 else 0.0) },
            4,
            3,
            0.0,
            0,
            false,
        )

    @Test
    fun valuesAndChartsShowWithoutWeekCard() {
        compose.setContent {
            LearnRunTheme {
                WeeklySummarySection(
                    SummaryState(summary()),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        listOf("3.00 km", "23:00", "7:40/km", "173.3 SPM").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        compose
            .onNodeWithContentDescription("1km 구간별 평균 페이스. 1km: 6:00/km. 2km: 8:00/km")
            .performScrollTo()
            .assertIsDisplayed()
        // 이번 주 카드는 지웠다(DEC-011-13). 완료 수는 맨 위 보상 칸에서 보인다.
        compose.onNodeWithText("이번 주").assertDoesNotExist()
        compose.onNodeWithText("4/3회 완료").assertDoesNotExist()
        compose.onNodeWithText("현재 스테이지 8").assertDoesNotExist()
    }

    @Test
    fun noRecentRecordsHasEmptyMessageAndNoAverageZeros() {
        compose.setContent {
            LearnRunTheme {
                WeeklySummarySection(
                    SummaryState(summary().copy(runCount = 0, splitPaces = emptyList())),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        compose.onNodeWithText("최근 7일 기록이 없어요").assertIsDisplayed()
        compose.onNodeWithText("0회 달림").assertDoesNotExist()
        compose.onNodeWithText("1회 평균 거리").assertDoesNotExist()
        compose.onNodeWithText("완성된 1km 구간 기록이 없어요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun missingMeasurementsStayMissingWithoutStartGuide() {
        compose.setContent {
            LearnRunTheme {
                WeeklySummarySection(
                    SummaryState(
                        summary().copy(
                            avgDistanceMeters = null,
                            avgMovingMs = null,
                            aggregatePaceSecPerKm = null,
                            weightedCadenceSpm = null,
                            weeklyCompleted = null,
                            weeklyTarget = null,
                        ),
                    ),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
        assertEquals(4, compose.onAllNodesWithText("-").fetchSemanticsNodes().size)
        compose.onNodeWithText("4/3회 완료").assertDoesNotExist()
        compose.onNodeWithText("첫 측정 시작").assertDoesNotExist()
    }
}
