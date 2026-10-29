package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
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
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** T056: fake 감춤 응답이 실제 저장소를 거쳐 Room 문장을 지우는지 검증한다. 화면 렌더링은 009·011 테스트가 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackHiddenTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-27T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val runId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000056"))
    private val api = FakeFeedbackApi(clock)

    @Before fun setUp() {
        account = TestAccount.open()
        FeedbackTestRuns.insert(account, runId.toString())
    }

    @After fun tearDown() = account.close()

    @Test fun `증분 조회로 감춤을 받으면 저장된 문장을 지우고 Empty HIDDEN을 내보낸다`() =
        runTest {
            val pending = prepareHiddenResponse()
            account.db.feedbackDao().upsertResult(
                pending.copy(status = "GENERATED", sentences = listOf("잘 달렸어요."), displayOnResult = true).toEntity()!!,
            )
            val repository = repository(backgroundScope)
            assertTrue(repository.observe(runId).first() is FeedbackView.Ready)

            assertEquals(DomainResult.Success(Unit), repository.syncChanges())

            assertHidden(repository)
        }

    @Test fun `결과 화면 polling으로 감춤을 받으면 문장을 지우고 최종 상태에서 멈춘다`() =
        runTest {
            val pending = prepareHiddenResponse()
            account.db.feedbackDao().upsertResult(
                pending.copy(status = "GENERATED", sentences = listOf("잘 달렸어요."), displayOnResult = true).toEntity()!!,
            )
            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET sync_state = 'SYNCED' WHERE id = '$runId'")
            val repository = repository(backgroundScope)

            withContext(Dispatchers.Default) {
                repository.startResultPolling(runId, clock.now().plusSeconds(8), this).join()
            }

            assertHidden(repository)
        }

    private suspend fun prepareHiddenResponse(): FeedbackViewDto {
        api.scenario = FakeFeedbackScenario.HIDDEN
        val pending = requireNotNull(api.getRunFeedback(UUID.fromString(runId.toString())).body())
        clock.advance(Duration.ofSeconds(1))
        return pending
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

    private suspend fun assertHidden(repository: DefaultFeedbackRepository) {
        val saved = requireNotNull(account.db.feedbackDao().getResult(runId.toString()))
        assertEquals(FeedbackStatusCode.HIDDEN, saved.status)
        assertTrue(saved.sentences.isEmpty())
        assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), repository.observe(runId).first())
    }
}
