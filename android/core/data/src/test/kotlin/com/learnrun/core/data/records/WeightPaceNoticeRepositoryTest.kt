package com.learnrun.core.data.records

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightPaceNoticeRepositoryTest {
    @Test fun `WEIGHT_TOO_FAST prepares without consuming and acknowledges once atomically`() =
        runTest {
            val account = TestAccount.open()
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(741)
            val weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
            val notices = WeightPaceNoticeRepositoryImpl(account.databases, clock)
            try {
                assertNull(notices.prepareNotice().getOrNull())
                weights.addManual(ManualWeightInput(clock.now().minus(Duration.ofDays(7)), clock.zoneId(), 72.0), WeightEntryPoint.RECORDS)
                weights.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.5), WeightEntryPoint.RECORDS)
                val before = account.outbox()
                val consumed =
                    listOf(
                        async { notices.prepareNotice().getOrNull() },
                        async { notices.prepareNotice().getOrNull() },
                    ).awaitAll()
                assertEquals(2, consumed.count { it != null })
                val candidate = checkNotNull(consumed.first())
                assertEquals(candidate, consumed.last())
                assertEquals(1.5, candidate.comparison.lossKg!!, 0.0)
                assertFalse(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(account.userId.toString(), candidate.weekStart)
                        .first(),
                )
                listOf(async { notices.markShown(candidate) }, async { notices.markShown(candidate) }).awaitAll()
                assertNull(notices.prepareNotice().getOrNull())
                assertTrue(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(account.userId.toString(), LocalDate.of(2026, 10, 19))
                        .first(),
                )
                assertEquals(before, account.outbox())
                clock.advance(Duration.ofDays(3))
                assertNull(notices.prepareNotice().getOrNull())
                assertTrue(notices.markShown(candidate) is DomainResult.Failure)
                assertFalse(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(account.userId.toString(), LocalDate.of(2026, 10, 26))
                        .first(),
                )
                account.databases.lock()
                assertEquals(DomainResult.Failure(DomainError.Unauthenticated), notices.prepareNotice())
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
                val candidate = checkNotNull(notices.prepareNotice().getOrNull())
                account.failOn("weight_pace_notices")
                assertEquals(candidate, notices.prepareNotice().getOrNull())
                assertTrue(notices.markShown(candidate) is DomainResult.Failure)
                account.clearFailures("weight_pace_notices")
                assertEquals(candidate, notices.prepareNotice().getOrNull())
                assertTrue(notices.markShown(candidate) is DomainResult.Success)
                val other = Id(UUID.randomUUID())
                account.databases.open(other)
                assertEquals(DomainResult.Failure(DomainError.Unauthenticated), notices.markShown(candidate))
                assertFalse(
                    account.db
                        .weightPaceNoticeDao()
                        .observeShown(other.toString(), candidate.weekStart)
                        .first(),
                )
            } finally {
                account.close()
            }
        }
}
