package com.learnrun.feature.records

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.chart.ChartSemantics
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
import com.learnrun.feature.records.weight.WeightRoute
import com.learnrun.feature.records.weight.WeightViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WeightScreenTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val day = LocalDate.of(2026, 10, 23)
    private val id = Id(UUID.randomUUID())
    private var writes = 0
    private var consumed = false
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.parse("2026-10-23T12:00:00Z")

            override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
        }
    private val comparison = WeeklyWeightComparison(70.5, 72.0, 1.5, WeightComparisonState.TOO_FAST)
    private val trend =
        MutableStateFlow(
            WeightTrend(
                listOf(
                    DailyWeight(day.minusDays(1), 71.0, WeightRecordSource.HEALTH_CONNECT, id),
                    DailyWeight(day, 70.5, WeightRecordSource.MANUAL, id),
                ),
                comparison,
                false,
                false,
            ),
        )
    private val summary =
        WeeklySummary(
            LocalDateRange(day.minusDays(6), day),
            3,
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
            1,
            true,
        )
    private val records =
        Proxy.newProxyInstance(RecordsReadRepository::class.java.classLoader, arrayOf(RecordsReadRepository::class.java)) { _, method, _ ->
            when (method.name.substringBefore('-')) {
                "observeWeeklySummary" -> flowOf(summary)
                "observeWeightTrend" -> trend
                else -> error(method.name)
            }
        } as RecordsReadRepository
    private val writer =
        object : WeightRecordRepository {
            override fun observeAll() = flowOf(emptyList<WeightRecord>())

            override fun observeDaily(range: LocalDateRange) = flowOf(emptyList<DailyWeight>())

            override fun observeLatest() = flowOf<WeightRecord?>(null)

            override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>) = DomainResult.Success(HcImportResult(0, 0, 0))

            override suspend fun addManual(
                input: ManualWeightInput,
                entryPoint: WeightEntryPoint,
            ): DomainResult<WeightRecord> {
                assertEquals(WeightEntryPoint.RECORDS, entryPoint)
                assertEquals(70.2, input.weightKg, 0.0)
                writes++
                return DomainResult.Success(
                    WeightRecord(
                        id,
                        id,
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
        }
    private val notices =
        object : WeightPaceNoticeRepository {
            override suspend fun prepareNotice(): DomainResult<WeightPaceNoticeCandidate?> {
                val result = comparison.takeUnless { consumed }
                return DomainResult.Success(
                    result?.let { WeightPaceNoticeCandidate(id, day.minusDays(4), it) },
                )
            }

            override suspend fun markShown(candidate: WeightPaceNoticeCandidate): DomainResult<Unit> {
                consumed = true
                trend.value = trend.value.copy(noticeAlreadyShown = true)
                return DomainResult.Success(Unit)
            }
        }

    @After fun cleanup() {
        compose.runOnIdle { store.clear() }
    }

    private fun open() {
        val model = WeightViewModel(records, writer, notices, clock)
        store.put("weight", model)
        compose.setContent { LearnRunTheme { WeightRoute(model, {}) } }
    }

    @Test fun weightToggleMixedAndSameWeekNoticeOnce() {
        open()
        compose.onNodeWithText("830 kcal · 추정").assertIsDisplayed()
        compose.onNodeWithText("칼로리가 없는 기록 1개 제외").assertIsDisplayed()
        compose.onNodeWithText("기본 체중 65kg으로 추정한 기록이 포함돼요").assertIsDisplayed()
        compose.onNodeWithTag("weight_chart").assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, consumed) }
        compose.onNodeWithTag("weight_toggle").performClick()
        compose.onNodeWithText("너무 빨리 줄고 있어요, 무리하지 말아요").assertIsDisplayed()
        compose.onNodeWithText("확인").performClick()
        compose.onNodeWithText("원: 직접 입력 · 사각형: Health Connect").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("weight_chart").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithTag("weight_chart")
            .assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 2))
            .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, 1))
            .assert(hasContentDescription("2026-10-22 Health Connect", substring = true))
            .assert(hasContentDescription("2026-10-23 직접 입력", substring = true))
        compose.onNodeWithTag("weight_toggle").performScrollTo().performClick()
        compose.onNodeWithTag("weight_toggle").performClick()
        compose.onNodeWithText("너무 빨리 줄고 있어요, 무리하지 말아요").assertDoesNotExist()
    }

    @Test fun weightEmptyInsufficientAndActualInputValidationThenSave() {
        trend.value = WeightTrend(emptyList(), WeeklyWeightComparison(null, null, null, WeightComparisonState.INSUFFICIENT), false, true)
        open()
        compose.onNodeWithTag("weight_toggle").performClick()
        compose.onNodeWithText("체중을 입력하거나 설정에서 워치를 연결해 주세요").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("비교할 기록이 부족해요").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("체중 기록").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("weight_kg"))).performTextReplacement("70.25")
        compose.onNodeWithText("저장").performClick()
        compose.onNodeWithText("30~200kg 범위에서 0.1kg 단위로 입력해 주세요").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, writes) }
        compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("weight_kg"))).performTextReplacement("70.2")
        compose.onNodeWithText("저장").performClick()
        compose.runOnIdle { assertEquals(1, writes) }
        compose.onNodeWithTag("weight_kg").assertDoesNotExist()
    }
}
