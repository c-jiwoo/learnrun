package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T047: 서버 상태를 받기 전에도 동의하지 않은 run은 `ConsentOff`다. 시작 snapshot에 AI 동의 참조가 없거나, 지금 기기의 AI 피드백 동의가
 * `GRANTED`가 아니면(철회·재동의 필요) 기다리지 않고 동의 안내를 보여 준다. 이미 받은 서버 결과(철회 전에 만든 문장 포함)는 그대로 둔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackConsentViewTest {
    private lateinit var account: TestAccount
    private val consents = StubConsentRepository()
    private val clock = FixedClock(Instant.parse("2026-10-22T06:30:00Z"), ZoneId.of("Asia/Seoul"))
    private val withRef = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val withoutRef = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000002"))
    private lateinit var repository: DefaultFeedbackRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        FeedbackTestRuns.insert(account, withRef.toString(), aiConsentId = "cccccccc-cccc-4ccc-8ccc-000000000001")
        FeedbackTestRuns.insert(account, withoutRef.toString(), aiConsentId = null)
        repository =
            DefaultFeedbackRepository(
                databases = account.databases,
                api = FeedbackTestRuns.UnusedApi,
                syncCoordinator = FeedbackTestRuns.IdleSync(),
                consents = consents,
                clock = clock,
                scope = scope,
                outbox = OutboxWriter(SeededIdGenerator(10066)),
            )
    }

    // 저장소가 init에서 띄운 동기화 구독을 테스트마다 끝낸다. 남겨 두면 DB를 닫은 뒤 예외가 다음 테스트로 샌다.
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        account.close()
    }

    @Test
    fun `동의 참조가 있고 지금도 동의 중이면 서버 응답 전에는 Waiting이다`() =
        runTest {
            assertEquals(FeedbackView.Waiting, repository.observe(withRef).first())
        }

    @Test
    fun `시작 snapshot에 AI 동의 참조가 없으면 서버 응답 전에도 ConsentOff다`() =
        runTest {
            assertEquals(FeedbackView.ConsentOff, repository.observe(withoutRef).first())
        }

    @Test
    fun `철회했거나 문구가 바뀌어 재동의가 필요하면 서버 응답 전에도 ConsentOff다`() =
        runTest {
            listOf(ConsentStatus.WITHDRAWN, ConsentStatus.RECONSENT_REQUIRED, ConsentStatus.NOT_GRANTED).forEach { status ->
                consents.set(status)
                assertEquals(status.name, FeedbackView.ConsentOff, repository.observe(withRef).first())
            }
        }

    @Test
    fun `철회 전에 받은 문장은 철회 뒤에도 그대로 보인다`() =
        runTest {
            account.db.feedbackDao().upsertResult(
                FeedbackEntity(
                    runId = withRef.toString(),
                    status = FeedbackStatusCode.GENERATED,
                    sentences = listOf("오늘도 끝까지 잘 달렸어요."),
                    displayOnResult = true,
                    requestedAt = clock.now(),
                    generatedAt = clock.now(),
                    revision = 1,
                    updatedAt = clock.now(),
                ),
            )
            consents.set(ConsentStatus.WITHDRAWN)

            assertTrue(repository.observe(withRef).first() is FeedbackView.Ready)
        }
}
