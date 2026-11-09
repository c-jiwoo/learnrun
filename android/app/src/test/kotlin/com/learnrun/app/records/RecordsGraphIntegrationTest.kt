package com.learnrun.app.records

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.paging.PagingData
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.data.records.RecordDetailAssembler
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeightTrend
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.navigation.RecordsDestinations
import com.learnrun.feature.report.navigation.ReportRoutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecordsGraphIntegrationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `record detail opens report metrics for the same run and back returns to that detail`() {
        val run =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .last { it.kind.isStageRun }
        val detail = RecordDetailAssembler().assemble(run, null, null, FeedbackView.Waiting, null)
        val queried = mutableListOf<Id>()
        val records =
            object : RecordsReadRepository {
                override fun observeDetail(runId: Id): Flow<RecordDetail?> {
                    queried += runId
                    return flowOf(detail)
                }

                override fun pagedList(): Flow<PagingData<RecordListItem>> = error("List is not opened")

                override fun observeWeeklySummary(): Flow<WeeklySummary> = error("Summary is not opened")

                override fun observeGrowth(
                    axis: Axis?,
                    targetDistanceMeters: Double?,
                    fixedDurationMs: Long?,
                ): Flow<GrowthView> = error("Growth is not opened")

                override fun observeAlbumMonths(): Flow<List<YearMonth>> = error("Album is not opened")

                override fun observeAlbumPage(
                    month: YearMonth,
                    page: Int,
                ): Flow<AlbumPage> = error("Album is not opened")

                override fun observeWeightTrend(): Flow<WeightTrend> = error("Weight is not opened")
            }
        val seen = mutableListOf<Pair<Id, ViewOrigin>>()
        val resultSeen =
            object : ResultSeenRepository {
                override suspend fun markSeen(
                    runId: Id,
                    origin: ViewOrigin,
                ): DomainResult<Unit> {
                    seen += runId to origin
                    return DomainResult.Success(Unit)
                }

                override fun observeNewResultIds(): Flow<Set<Id>> = flowOf(emptySet())
            }
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    stageAccountId = run.userId,
                    records = records,
                    resultSeen = resultSeen,
                    metricsScreen = { runId, _ -> Text("Report metrics: $runId") },
                )
            }
        }
        compose.runOnIdle { nav.navigate(RecordsDestinations.detail(run.id.toString())) }
        compose.onNodeWithTag("record_open_graph").performScrollTo().performClick()
        compose.onNodeWithText("Report metrics: ${run.id}").assertIsDisplayed()
        compose.runOnIdle { assertEquals(ReportRoutes.METRICS, nav.currentDestination?.route) }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithTag("record_detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(RecordsDestinations.DETAIL, nav.currentDestination?.route)
            assertEquals(run.id.toString(), nav.currentBackStackEntry?.arguments?.getString(RecordsDestinations.RUN_ID))
            assertEquals(listOf(run.id), queried.distinct())
            assertEquals(listOf(run.id to ViewOrigin.RECORD_DETAIL), seen.distinct())
        }
    }
}
