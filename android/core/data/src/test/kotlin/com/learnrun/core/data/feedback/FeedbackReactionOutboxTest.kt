package com.learnrun.core.data.feedback

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.report.UploadHoldRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 반응과 전송 본문의 원자성·중복 탭·이전 ack의 로컬 덮어쓰기를 실제 Room으로 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackReactionOutboxTest {
    private lateinit var account: TestAccount
    private val run = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val now = Instant.parse("2026-10-27T00:00:00Z")

    @Before
    fun setUp() {
        account = TestAccount.open()
        FeedbackTestRuns.insert(account, run.toString())
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun duplicateTaps() =
        runTest {
            val repository = repository()
            repository.markResultOpened(run, now)
            repository.markResultOpened(run, now.plusSeconds(30))
            assertTrue(repository.markHelpful(run, now.plusSeconds(1)) is DomainResult.Failure)
            repository.markShownOnResult(run, now.plusSeconds(2))
            repository.markShownOnResult(run, now.plusSeconds(3))
            repository.markHelpful(run, now.plusSeconds(4))
            repository.markHelpful(run, now.plusSeconds(5))

            val rows = account.outbox()
            assertEquals(3, rows.size)
            assertEquals(3, rows.map { it.mutationId }.distinct().size)
            val bodies = rows.map { NetworkJson.json.decodeFromString(FeedbackReactionPutDto.serializer(), it.payload) }
            assertEquals(listOf(now, now, now), bodies.map { it.resultOpenedAt })
            assertEquals(listOf(null, now.plusSeconds(2), now.plusSeconds(2)), bodies.map { it.shownOnResultAt })
            assertEquals(listOf(null, null, now.plusSeconds(4)), bodies.map { it.helpfulAt })
            rows.zip(bodies).forEach { (row, body) -> assertEquals(row.mutationId, body.mutationId.toString()) }
        }

    @Test
    fun outboxFailureRollsBack() =
        runTest {
            account.failOn("outbox")
            repository().markResultOpened(run, now)
            assertNull(account.db.feedbackDao().getReaction(run.toString()))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun oldAckPreservesNewReaction() =
        runTest {
            val repository = repository()
            repository.markResultOpened(run, now)
            val first = account.outbox().single()
            repository.markShownOnResult(run, now.plusSeconds(2))
            repository.markHelpful(run, now.plusSeconds(4))
            val mutation = FeedbackReactionMutation(FeedbackTestRuns.UnusedApi)
            mutation.ack(account.db, account.userId, first, FeedbackReactionDto(run.value, now, null, null))

            val saved = account.db.feedbackDao().getReaction(run.toString())!!
            assertEquals(now.plusSeconds(2), saved.shownOnResultAt)
            assertEquals(now.plusSeconds(4), saved.helpfulAt)
            assertEquals(3, account.outbox().size)
        }

    @Test
    fun waitForRunAndDiscard() =
        runTest {
            repository().markResultOpened(run, now)
            val row = account.outbox().single()
            val mutation = FeedbackReactionMutation(FeedbackTestRuns.UnusedApi)
            assertEquals(false, mutation.isReady(account.db, account.userId, row))
            val holds = UploadHoldRepositoryImpl(account.databases, FixedClock(now, ZoneId.of("Asia/Seoul")), FeedbackTestRuns.IdleSync())
            holds.hold(run)
            holds.discard(run)
            assertTrue(account.outbox().isEmpty())
            assertNull(account.db.feedbackDao().getReaction(run.toString()))
            assertEquals(false, account.db.feedbackDao().runExists(run.toString()))
        }

    @Test
    fun readyOnlyAfterUpload() =
        runTest {
            repository().markResultOpened(run, now)
            val row = account.outbox().single()
            val mutation = FeedbackReactionMutation(FeedbackTestRuns.UnusedApi)
            assertEquals(false, mutation.isReady(account.db, account.userId, row))
            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET sync_state = 'SYNCED' WHERE id = ?", arrayOf(run.toString()))
            assertTrue(mutation.isReady(account.db, account.userId, row))
            UploadHoldRepositoryImpl(account.databases, FixedClock(now, ZoneId.of("Asia/Seoul")), FeedbackTestRuns.IdleSync()).hold(run)
            assertEquals(false, mutation.isReady(account.db, account.userId, row))
        }

    @Test
    fun obsoleteOnlyForInvalidMeasurement() =
        runTest {
            repository().markResultOpened(run, now)
            val row = account.outbox().single()
            val mutation = FeedbackReactionMutation(FeedbackTestRuns.UnusedApi)
            assertEquals(false, mutation.isObsolete(account.db, account.userId, row))
            assertEquals(setOf("FEEDBACK_NOT_READY"), mutation.deferredErrorCodes)
            FeedbackTestRuns.insertMeasurement(account, run.toString(), valid = false)
            assertTrue(mutation.isObsolete(account.db, account.userId, row))
        }

    private fun TestScope.repository() =
        DefaultFeedbackRepository(
            databases = account.databases,
            api = FeedbackTestRuns.UnusedApi,
            syncCoordinator = FeedbackTestRuns.IdleSync(),
            consents = StubConsentRepository(),
            clock = FixedClock(now, ZoneId.of("Asia/Seoul")),
            scope = backgroundScope,
            outbox = OutboxWriter(SeededIdGenerator(10064)),
        )
}
