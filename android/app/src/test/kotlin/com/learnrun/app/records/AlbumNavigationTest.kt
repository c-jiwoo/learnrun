package com.learnrun.app.records

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.report.card.RecordCardRepository
import com.learnrun.feature.records.navigation.RecordsDestinations
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AlbumNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun `real album destination opens each detail and clears sheet on account change`() {
        val month = YearMonth.of(2026, 10)
        val first = Id(UUID.randomUUID())
        val second = Id(UUID.randomUUID())
        var owner by mutableStateOf(Id(UUID.randomUUID()))
        val cell = AlbumDayCell(month, month.atDay(23), listOf(first, second), AlbumCardKind.NONE, true)
        val records =
            Proxy.newProxyInstance(
                RecordsReadRepository::class.java.classLoader,
                arrayOf(RecordsReadRepository::class.java),
            ) { proxy, method, args ->
                when (method.name.substringBefore('-')) {
                    "equals" -> proxy === args!![0]
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "AlbumRecords"
                    "observeAlbumMonth" -> flowOf(AlbumMonth(args!![0] as YearMonth, listOf(cell)))
                    "observeDetail" -> flowOf(null)
                    else -> error("Unexpected ${method.name}")
                }
            } as RecordsReadRepository
        val cards =
            Proxy.newProxyInstance(
                RecordCardRepository::class.java.classLoader,
                arrayOf(RecordCardRepository::class.java),
            ) { proxy, method, args ->
                when (method.name.substringBefore('-')) {
                    "equals" -> proxy === args!![0]
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "AlbumCards"
                    "observe" -> flowOf(emptyList<com.learnrun.core.domain.report.card.RecordCard>())
                    else -> error("Unexpected ${method.name}")
                }
            } as RecordCardRepository
        val seenIds = mutableListOf<Id>()
        val seen =
            object : ResultSeenRepository {
                override suspend fun markSeen(
                    runId: Id,
                    origin: ViewOrigin,
                ): DomainResult<Unit> {
                    seenIds += runId
                    return DomainResult.Success(Unit)
                }

                override fun observeNewResultIds() = flowOf(emptySet<Id>())
            }
        val clock =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-10-23T12:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    records = records,
                    albumCards = cards,
                    resultSeen = seen,
                    stageAccountId = owner,
                    preRunClock = clock,
                )
            }
        }
        compose.runOnIdle { nav.navigate(RecordsDestinations.album(month)) }
        compose.onNodeWithTag("album_day_2026-10-23").performClick()
        // 하루 시트 A안: 러닝 줄을 누르면 그 러닝 상세로 가고, 다음 키로 다음 러닝 줄로 바꾼다.
        compose.onNodeWithTag("album_run_row").performClick()
        compose.runOnIdle { assertEquals(first.toString(), nav.currentBackStackEntry?.arguments?.getString("runId")) }
        compose.runOnIdle { nav.popBackStack() }
        compose.onNodeWithContentDescription("다음 러닝").performClick()
        compose.onNodeWithTag("album_run_row").performClick()
        compose.runOnIdle { assertEquals(second.toString(), nav.currentBackStackEntry?.arguments?.getString("runId")) }
        compose.runOnIdle {
            nav.popBackStack()
            owner = Id(UUID.randomUUID())
        }
        compose.onNodeWithText("러닝 앨범").assertIsDisplayed()
        compose.onNodeWithTag("album_run_row").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(first, second), seenIds) }
    }
}
