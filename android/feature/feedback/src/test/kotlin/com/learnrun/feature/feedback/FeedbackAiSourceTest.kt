package com.learnrun.feature.feedback

import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T023: 009 결과 화면 AI 자리 상태. 진입 시각부터 15초 안에 받은 문장만 띄우고, 15초가 지나면 접는다(spec FR-014·FR-016). 다시 열면 이미 띄운 run만
 * 문장을 보여 준다. 화면은 009 AiFeedbackSlotSection이 그린다.
 */
class FeedbackAiSourceTest {
    private val now = Instant.parse("2026-10-22T06:30:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val runId: RunId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val ready = FeedbackView.Ready(listOf("오늘 잘 달렸어요."), true, now, false)
    private val sections = ReportSections("끝까지 완주했어요.", "후반에 페이스가 조금 빨라졌어요.", "다음에도 같은 페이스를 지켜 봐요.")
    private val sectionsReady = FeedbackView.Ready(emptyList(), true, now, false, sections = sections)

    @Test
    fun `미동의는 별도 안내 상태이고 진입과 노출 및 polling을 남기지 않는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.ConsentOff)
            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                val slot = awaitItem()
                assertEquals(AiFeedbackState.CONSENT_OFF, slot.state)
                assertEquals(emptyList<String>(), slot.sentences)
                assertEquals(null, slot.feedbackId)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), repository.opened)
            assertEquals(emptyList<Instant>(), repository.shown)
            assertEquals(emptyList<Instant>(), repository.pollingUntil)
        }

    @Test
    fun `측정 run은 결과 화면에 AI 자리가 없어 진입과 노출 및 polling을 남기지 않는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting, opensOnResult = false)
            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.HIDDEN, awaitItem())
                repository.views.value = ready
                advanceTimeBy(10_000)
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), repository.opened)
            assertEquals(emptyList<Instant>(), repository.shown)
            assertEquals(emptyList<Instant>(), repository.pollingUntil)
        }

    @Test
    fun `미동의 안내 중 설정에서 동의를 켜고 돌아오면 안내를 접고 문장이 와도 결과 화면에는 띄우지 않는다`() =
        runTest {
            // 철회 중 시작한 run은 다시 동의해도 저장소가 계속 ConsentOff를 낸다. 안내는 지금 동의 상태로 접는다.
            val repository = FakeFeedbackRepository(FeedbackView.ConsentOff)
            val consent = FakeAiConsent(granted = false)
            FeedbackAiSource(repository, consent, clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.CONSENT_OFF, awaitItem())
                consent.granted.value = true
                assertEquals(AiFeedbackState.HIDDEN, awaitItem())
                repository.views.value = ready
                expectNoEvents()
                consent.granted.value = false
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), repository.opened)
            assertEquals(emptyList<Instant>(), repository.shown)
            assertEquals(emptyList<Instant>(), repository.pollingUntil)
        }

    @Test
    fun `이미 다시 동의한 뒤 연 미동의 run은 안내 없이 자리를 감춘다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.ConsentOff)
            FeedbackAiSource(repository, FakeAiConsent(granted = true), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.HIDDEN, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), repository.opened)
        }

    @Test
    fun `기다리는 중 미동의가 되면 안내로 바꾸고 polling을 멈추며 운영자 감춤은 안내 없이 접는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)
            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                assertFalse(repository.pollingJobs.single().isCancelled)
                repository.views.value = FeedbackView.ConsentOff
                assertEquals(AiFeedbackState.CONSENT_OFF, awaitItem().state)
                assertTrue(repository.pollingJobs.single().isCancelled)
                repository.views.value = FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
                assertEquals(AiFeedbackState.EXPIRED, awaitItem().state)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, repository.shown.size)
        }

    @Test
    fun `진입 15초 안이면 9초에 온 문장도 READY로 바꾸고 노출을 한 번 남긴다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)
            val source = FeedbackAiSource(repository, FakeAiConsent(), clock)

            source.observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.WAITING, awaitItem())
                // 실측(2026-10-30): 생성 지연과 run 반영을 더해 진입 8.8초에 생성이 끝났다. 예전 8초 한도면 접혔다.
                advanceTimeBy(9_000)
                repository.views.value = ready
                assertEquals(AiFeedbackState.READY, awaitItem())
                advanceTimeBy(10_000)
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf(now), repository.opened)
            assertEquals(1, repository.shown.size)
            assertEquals(listOf(now.plusSeconds(15)), repository.pollingUntil)
        }

    @Test
    fun `15초 동안 문장이 없으면 접고 그 뒤 도착한 문장은 띄우지 않는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)
            val source = FeedbackAiSource(repository, FakeAiConsent(), clock)

            source.observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.WAITING, awaitItem())
                advanceTimeBy(15_001)
                assertEquals(AiFeedbackState.EXPIRED, awaitItem())
                repository.views.value = ready
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, repository.shown.size)
        }

    @Test
    fun `다시 열면 이미 띄운 run만 READY이고 새로 polling하지 않는다`() =
        runTest {
            val earlier = now.minusSeconds(120)
            val shown = FakeFeedbackRepository(ready.copy(shownOnResultAt = earlier.plusSeconds(3)), openedAt = earlier)
            val notShown = FakeFeedbackRepository(ready, openedAt = earlier)

            FeedbackAiSource(shown, FakeAiConsent(), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.READY, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            FeedbackAiSource(notShown, FakeAiConsent(), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.EXPIRED, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), shown.pollingUntil + notShown.pollingUntil)
            assertEquals(0, notShown.shown.size)
        }

    @Test
    fun `실패는 접고 무효 측정은 자리를 그리지 않으며 진입도 남기지 않는다`() =
        runTest {
            val failed = FakeFeedbackRepository(FeedbackView.Empty(FeedbackEmptyReason.FAILED))
            val invalid = FakeFeedbackRepository(FeedbackView.Empty(FeedbackEmptyReason.NOT_APPLICABLE))

            FeedbackAiSource(failed, FakeAiConsent(), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.EXPIRED, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            FeedbackAiSource(invalid, FakeAiConsent(), clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.HIDDEN, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), invalid.opened)
        }

    @Test
    fun `READY 자리에는 문장과 run id가 담긴다`() =
        runTest {
            val repository = FakeFeedbackRepository(ready)

            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                val slot = awaitItem()
                assertEquals(listOf("오늘 잘 달렸어요."), slot.sentences)
                assertEquals(runId, slot.feedbackId)
                cancelAndIgnoreRemainingEvents()
            }
        }

    // 018 T018: 세 칸 결과는 sections로, 문장형 결과는 sentences로 넘기고 접는 규칙은 010과 같다.
    @Test
    fun `세 칸 결과는 READY 자리에 sections를 담고 문장은 비운다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)

            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                advanceTimeBy(5_000)
                repository.views.value = sectionsReady
                val slot = awaitItem()
                assertEquals(AiFeedbackState.READY, slot.state)
                assertEquals(sections, slot.sections)
                assertEquals(emptyList<String>(), slot.sentences)
                assertEquals(runId, slot.feedbackId)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(1, repository.shown.size)
        }

    @Test
    fun `문장형 결과는 READY 자리에 sentences를 담고 sections는 없다`() =
        runTest {
            FeedbackAiSource(FakeFeedbackRepository(ready), FakeAiConsent(), clock).observe(runId).test {
                val slot = awaitItem()
                assertEquals(AiFeedbackState.READY, slot.state)
                assertEquals(listOf("오늘 잘 달렸어요."), slot.sentences)
                assertEquals(null, slot.sections)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `15초가 지난 뒤 온 세 칸은 띄우지 않는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)

            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                advanceTimeBy(15_001)
                val expired = awaitItem()
                assertEquals(AiFeedbackState.EXPIRED, expired.state)
                assertEquals(null, expired.sections)
                repository.views.value = sectionsReady
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, repository.shown.size)
        }

    @Test
    fun `세 칸을 기다리다 실패·탈락·중지·감춤이면 오류 문구 없이 접는다`() =
        runTest {
            val reasons =
                listOf(
                    FeedbackEmptyReason.FAILED,
                    FeedbackEmptyReason.TIMED_OUT,
                    FeedbackEmptyReason.REJECTED,
                    FeedbackEmptyReason.PAUSED,
                    FeedbackEmptyReason.HIDDEN,
                )
            for (reason in reasons) {
                val repository = FakeFeedbackRepository(FeedbackView.Waiting)
                FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                    assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                    repository.views.value = FeedbackView.Empty(reason)
                    val folded = awaitItem()
                    assertEquals(AiFeedbackState.EXPIRED, folded.state, reason.name)
                    assertEquals(null, folded.sections)
                    assertEquals(emptyList<String>(), folded.sentences)
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(0, repository.shown.size)
            }
        }
}
