package com.learnrun.feature.engagement

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.PlacementCandidate
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.feature.engagement.home.DataStorePlacementCardDismissals
import com.learnrun.feature.engagement.home.PlacementCardDismissals
import com.learnrun.feature.engagement.home.PlacementSummaryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import java.util.UUID

// 018 T127: 홈 배치 요약 카드는 첫 측정 피드백이 배치 요약·생성됨이고 기록 유지·기록 도전 run이 없고 닫지 않았을 때만 보이며,
// 닫으면 기기에 남아 다시 보이지 않는다(FR-047). 홈은 생성·재조회 요청을 보내지 않는다.
@OptIn(ExperimentalCoroutinesApi::class)
class PlacementSummaryCardTest {
    @TempDir
    lateinit var dir: File

    private val runId: RunId = Id(UUID.fromString("7a1b7a2e-4a0b-4c8d-9e0f-1a2b3c4d5e6f"))
    private val sections =
        ReportSections(
            "쉬지 않고 20분 동안 3km를 달렸어요.",
            "이 페이스면 30분에 4.4km쯤 갈 수 있어요. 처음이라 조금 여유를 두고 3.97km로 시작해요.",
            "1km당 7분 33초 안팎으로 30분을 채워 봐요.",
        )
    private val feedback = FakeFeedback()
    private val dismissals = FakeDismissals()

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

    private fun runCard(block: suspend (PlacementSummaryViewModel) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val viewModel = PlacementSummaryViewModel(feedback, dismissals)
            val collector = backgroundScope.launch { viewModel.card.collect {} }
            block(viewModel)
            collector.cancel()
        }

    @Test
    fun `첫 측정 배치 요약이 생성됐고 기록 유지 기록 도전 run이 없고 닫지 않았으면 카드가 보인다`() =
        runCard { viewModel ->
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            feedback.view.value = ready(placement = true)

            val card = viewModel.card.value
            assertEquals(runId, card?.runId)
            assertEquals(sections, card?.sections)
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

    @Test
    fun `닫으면 카드가 사라지고 닫힘이 남는다`() =
        runCard { viewModel ->
            feedback.candidate.value = PlacementCandidate(runId, stageRunSaved = false)
            feedback.view.value = ready(placement = true)
            assertEquals(runId, viewModel.card.value?.runId)

            viewModel.dismiss(runId)

            assertNull(viewModel.card.value)
            assertEquals(setOf(runId), dismissals.state.value)
        }

    @Test
    fun `닫힘은 같은 파일로 새로 열어도 남는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val file = File(dir, "placement_card.preferences_pb")
            // 같은 파일에 DataStore를 둘 동시에 열 수 없어 첫 인스턴스의 scope를 닫은 뒤 새로 연다(앱 재시작과 같다).
            val firstScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val first = DataStorePlacementCardDismissals(PreferenceDataStoreFactory.create(scope = firstScope) { file })
            assertEquals(emptySet<RunId>(), first.observe().first())
            first.dismiss(runId)
            assertEquals(setOf(runId), first.observe().first())
            firstScope.cancel()

            val second = DataStorePlacementCardDismissals(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
            assertTrue(runId in second.observe().first())
        }

    private class FakeDismissals : PlacementCardDismissals {
        val state = MutableStateFlow<Set<RunId>>(emptySet())

        override fun observe(): Flow<Set<RunId>> = state

        override suspend fun dismiss(runId: RunId) {
            state.value = state.value + runId
        }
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

        override suspend fun refreshPending(runId: RunId) {
            requests++
        }

        override suspend fun syncChanges(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
