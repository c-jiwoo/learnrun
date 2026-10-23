package com.learnrun.feature.feedback

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T023: 009 결과 화면 AI 자리 상태. 진입 시각부터 8초 안에 받은 문장만 띄우고, 8초가 지나면 접는다(spec FR-014·FR-016). 다시 열면 이미 띄운 run만
 * 문장을 보여 준다. 화면은 009 AiFeedbackSlotSection이 그린다.
 */
class FeedbackAiSourceTest {
    private val now = Instant.parse("2026-10-22T06:30:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val runId: RunId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private val ready = FeedbackView.Ready(listOf("오늘 잘 달렸어요."), true, now, false)

    @Test
    fun `진입 8초 안에 문장이 오면 READY로 바꾸고 노출을 한 번 남긴다`() =
        runTest {
            val repository = FakeRepository(FeedbackView.Waiting)
            val source = FeedbackAiSource(repository, clock)

            source.observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.WAITING, awaitItem())
                advanceTimeBy(3_000)
                repository.views.value = ready
                assertEquals(AiFeedbackState.READY, awaitItem())
                advanceTimeBy(10_000)
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf(now), repository.opened)
            assertEquals(1, repository.shown.size)
            assertEquals(listOf(now.plusSeconds(8)), repository.pollingUntil)
        }

    @Test
    fun `8초 동안 문장이 없으면 접고 그 뒤 도착한 문장은 띄우지 않는다`() =
        runTest {
            val repository = FakeRepository(FeedbackView.Waiting)
            val source = FeedbackAiSource(repository, clock)

            source.observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.WAITING, awaitItem())
                advanceTimeBy(8_001)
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
            val shown = FakeRepository(ready.copy(shownOnResultAt = earlier.plusSeconds(3)), openedAt = earlier)
            val notShown = FakeRepository(ready, openedAt = earlier)

            FeedbackAiSource(shown, clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.READY, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            FeedbackAiSource(notShown, clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.EXPIRED, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), shown.pollingUntil + notShown.pollingUntil)
            assertEquals(0, notShown.shown.size)
        }

    @Test
    fun `실패는 접고 무효 측정은 자리를 그리지 않으며 진입도 남기지 않는다`() =
        runTest {
            val failed = FakeRepository(FeedbackView.Empty(FeedbackEmptyReason.FAILED))
            val invalid = FakeRepository(FeedbackView.Empty(FeedbackEmptyReason.NOT_APPLICABLE))

            FeedbackAiSource(failed, clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.EXPIRED, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            FeedbackAiSource(invalid, clock).observe(runId).map { it.state }.test {
                assertEquals(AiFeedbackState.HIDDEN, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(emptyList<Instant>(), invalid.opened)
        }

    @Test
    fun `READY 자리에는 문장과 run id가 담긴다`() =
        runTest {
            val repository = FakeRepository(ready)

            FeedbackAiSource(repository, clock).observe(runId).test {
                val slot = awaitItem()
                assertEquals(listOf("오늘 잘 달렸어요."), slot.sentences)
                assertEquals(runId, slot.feedbackId)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private class FakeRepository(
        initial: FeedbackView,
        private val openedAt: Instant? = null,
    ) : FeedbackRepository {
        val views = MutableStateFlow(initial)
        val opened = mutableListOf<Instant>()
        val shown = mutableListOf<Instant>()
        val pollingUntil = mutableListOf<Instant>()

        override fun observe(runId: RunId): Flow<FeedbackView> = views

        override suspend fun request(runId: RunId): DomainResult<Unit> = DomainResult.Success(Unit)

        override fun startResultPolling(
            runId: RunId,
            until: Instant,
            scope: CoroutineScope,
        ): Job {
            pollingUntil += until
            return Job()
        }

        override suspend fun markResultOpened(
            runId: RunId,
            at: Instant,
        ): Instant {
            opened += at
            return openedAt ?: opened.first()
        }

        override suspend fun markShownOnResult(
            runId: RunId,
            at: Instant,
        ) {
            shown += at
        }

        override suspend fun markHelpful(
            runId: RunId,
            at: Instant,
        ): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun syncChanges(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
