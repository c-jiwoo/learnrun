package com.learnrun.feature.feedback

import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 결과 화면에서만 진입·첫 노출을 남긴다. Room/outbox 중복 방지는 core:data의 FeedbackReactionOutboxTest가 본다. */
class FeedbackReactionTest {
    private val now = Instant.parse("2026-10-27T00:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val run = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))

    @Test
    fun `미동의와 무효 측정에는 반응을 만들지 않는다`() =
        runTest {
            val cases =
                mapOf(
                    FeedbackView.ConsentOff to AiFeedbackState.CONSENT_OFF,
                    FeedbackView.Empty(FeedbackEmptyReason.NOT_APPLICABLE) to AiFeedbackState.HIDDEN,
                )
            for ((view, state) in cases) {
                val repository = FakeFeedbackRepository(view)
                FeedbackAiSource(repository, FakeAiConsent(), clock).observe(run).test {
                    assertEquals(state, awaitItem().state)
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(0, repository.opened.size)
                assertEquals(0, repository.shown.size)
            }
        }

    @Test
    fun `같은 결과가 갱신돼도 진입과 첫 노출은 한 번 기록한다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)
            val ready = FeedbackView.Ready(listOf("잘 달렸어요."), true, now, false)
            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(run).test {
                assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                repository.views.value = ready
                assertEquals(AiFeedbackState.READY, awaitItem().state)
                repository.views.value = ready.copy(sentences = listOf("페이스를 잘 지켰어요."))
                assertEquals(AiFeedbackState.READY, awaitItem().state)
                assertEquals(1, repository.opened.size)
                assertEquals(1, repository.shown.size)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
