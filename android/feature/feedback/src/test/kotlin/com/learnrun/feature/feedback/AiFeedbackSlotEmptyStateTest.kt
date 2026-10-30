package com.learnrun.feature.feedback

import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T041: 실패·시간 초과·검사 탈락·일시 중지·감춤과 진입 15초 경과는 오류 문구 없이 자리를 접는다(FR-016, US2). 접힌 자리는 문장 없는
 * `EXPIRED`이고 009 `AiFeedbackSlotSection`은 이 상태에서 아무것도 그리지 않는다. 기다리는 동안 고정 높이 로딩 표시와 다른 항목의
 * y 좌표 유지는 009가 AI 자리를 그리므로 009 화면 테스트 몫이다(tasks.md 다른 spec 연동).
 */
class AiFeedbackSlotEmptyStateTest {
    private val now = Instant.parse("2026-10-22T06:30:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val runId: RunId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val folded = AiFeedbackSlot(AiFeedbackState.EXPIRED, emptyList(), null)
    private val reasons =
        listOf(
            FeedbackEmptyReason.FAILED,
            FeedbackEmptyReason.TIMED_OUT,
            FeedbackEmptyReason.REJECTED,
            FeedbackEmptyReason.PAUSED,
            FeedbackEmptyReason.HIDDEN,
        )

    @Test
    fun `이미 보이는 문장도 감춤을 받으면 즉시 접는다`() =
        runTest {
            val repository =
                FakeFeedbackRepository(
                    FeedbackView.Ready(listOf("잘 달렸어요."), true, now, false, shownOnResultAt = now),
                )
            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                assertEquals(AiFeedbackState.READY, awaitItem().state)
                repository.views.value = FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
                assertEquals(folded, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `기다리는 중에 실패 상태가 오면 문장 없이 접는다`() =
        runTest {
            reasons.forEach { reason ->
                val repository = FakeFeedbackRepository(FeedbackView.Waiting)

                FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                    assertEquals(AiFeedbackState.WAITING, awaitItem().state, reason.name)
                    advanceTimeBy(2_000)
                    repository.views.value = FeedbackView.Empty(reason)
                    assertEquals(folded, awaitItem(), reason.name)
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(0, repository.shown.size, reason.name)
            }
        }

    @Test
    fun `처음부터 실패 상태면 기다림 없이 접고 polling하지 않는다`() =
        runTest {
            reasons.forEach { reason ->
                val repository = FakeFeedbackRepository(FeedbackView.Empty(reason))

                FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                    assertEquals(folded, awaitItem(), reason.name)
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(emptyList<Instant>(), repository.pollingUntil, reason.name)
            }
        }

    @Test
    fun `진입 15초가 지나면 문장 없이 접는다`() =
        runTest {
            val repository = FakeFeedbackRepository(FeedbackView.Waiting)

            FeedbackAiSource(repository, FakeAiConsent(), clock).observe(runId).test {
                assertEquals(AiFeedbackState.WAITING, awaitItem().state)
                advanceTimeBy(14_999)
                expectNoEvents()
                advanceTimeBy(2)
                assertEquals(folded, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }
}
