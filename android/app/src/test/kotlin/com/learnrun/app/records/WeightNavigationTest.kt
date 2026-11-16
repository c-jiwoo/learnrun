package com.learnrun.app.records

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.learnrun.core.designsystem.component.LearnRunNumberWheelTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.records.DailyWeight
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeeklyWeightComparison
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightPaceNoticeCandidate
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.core.domain.records.WeightTrend
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeightNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun `weight route reaches real weight form and account change clears it with missing port fallback`() {
        var account by mutableStateOf(Id(UUID.randomUUID()))
        val day = LocalDate.of(2026, 10, 23)
        val clock =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-10-23T12:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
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
                830.0,
                0,
                false,
            )
        val records =
            Proxy.newProxyInstance(
                RecordsReadRepository::class.java.classLoader,
                arrayOf(RecordsReadRepository::class.java),
            ) { proxy, method, args ->
                when (method.name.substringBefore('-')) {
                    "equals" -> {
                        proxy === args!![0]
                    }

                    "hashCode" -> {
                        System.identityHashCode(proxy)
                    }

                    "toString" -> {
                        "WeightRecords"
                    }

                    "pagedList" -> {
                        flowOf(PagingData.empty<RecordListItem>())
                    }

                    "observeWeeklySummary" -> {
                        flowOf(summary)
                    }

                    "observeWeightTrend" -> {
                        flowOf(
                            WeightTrend(
                                emptyList(),
                                WeeklyWeightComparison(null, null, null, WeightComparisonState.INSUFFICIENT),
                                false,
                                true,
                            ),
                        )
                    }

                    else -> {
                        error(method.name)
                    }
                }
            } as RecordsReadRepository
        val weekly =
            Proxy.newProxyInstance(
                WeeklyRunGuideRepository::class.java.classLoader,
                arrayOf(WeeklyRunGuideRepository::class.java),
            ) { proxy, method, args ->
                when (method.name.substringBefore('-')) {
                    "equals" -> proxy === args!![0]
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "WeightWeeklyGuide"
                    "observeWeeklyGuide" -> flowOf<WeeklyRunGuide?>(null)
                    else -> error(method.name)
                }
            } as WeeklyRunGuideRepository
        val inputs = mutableListOf<ManualWeightInput>()
        var writer by mutableStateOf<WeightRecordRepository?>(
            object : WeightRecordRepository {
                override fun observeAll() = flowOf(emptyList<WeightRecord>())

                override fun observeDaily(range: LocalDateRange) = flowOf(emptyList<DailyWeight>())

                override fun observeLatest() = flowOf<WeightRecord?>(null)

                override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>) =
                    DomainResult.Success(HcImportResult(0, 0, 0))

                override suspend fun addManual(
                    input: ManualWeightInput,
                    entryPoint: WeightEntryPoint,
                ): DomainResult<WeightRecord> {
                    assertEquals(WeightEntryPoint.RECORDS, entryPoint)
                    inputs += input
                    return DomainResult.Success(
                        WeightRecord(
                            Id(UUID.randomUUID()),
                            account,
                            input.measuredAt,
                            input.zoneId,
                            day,
                            input.weightKg,
                            WeightRecordSource.MANUAL,
                            entryPoint,
                            null,
                            clock.now(),
                            null,
                            null,
                            null,
                            SyncState.PENDING,
                        ),
                    )
                }
            },
        )
        val notices =
            object : WeightPaceNoticeRepository {
                override suspend fun prepareNotice() = DomainResult.Success<WeightPaceNoticeCandidate?>(null)

                override suspend fun markShown(candidate: WeightPaceNoticeCandidate) = DomainResult.Success(Unit)
            }
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(
                    navController = nav,
                    stageAccountId = account,
                    preRunClock = clock,
                    records = records,
                    recordsWeekly = weekly,
                    weightRecords = writer,
                    weightNotices = notices,
                )
            }
        }
        compose.runOnIdle { nav.navigate(RecordsDestinations.LIST) }
        // 칼로리·체중 바로가기는 기록 탭에서 뺐다. 화면과 경로는 남아 있으므로 경로로 바로 연다.
        compose.onNodeWithTag("records_home").performScrollToNode(hasTestTag("records_open_growth"))
        compose.onNodeWithTag("records_weight_entry").assertDoesNotExist()
        compose.runOnIdle { nav.navigate(RecordsDestinations.WEIGHT) }
        compose.runOnIdle { assertEquals(RecordsDestinations.WEIGHT, nav.currentDestination?.route) }
        compose.onNodeWithText("830 kcal · 추정").assertIsDisplayed()
        compose.onNodeWithTag("weight_toggle").performClick()
        compose.onNodeWithText("체중 입력").performScrollTo().performClick()
        // 체중은 휠로만 고른다(019 FR-004). 값이 없으면 휠이 65.0kg에서 시작한다.
        compose.onNodeWithTag("weight_kg").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.CONFIRM).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(65.0, inputs.single().weightKg, 0.0) }
        compose.onNodeWithText("체중 입력").performScrollTo().performClick()
        compose.runOnIdle { account = Id(UUID.randomUUID()) }
        compose.onNodeWithTag("weight_kg").assertDoesNotExist()
        compose.onNodeWithText("체중 추이 펼치기").assertIsDisplayed()
        compose.runOnIdle { writer = null }
        compose.onNodeWithText("칼로리·체중 기록을 연결하지 못했어요. 다시 로그인한 뒤 확인해 주세요").assertIsDisplayed()
    }
}
