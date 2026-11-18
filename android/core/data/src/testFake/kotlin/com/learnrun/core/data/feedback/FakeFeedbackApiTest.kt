package com.learnrun.core.data.feedback

import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T017: fake flavor의 피드백 API가 서버 계약과 같은 상태 전이·반응 규칙으로 답한다.
class FakeFeedbackApiTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T06:30:00Z"), ZoneId.of("Asia/Seoul"))
    private val api = FakeFeedbackApi(clock)
    private val runId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001")

    @Test
    fun `처음 조회하면 PENDING이고 300ms 뒤 세 칸이 생긴다`() =
        runTest {
            assertEquals("PENDING", api.getRunFeedback(runId).body()?.status)

            clock.advance(Duration.ofMillis(300))
            val ready = api.getRunFeedback(runId).body()!!

            assertEquals("GENERATED", ready.status)
            assertEquals("SECTIONS_V1", ready.formatVersion)
            assertEquals(emptyList<String>(), ready.sentences)
            assertEquals("오늘 목표 페이스 안에서 92% 달렸어요.", ready.sections?.good)
            assertEquals("후반에 페이스가 조금 빨라졌어요.", ready.sections?.shortfall)
            assertEquals("다음에도 같은 페이스를 지켜 봐요.", ready.sections?.next)
            assertTrue(ready.displayOnResult)
        }

    @Test
    fun `018 배포 전 문장형 결과는 처음 볼 때 이미 문장형으로 있다`() =
        runTest {
            api.scenario = FakeFeedbackScenario.LEGACY_SENTENCES

            val ready = api.getRunFeedback(runId).body()!!

            assertEquals("GENERATED", ready.status)
            assertEquals("SENTENCES_V1", ready.formatVersion)
            assertEquals(listOf("오늘 목표 페이스 안에서 92% 달렸어요."), ready.sentences)
            assertEquals(null, ready.sections)
        }

    @Test
    fun `문장형 시나리오는 300ms 뒤 문장이 생긴다`() =
        runTest {
            api.scenario = FakeFeedbackScenario.GENERATED
            assertEquals("PENDING", api.getRunFeedback(runId).body()?.status)

            clock.advance(Duration.ofMillis(300))
            val ready = api.getRunFeedback(runId).body()!!

            assertEquals("GENERATED", ready.status)
            assertEquals(listOf("오늘 목표 페이스 안에서 92% 달렸어요."), ready.sentences)
            assertEquals("SENTENCES_V1", ready.formatVersion)
            assertEquals(null, ready.sections)
            assertTrue(ready.displayOnResult)
        }

    @Test
    fun `느린 시나리오는 17초 뒤 생성되고 보조 지표 displayOnResult는 false다`() =
        runTest {
            api.scenario = FakeFeedbackScenario.SLOW
            api.getRunFeedback(runId)

            clock.advance(Duration.ofSeconds(15))
            assertEquals("PENDING", api.getRunFeedback(runId).body()?.status)
            clock.advance(Duration.ofSeconds(2))
            val late = api.getRunFeedback(runId).body()!!

            assertEquals("GENERATED", late.status)
            assertFalse(late.displayOnResult)
        }

    @Test
    fun `시나리오는 새로 보는 run부터 적용하고 실패 상태는 문장이 없다`() =
        runTest {
            api.getRunFeedback(runId)
            api.scenario = FakeFeedbackScenario.REJECTED
            val other = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000002")
            api.getRunFeedback(other)
            clock.advance(Duration.ofSeconds(1))

            assertEquals("GENERATED", api.getRunFeedback(runId).body()?.status)
            val rejected = api.getRunFeedback(other).body()!!
            assertEquals("REJECTED", rejected.status)
            assertEquals(emptyList<String>(), rejected.sentences)
        }

    @Test
    fun `철회·문구 변경 시나리오는 바로 NO_CONSENT이고 재동의 뒤 run만 생성되며 앞 run에 소급하지 않는다`() =
        runTest {
            api.scenario = FakeFeedbackScenario.CONSENT_WITHDRAWN
            val withdrawn = api.getRunFeedback(runId).body()!!
            api.scenario = FakeFeedbackScenario.CONSENT_VERSION_CHANGED
            val other = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000002")
            val outdated = api.getRunFeedback(other).body()!!
            api.scenario = FakeFeedbackScenario.RECONSENTED
            val after = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000003")
            api.getRunFeedback(after)
            clock.advance(Duration.ofSeconds(1))

            assertEquals("NO_CONSENT", withdrawn.status)
            assertEquals("NO_CONSENT", outdated.status)
            assertEquals(emptyList<String>(), outdated.sentences)
            assertEquals("NO_CONSENT", api.getRunFeedback(runId).body()?.status)
            assertEquals("GENERATED", api.getRunFeedback(after).body()?.status)
        }

    @Test
    fun `보강 요청은 처음 202 다음부터 200이고 무효 측정은 422다`() =
        runTest {
            assertEquals(202, api.ensureRunFeedback(runId).code())
            assertEquals(200, api.ensureRunFeedback(runId).code())

            api.scenario = FakeFeedbackScenario.NOT_APPLICABLE
            val invalid = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000003")
            assertEquals(422, api.ensureRunFeedback(invalid).code())
            assertEquals(404, api.getRunFeedback(invalid).code())
        }

    @Test
    fun `반응은 처음 값만 남고 문장을 보기 전 도움이 됐어요는 거절한다`() =
        runTest {
            val opened = clock.now()
            assertEquals(409, api.putFeedbackReaction(runId, put(opened, null, null)).code())

            api.getRunFeedback(runId)
            assertEquals(200, api.putFeedbackReaction(runId, put(opened, null, null)).code())
            assertEquals(422, api.putFeedbackReaction(runId, put(null, opened, null)).code())

            clock.advance(Duration.ofMillis(300))
            val shownAt = opened.plusSeconds(1)
            assertEquals(422, api.putFeedbackReaction(runId, put(null, null, shownAt)).code())
            api.putFeedbackReaction(runId, put(null, shownAt, null))
            api.putFeedbackReaction(runId, put(opened.plusSeconds(30), shownAt.plusSeconds(1), shownAt.plusSeconds(2)))

            val stored = api.storedReaction(runId)!!
            assertEquals(opened, stored.resultOpenedAt)
            assertEquals(shownAt, stored.shownOnResultAt)
            assertEquals(shownAt.plusSeconds(2), stored.helpfulAt)
        }

    @Test
    fun `같은 mutationId에 다른 본문이면 409다`() =
        runTest {
            api.getRunFeedback(runId)
            val mutationId = UUID.randomUUID()
            api.putFeedbackReaction(runId, FeedbackReactionPutDto(mutationId, clock.now(), null, null))

            val conflict =
                api.putFeedbackReaction(runId, FeedbackReactionPutDto(mutationId, clock.now().plusSeconds(1), null, null))

            assertEquals(409, conflict.code())
        }

    private fun put(
        opened: Instant?,
        shown: Instant?,
        helpful: Instant?,
    ) = FeedbackReactionPutDto(UUID.randomUUID(), opened, shown, helpful)
}
