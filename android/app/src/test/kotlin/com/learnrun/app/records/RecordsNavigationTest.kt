package com.learnrun.app.records

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.paging.PagingData
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeightTrend
import com.learnrun.core.fixtures.records.FakeRecordsWeeklyGuideRepository
import com.learnrun.feature.records.navigation.RecordsDestinations
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecordsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `growth route resets account data and back returns to records list`() {
        val account = mutableStateOf(0)
        val ids = listOf(Id(UUID.randomUUID()), Id(UUID.randomUUID()))
        val repositories = listOf(GrowthNavigationRepository(Axis.DISTANCE), GrowthNavigationRepository(Axis.DURATION))
        val weekly = ids.map { FakeRecordsWeeklyGuideRepository(it) }
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    stageAccountId = ids[account.value],
                    records = repositories[account.value],
                    recordsWeekly = weekly[account.value],
                )
            }
        }
        compose.runOnIdle {
            nav.navigate(RecordsDestinations.LIST)
        }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_open_growth"))
        // 목록 끝에 걸치면 하단 메뉴 아일랜드에 가려지므로 좌표 대신 클릭 동작을 보낸다.
        compose.onNodeWithTag("records_open_growth").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("records_growth").assertIsDisplayed()
        compose.onNodeWithText("이전 축 · 달리는 거리").assertIsDisplayed()
        compose.runOnIdle { account.value = 1 }
        compose.waitForIdle()
        compose.waitUntil { repositories[0].views.subscriptionCount.value == 0 && repositories[1].views.subscriptionCount.value > 0 }
        compose.onNodeWithText("시간 고정").assertIsDisplayed()
        compose.onNodeWithText("이전 축 · 달리는 거리").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(null to null), repositories[1].queries) }
        compose.onNodeWithText("뒤로").performClick()
        compose.runOnIdle { assertEquals(RecordsDestinations.LIST, nav.currentDestination?.route) }
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_open_growth"))
        compose.onNodeWithTag("records_open_growth").assertExists()
    }
}

private class GrowthNavigationRepository(
    axis: Axis,
) : RecordsReadRepository {
    val views = MutableStateFlow(GrowthView(axis, null, listOf(axis), emptyList(), emptyList(), emptyList()))
    val queries = mutableListOf<Pair<Axis?, Double?>>()

    override fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
        fixedDurationMs: Long?,
    ): Flow<GrowthView> {
        queries += axis to targetDistanceMeters
        return views
    }

    override fun pagedList(): Flow<PagingData<RecordListItem>> = flowOf(PagingData.empty())

    override fun observeDetail(runId: Id): Flow<RecordDetail?> = flowOf(null)

    override fun observeWeeklySummary(): Flow<WeeklySummary> =
        flowOf(
            WeeklySummary(
                window = LocalDateRange(LocalDate.of(2026, 10, 17), LocalDate.of(2026, 10, 23)),
                runCount = 0,
                avgDistanceMeters = null,
                avgMovingMs = null,
                aggregatePaceSecPerKm = null,
                weightedCadenceSpm = null,
                cadenceValidMs = 0,
                splitPaces = emptyList(),
                weekStart = LocalDate.of(2026, 10, 19),
                dailyDistances = emptyList(),
                weeklyCompleted = null,
                weeklyTarget = null,
                weeklyCaloriesKcal = 0.0,
                caloriesMissingCount = 0,
                defaultWeightUsed = false,
            ),
        )

    override fun observeAlbumMonths(): Flow<List<YearMonth>> = error("album not used")

    override fun observeAlbumPage(
        month: YearMonth,
        page: Int,
    ): Flow<AlbumPage> = error("album not used")

    override fun observeWeightTrend(): Flow<WeightTrend> = error("weight not used")
}
