package com.learnrun.feature.engagement

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.PlacementCandidate
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.feature.engagement.home.PlacementSummaryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// 018 T127·T137: 1단계 시트 배치 요약은 첫 측정 피드백이 배치 요약·생성됨이고 기록 유지·기록 도전 run이 없을 때만 보인다(FR-047).
// 결과가 기다리는 중이면 그 run 결과만 다시 받고(refreshPending), 생성 요청은 보내지 않는다.
@OptIn(ExperimentalCoroutinesApi::class)
class PlacementSummaryCardTest {
    private val runId: RunId = Id(UUID.fromString("7a1b7a2e-4a0b-4c8d-9e0f-1a2b3c4d5e6f"))
    private val sections =
        ReportSections(
            "쉬지 않고 20분 동안 3km를 달렸어요.",
            "이 페이스면 30분에 4.4km쯤 갈 수 있어요. 처음이라 조금 여유를 두고 3.97km로 시작해요.",
            "1km당 7분 33초 안팎으로 30분을 채워 봐요.",
        )
    private val feedback = FakeFeedback()

    @BeforeEach
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun reset() {
        Dispatchers.resetMain()
    }

    private fun ready(placement: Boolean) =
        FeedbackView.Ready(emptyList(), false, Instant.parse("2026-11-10T00:00:00Z"), false, sections = sections, placement = placement)

    private fun runCard(block: suspend TestScope.(PlacementSummaryViewModel) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val viewModel = PlacementSummaryViewModel(feedback)
            val collector = backgroundScope.launch { viewModel.card.collect {} }
            block(viewModel)
            collector.cancel()
        }

    @Test
    fun `첫 측정 배치 요약이 생성됐고 기록 유지 기록 도전 run이 없으면 요약이 보인다`() =
        runCard { viewModel ->
            // 이미 생성된 요약이면 다시 받지 않는다.
            feedback.view.value = ready(placement = true)
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)

            val card = viewModel.card.value
            assertEquals(runId, card?.runId)
            assertEquals(sections, card?.sections)
            assertEquals(0, feedback.requests)
            assertEquals(0, feedback.refreshes)
        }

    @Test
    fun `기다리는 중이면 그 run 결과를 다시 받고 생성되면 멈춘다`() =
        runCard { viewModel ->
            feedback.view.value = FeedbackView.Waiting
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            assertEquals(1, feedback.refreshes)
            advanceTimeBy(PlacementSummaryViewModel.REFRESH_EVERY.inWholeMilliseconds + 1)
            assertEquals(2, feedback.refreshes)

            feedback.view.value = ready(placement = true)
            assertEquals(runId, viewModel.card.value?.runId)
            advanceTimeBy(PlacementSummaryViewModel.REFRESH_EVERY.inWholeMilliseconds * 3)
            assertEquals(2, feedback.refreshes)
            assertEquals(0, feedback.requests)
        }

    @Test
    fun `다시 받기는 정한 횟수까지만 하고 다시 기다리는 중이 되면 처음부터 센다`() =
        runCard { viewModel ->
            val tries = PlacementSummaryViewModel.REFRESH_TRIES
            feedback.view.value = FeedbackView.Waiting
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            advanceTimeBy(PlacementSummaryViewModel.REFRESH_EVERY.inWholeMilliseconds * (tries + 5))
            assertEquals(tries, feedback.refreshes)

            feedback.view.value = ready(placement = true)
            feedback.view.value = FeedbackView.Waiting
            assertEquals(tries + 1, feedback.refreshes)
            assertNull(viewModel.card.value)
            assertEquals(0, feedback.requests)
        }

    @Test
    fun `배치 요약이 아니거나 생성됨이 아니면 카드가 없다`() =
        runCard { viewModel ->
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            listOf(
                ready(placement = false),
                ready(placement = true).copy(sections = null),
                FeedbackView.Waiting,
                FeedbackView.ConsentOff,
                FeedbackView.Empty(FeedbackEmptyReason.REJECTED),
            ).forEach {
                feedback.view.value = it
                assertNull(viewModel.card.value, "$it")
            }
        }

    @Test
    fun `첫 측정이 없거나 기록 유지 기록 도전 run이 저장되면 카드가 없다`() =
        runCard { viewModel ->
            feedback.view.value = ready(placement = true)
            feedback.candidate.value = null
            assertNull(viewModel.card.value)

            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            assertEquals(runId, viewModel.card.value?.runId)

            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = true)
            assertNull(viewModel.card.value)
        }

    private class FakeFeedback : FeedbackRepository {
        val candidate = MutableStateFlow<PlacementCandidate?>(null)
        val view = MutableStateFlow<FeedbackView>(FeedbackView.Waiting)
        var requests = 0

        override fun observePlacementCandidate(): Flow<PlacementCandidate?> = candidate

        override fun observe(runId: RunId): Flow<FeedbackView> = view

        override suspend fun request(runId: RunId): DomainResult<Unit> {
            requests++
            return DomainResult.Success(Unit)
        }

        override fun startResultPolling(
            runId: RunId,
            until: Instant,
            scope: CoroutineScope,
        ): Job {
            requests++
            return Job()
        }

        override suspend fun markResultOpened(
            runId: RunId,
            at: Instant,
        ): Instant = at

        override suspend fun markShownOnResult(
            runId: RunId,
            at: Instant,
        ) = Unit

        override suspend fun markHelpful(
            runId: RunId,
            at: Instant,
        ): DomainResult<Unit> = DomainResult.Success(Unit)

        var refreshes = 0

        override suspend fun refreshPending(runId: RunId) {
            refreshes++
        }

        override suspend fun syncChanges(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
