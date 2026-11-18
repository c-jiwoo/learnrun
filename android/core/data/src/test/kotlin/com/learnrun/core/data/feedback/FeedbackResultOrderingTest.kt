package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** T062: polling·증분 조회·보강 요청의 응답 순서가 뒤집혀도 최신 서버 revision과 감춤 상태를 보존한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackResultOrderingTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-27T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val runId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000062"))
    private val api = OrderingApi()

    @Before fun setUp() {
        account = TestAccount.open()
        FeedbackTestRuns.insert(account, runId.toString())
    }

    @After fun tearDown() = account.close()

    @Test fun `감춤 증분 조회 뒤 도착한 과거 polling 응답은 문장을 되살리지 않는다`() =
        runTest {
            val repository = repository(backgroundScope)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            api.get = {
                val captured = view("GENERATED", 1)
                entered.complete(Unit)
                release.await()
                captured
            }
            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET sync_state = 'SYNCED' WHERE id = '$runId'")
            withContext(Dispatchers.Default) {
                val polling = repository.startResultPolling(runId, clock.now().plusSeconds(8), this)
                entered.await()
                api.page = view("HIDDEN", 2)
                assertEquals(DomainResult.Success(Unit), repository.syncChanges())
                release.complete(Unit)
                polling.join()
            }

            assertEquals(
                2L,
                account.db
                    .feedbackDao()
                    .getResult(runId.toString())!!
                    .revision,
            )
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), repository.observe(runId).first())
            assertTrue(
                account.db
                    .feedbackDao()
                    .getResult(runId.toString())!!
                    .sentences
                    .isEmpty(),
            )
        }

    @Test fun `오래되거나 같은 revision의 응답은 최신 문장을 덮지 않고 증분 cursor는 진행한다`() =
        runTest {
            val repository = repository(backgroundScope)
            val latest = view("GENERATED", 3)
            account.db.feedbackDao().upsertResult(latest.toEntity()!!)
            api.page = view("PENDING", 2)
            assertEquals(DomainResult.Success(Unit), repository.syncChanges())
            assertEquals(latest.toEntity(), account.db.feedbackDao().getResult(runId.toString()))
            api.ensured = latest.copy(sentences = listOf("같은 버전의 다른 문장이에요."))
            assertEquals(DomainResult.Success(Unit), repository.request(runId))
            assertEquals(latest.toEntity(), account.db.feedbackDao().getResult(runId.toString()))
            assertEquals(
                "cursor-2",
                account.db
                    .syncCursorDao()
                    .get(account.userId.toString(), "feedback")!!
                    .cursor,
            )
        }

    @Test fun `새 revision은 대기에서 생성과 감춤으로 반영하고 감춤 해제는 허용하지 않는다`() =
        runTest {
            val repository = repository(backgroundScope)
            for ((status, revision) in listOf("PENDING" to 0L, "GENERATED" to 1L, "HIDDEN" to 2L)) {
                api.page = view(status, revision)
                assertEquals(DomainResult.Success(Unit), repository.syncChanges())
                assertEquals(
                    status,
                    account.db
                        .feedbackDao()
                        .getResult(runId.toString())!!
                        .status.name,
                )
            }
            api.ensured = view("GENERATED", 3)
            assertEquals(DomainResult.Success(Unit), repository.request(runId))
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), repository.observe(runId).first())
            assertEquals(
                2L,
                account.db
                    .feedbackDao()
                    .getResult(runId.toString())!!
                    .revision,
            )
        }

    private fun repository(scope: kotlinx.coroutines.CoroutineScope) =
        DefaultFeedbackRepository(
            account.databases,
            api,
            FeedbackTestRuns.IdleSync(),
            StubConsentRepository(),
            clock,
            scope,
            OutboxWriter(SeededIdGenerator(10066)),
        )

    private fun view(
        status: String,
        revision: Long,
    ) = FeedbackViewDto(
        runId = UUID.fromString(runId.toString()),
        status = status,
        sentences = if (status == "GENERATED") listOf("잘 달렸어요.") else emptyList(),
        displayOnResult = status == "GENERATED",
        requestedAt = clock.now(),
        generatedAt = if (status == "GENERATED" || status == "HIDDEN") clock.now() else null,
        revision = revision,
        updatedAt = clock.now().plusSeconds(revision),
    )

    private class OrderingApi : FeedbackApi by FeedbackTestRuns.UnusedApi {
        var get: suspend () -> FeedbackViewDto = { error("조회 응답을 준비해야 한다") }
        lateinit var page: FeedbackViewDto
        lateinit var ensured: FeedbackViewDto

        override suspend fun getRunFeedback(runId: UUID) = Response.success(get())

        override suspend fun ensureRunFeedback(runId: UUID) = Response.success(ensured)

        override suspend fun listFeedbackChanges(
            cursor: String?,
            limit: Int,
        ) = Response.success(FeedbackPageDto(listOf(page), "cursor-${page.revision}", false))
    }
}
