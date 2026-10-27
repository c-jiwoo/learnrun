package com.learnrun.core.data.records

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightPaceNoticeRepositoryTest {
    @Test fun `WEIGHT_TOO_FAST consumes current week once atomically`() =
        runTest {
            val account = TestAccount.open()
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(741)
            val weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
            val notices = WeightPaceNoticeRepositoryImpl(account.databases, clock)
            try {
                assertNull(notices.consumeNotice().getOrNull())
                weights.addManual(ManualWeightInput(clock.now().minus(Duration.ofDays(7)), clock.zoneId(), 72.0), WeightEntryPoint.RECORDS)
                weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.5), WeightEntryPoint.RECORDS)
                val before = account.outbox()
                val consumed =
                    listOf(
                        async { notices.consumeNotice().getOrNull() },
                        async { notices.consumeNotice().getOrNull() },
                    ).awaitAll()
                assertEquals(1, consumed.count { it != null })
                assertEquals(1.5, consumed.filterNotNull().single().lossKg!!, 0.0)
                assertTrue(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(account.userId.toString(), LocalDate.of(2026, 10, 19))
                        .first(),
                )
                assertEquals(before, account.outbox())
                clock.advance(Duration.ofDays(3))
                assertNull(notices.consumeNotice().getOrNull())
                assertFalse(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(account.userId.toString(), LocalDate.of(2026, 10, 26))
                        .first(),
                )
                account.databases.lock()
                assertEquals(DomainResult.Failure(DomainError.Unauthenticated), notices.consumeNotice())
            } finally {
                account.close()
            }
        }

    @Test fun `WEIGHT_NOTICE failed insert does not consume the week`() =
        runTest {
            val account = TestAccount.open()
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(742)
            val weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
            val notices = WeightPaceNoticeRepositoryImpl(account.databases, clock)
            try {
                weights.addManual(ManualWeightInput(clock.now().minus(Duration.ofDays(7)), clock.zoneId(), 72.0), WeightEntryPoint.RECORDS)
                weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.5), WeightEntryPoint.RECORDS)
                account.failOn("weight_pace_notices")
                assertTrue(notices.consumeNotice() is DomainResult.Failure)
                account.clearFailures("weight_pace_notices")
                assertNotNull(notices.consumeNotice().getOrNull())
            } finally {
                account.close()
            }
        }
}
