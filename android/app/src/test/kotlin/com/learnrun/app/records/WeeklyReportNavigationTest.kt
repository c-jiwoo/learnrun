package com.learnrun.app.records

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.paging.PagingData
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.records.FakeWeeklyReportRepository
import com.learnrun.core.fixtures.records.WeeklyReportScenario
import com.learnrun.core.fixtures.records.WeeklyReportScenarios
import com.learnrun.feature.records.navigation.RecordsDestinations
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 018 T057: 기록 메인의 "주간 리포트" 줄에서 목록 → 상세 → 카드로 기록 상세까지 간다. 상세에 들어가면 읽음이 남는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyReportNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val best = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b1"))
    private val worst = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b2"))

    @Test fun `records entry opens weekly list detail and the picked run detail`() {
        val week = WeeklyReportScenarios.WEEK
        val reports = FakeWeeklyReportRepository(listOf(WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst)))
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    stageAccountId = Id(UUID.randomUUID()),
                    preRunClock = clock,
                    records = records(),
                    recordsWeekly = guides(),
                    weeklyReports = reports,
                )
            }
        }
        compose.runOnIdle { nav.navigate(RecordsDestinations.LIST) }

        // 주간 리포트 진입은 기록 탭 안 바로가기 카드라 목록을 내려 찾는다. 하단 메뉴 아일랜드에 가리지 않게 클릭 동작을 보낸다.
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_weekly_entry"))
        compose.onNodeWithTag("records_weekly_entry").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle { assertEquals(RecordsDestinations.WEEKLY, nav.currentDestination?.route) }
        compose.onNodeWithText("새 리포트").assertIsDisplayed()
        compose.onNodeWithText("10월 19일 ~ 10월 25일").performClick()

        compose.runOnIdle {
            assertEquals(RecordsDestinations.WEEKLY_DETAIL, nav.currentDestination?.route)
            assertTrue(reports.isRead(week))
        }
        compose.onNodeWithText("주간 목표 3/3 달성").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("아쉬웠던 러닝").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(RecordsDestinations.DETAIL, nav.currentDestination?.route)
            assertEquals(worst.toString(), nav.currentBackStackEntry?.arguments?.getString(RecordsDestinations.RUN_ID))
        }
    }

    @Test fun `entry is hidden without a weekly report repository`() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    stageAccountId = Id(UUID.randomUUID()),
                    preRunClock = clock,
                    records = records(),
                    recordsWeekly = guides(),
                )
            }
        }
        compose.runOnIdle { nav.navigate(RecordsDestinations.LIST) }

        compose.onNodeWithTag("records_weekly_entry").assertDoesNotExist()
    }

    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.parse("2026-10-26T00:10:00Z")

            override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
        }

    private fun records(): RecordsReadRepository {
        val day = LocalDate.of(2026, 10, 26)
        val summary =
            WeeklySummary(
                LocalDateRange(day.minusDays(6), day),
                0,
                null,
                null,
                null,
                null,
                0,
                emptyList(),
                day.minusDays(4),
                emptyList(),
                null,
                null,
                0.0,
                0,
                false,
            )
        return Proxy.newProxyInstance(
            RecordsReadRepository::class.java.classLoader,
            arrayOf(RecordsReadRepository::class.java),
        ) { proxy, method, args ->
            when (method.name.substringBefore('-')) {
                "equals" -> proxy === args!![0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "WeeklyReportRecords"
                "pagedList" -> flowOf(PagingData.empty<RecordListItem>())
                "observeWeeklySummary" -> flowOf(summary)
                else -> error(method.name)
            }
        } as RecordsReadRepository
    }

    private fun guides(): WeeklyRunGuideRepository =
        Proxy.newProxyInstance(
            WeeklyRunGuideRepository::class.java.classLoader,
            arrayOf(WeeklyRunGuideRepository::class.java),
        ) { proxy, method, args ->
            when (method.name.substringBefore('-')) {
                "equals" -> proxy === args!![0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "WeeklyReportGuides"
                "observeWeeklyGuide" -> flowOf<WeeklyRunGuide?>(null)
                else -> error(method.name)
            }
        } as WeeklyRunGuideRepository
}
