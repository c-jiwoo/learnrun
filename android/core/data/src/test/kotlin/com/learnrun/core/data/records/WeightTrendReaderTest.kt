package com.learnrun.core.data.records

import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightTrendReaderTest {
    @Test fun `WEIGHT_MIXED uses fixture daily representatives without changing originals profile or outbox`() =
        runTest {
            val account = TestAccount.open(RecordsScenarios.OWNER)
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(7501)
            val weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
            try {
                val fixture = RecordsScenarios.generate(RecordsScenario.WEIGHT_TOO_FAST)
                for (weight in fixture.weights) {
                    if (weight.source == com.learnrun.core.domain.records.WeightRecordSource.MANUAL) {
                        weights.addManual(ManualWeightInput(weight.measuredAt, weight.zoneId, weight.weightKg), WeightEntryPoint.RECORDS)
                    } else {
                        weights.upsertFromHealthConnect(
                            listOf(
                                com.learnrun.core.domain.records.HealthConnectWeight(
                                    checkNotNull(weight.externalRecordId),
                                    weight.measuredAt,
                                    null,
                                    weight.weightKg,
                                ),
                            ),
                        )
                    }
                }
                val reader = WeightTrendReader(account.databases, clock, ClockTicker(ApplicationProvider.getApplicationContext(), clock))
                val originals = weights.observeAll().first()
                val before = account.outbox()
                val profile = account.db.userProfileDao().get(account.userId.toString())
                val trend = reader.observe().first()
                assertEquals(DailyWeightSelector.select(originals), trend.points)
                assertEquals(WeightComparisonState.TOO_FAST, trend.weeklyComparison.state)
                assertEquals(70.5, trend.weeklyComparison.thisWeekKg!!, 0.0)
                assertFalse(trend.noticeAlreadyShown)
                assertEquals(originals, weights.observeAll().first())
                assertEquals(before, account.outbox())
                assertEquals(profile, account.db.userProfileDao().get(account.userId.toString()))
                clock.advance(Duration.ofDays(3))
                val next = reader.observe().first()
                assertEquals(WeightComparisonState.INSUFFICIENT, next.weeklyComparison.state)
                assertNull(next.weeklyComparison.thisWeekKg)
                account.databases.lock()
                val locked = reader.observe().first()
                assertTrue(locked.emptyGuide)
                assertFalse(locked.noticeAlreadyShown)
                assertTrue(locked.points.isEmpty())
                account.databases.open(Id(UUID.randomUUID()))
                assertTrue(reader.observe().first().emptyGuide)
            } finally {
                account.close()
            }
        }

    @Test fun `WEIGHT_TREND ticker refreshes week and logout clears a consumed notice`() =
        runTest {
            val account = TestAccount.open()
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(7502)
            val weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val reader = WeightTrendReader(account.databases, clock, ClockTicker(context, clock))
            try {
                weights.addManual(ManualWeightInput(clock.now().minus(Duration.ofDays(7)), clock.zoneId(), 72.0), WeightEntryPoint.RECORDS)
                weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.5), WeightEntryPoint.RECORDS)
                reader.observe().test {
                    assertEquals(WeightComparisonState.TOO_FAST, awaitItem().weeklyComparison.state)
                    val notices = WeightPaceNoticeRepositoryImpl(account.databases, clock)
                    notices.markShown(checkNotNull(notices.prepareNotice().getOrNull()))
                    assertTrue(awaitItem().noticeAlreadyShown)
                    clock.advance(Duration.ofDays(3))
                    context.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_TIME_CHANGED))
                    val nextWeek = awaitItem()
                    assertFalse(nextWeek.noticeAlreadyShown)
                    assertEquals(WeightComparisonState.INSUFFICIENT, nextWeek.weeklyComparison.state)
                    assertNull(nextWeek.weeklyComparison.thisWeekKg)
                    account.databases.lock()
                    val locked = awaitItem()
                    assertTrue(locked.emptyGuide)
                    assertTrue(locked.points.isEmpty())
                    assertFalse(locked.noticeAlreadyShown)
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                account.close()
            }
        }
}
