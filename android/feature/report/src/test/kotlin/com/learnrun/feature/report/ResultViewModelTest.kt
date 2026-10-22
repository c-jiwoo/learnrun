package com.learnrun.feature.report

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.PerceivedExertionWriter
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.XpSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.RunRepositoryPerceivedExertionWriter
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.ResultFixtures.tracking
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.MilestoneCelebration
import com.learnrun.feature.report.usecase.MilestoneForRun
import com.learnrun.feature.report.usecase.RunResultFinalizer
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T044: 결과 화면 ViewModel. Room 관찰, 판정 상태별 통과 자리, 짧은 기록 질문(hold·"워치만"), 보관·버리기·화면 이탈 hold 해제, 자리 갱신.
// 종료 처리(T041) 호출과 비교 대상 축하(T046) 연결도 여기서 본다.
@OptIn(ExperimentalCoroutinesApi::class)
class ResultViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val runs = MutableStateFlow<RunRecord?>(record())
    private val holds = FakeHolds()
    private val ai = MutableStateFlow(AiFeedbackSlot.HIDDEN)

    private val runRepository: RunRepository =
        object : RunRepository by InMemoryRunRepository(
            ResultFixtures.RUN_ID,
            FixedClock(Instant.EPOCH, ZoneId.of("Asia/Seoul")),
            SeededIdGenerator(1),
        ) {
            override fun observe(id: RunId): Flow<RunRecord?> = runs

            override suspend fun supplementTracking(
                id: RunId,
                supplement: TrackingSupplement,
            ): DomainResult<Unit> = DomainResult.Success(Unit)

            // 체감 강도 저장(T052). Room처럼 runs의 report를 바꾼다.
            override suspend fun supplementReport(
                id: RunId,
                result: ReportResult,
            ): DomainResult<Unit> {
                runs.value = runs.value?.copy(report = result.report)
                return DomainResult.Success(Unit)
            }
        }

    // 체감 강도 저장 port. 실패 경로 테스트가 바꾼다.
    private var exertionWriter: PerceivedExertionWriter = RunRepositoryPerceivedExertionWriter(runRepository)

    // 종료 처리 fake 상태. writer는 Room처럼 runs에 report를 채운다.
    private var receiptComplete = true
    private var writeFailure: DomainError? = null
    private var writes = 0

    // 닫히지 않은 동안 report 저장이 멈춰 있다. 화면 닫기·동시 실행을 재현한다.
    private var writeGate: CompletableDeferred<Unit>? = null
    private val judgementRequests = mutableListOf<RunId>()

    private val finalize =
        FinalizeRunResultUseCase(
            runs = runRepository,
            watchReceipt = WatchReceiptStatus { receiptComplete },
            elevation = FakeElevationRepository(),
            fatigueFinalizer =
                object : FatigueFinalizer {
                    override suspend fun finish(runId: RunId) = DomainResult.Failure(DomainError.Unavailable())
                },
            engine = ReportJudgementEngine(FixedClock(Instant.EPOCH, ZoneId.of("Asia/Seoul")), ReportRules.from(ReportRuleSet.Default)),
            writer =
                FinalReportWriter { _, _, _ ->
                    writeGate?.await()
                    writes++
                    writeFailure?.let { return@FinalReportWriter DomainResult.Failure(it) }
                    runs.value = runs.value?.copy(report = report(ratio = 0.8, passed = true))
                    DomainResult.Success(Unit)
                },
            stageJudgement = StageJudgementRequest { judgementRequests += it },
            storedGap = StoredGapSource { DomainResult.Success(null) },
            rules = ReportRuleSet.Default,
        )

    // 앱 범위 종료 처리. Hilt처럼 같은 앱 scope에서는 하나만 둔다.
    private val finalizers = mutableMapOf<CoroutineScope, RunResultFinalizer>()

    private val milestones = FakeMilestones()

    private val details =
        object : ReportDetailRepository {
            override fun observe(runId: RunId): Flow<ReportDetail?> = flowOf(null)

            override suspend fun get(runId: RunId): DomainResult<ReportDetail?> = DomainResult.Success(null)

            override suspend fun save(detail: ReportDetail): DomainResult<Unit> = DomainResult.Success(Unit)

            override suspend fun closeRecommendation(
                runId: RunId,
                closedAt: Instant,
            ): DomainResult<Unit> = DomainResult.Success(Unit)
        }

    private val shortRun =
        record(
            tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
            report = report(ratio = null, cv = null, passed = null),
        )

    private fun handle(entry: ReportEntry = ReportEntry.FINISH) =
        SavedStateHandle(mapOf(ReportRoutes.RUN_ID to ResultFixtures.RUN_ID.toString(), ReportRoutes.ENTRY to entry.name))

    private val store = ViewModelStore()

    private fun TestScope.viewModel(
        savedState: SavedStateHandle = handle(),
        background: CoroutineScope = backgroundScope,
        owner: ViewModelStore = store,
    ): ResultViewModel {
        val factory =
            viewModelFactory {
                initializer {
                    ResultViewModel(
                        savedStateHandle = savedState,
                        runs = runRepository,
                        details = details,
                        holds = holds,
                        fatigueSource = FatigueSectionSource.None,
                        aiFeedbackSource = AiFeedbackSource { ai },
                        xpSource = XpSource.None,
                        rules = ReportRuleSet.Default,
                        backgroundScope = background,
                        finalizer = finalizers.getOrPut(background) { RunResultFinalizer(finalize, background) },
                        celebration = MilestoneCelebration(milestones),
                        updatePerceivedExertion = UpdatePerceivedExertionUseCase(exertionWriter),
                    )
                }
            }
        val vm = ViewModelProvider.create(owner, factory)[ResultViewModel::class]
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
        return vm
    }

    private fun ResultViewModel.ready(): ResultUiState.Ready = uiState.value as ResultUiState.Ready

    @Test
    fun `일반 기록은 report passed로 통과를 보이고 비율을 내림 정수로 보인다`() =
        runTest(dispatcher) {
            runs.value = record(report = report(ratio = 0.889, passed = true))
            val vm = viewModel()

            assertEquals(Verdict.PASSED, vm.ready().header.verdict)
            assertEquals(88, vm.ready().header.ratioPercent)
            assertEquals(70, vm.ready().header.thresholdPercent)
        }

    @Test
    fun `기록 도전은 004 judgement로 통과를 보이고 판정 중이면 판정 중이다`() =
        runTest(dispatcher) {
            runs.value =
                record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = report(passed = true), judgement = JudgementStatus.PENDING)
            val vm = viewModel()
            assertEquals(Verdict.PENDING, vm.ready().header.verdict)
            assertEquals(RecordLine.Calculating, vm.ready().header.record)

            runs.value =
                record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = report(passed = true), judgement = JudgementStatus.FAILED)
            assertEquals(Verdict.FAILED, vm.ready().header.verdict)
            assertEquals(RecordLine.NotReached, vm.ready().header.record)
        }

    @Test
    fun `인터벌은 007 빠른 구간 평균 달성률과 통과만 쓴다`() =
        runTest(dispatcher) {
            runs.value = ResultFixtures.intervalRecord(fastAverage = 0.829, cv = 0.0817)
            val header = viewModel().ready().header

            assertEquals(Verdict.PASSED, header.verdict)
            assertEquals(82, header.intervalAchievementPercent)
            assertEquals(null, header.ratioPercent)
            assertEquals(null, header.splitEvenness)
        }

    @Test
    fun `hold가 있는 짧은 기록은 묻고 보관하면 hold를 풀고 판정 없이 보관 문구다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = true
            val vm = viewModel()
            assertEquals(ShortRunNotice.ASK, vm.ready().header.shortRun)
            assertEquals(Verdict.NONE, vm.ready().header.verdict)

            vm.keep()
            advanceUntilIdle()

            assertEquals(listOf(ResultFixtures.RUN_ID), holds.released)
            assertEquals(ShortRunNotice.KEPT_WITHOUT_JUDGEMENT, vm.ready().header.shortRun)
        }

    @Test
    fun `보관에서 hold 해제가 실패하면 질문을 남기고 화면을 떠날 때 다시 푼다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = true
            holds.releaseFailure = DomainError.Unavailable()
            val vm = viewModel(background = this)

            vm.keep()
            advanceUntilIdle()

            assertTrue(holds.released.isEmpty())
            assertEquals(ShortRunNotice.ASK, vm.ready().header.shortRun)

            holds.releaseFailure = null
            store.clear()
            advanceUntilIdle()

            assertEquals(listOf(ResultFixtures.RUN_ID), holds.released)
        }

    @Test
    fun `버리기로 지우면 화면을 닫는다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = true
            val vm = viewModel()
            val events = mutableListOf<ResultEvent>()
            backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

            vm.discard()
            advanceUntilIdle()

            assertEquals(listOf(ResultFixtures.RUN_ID), holds.discarded)
            assertEquals(listOf<ResultEvent>(ResultEvent.Close), events)
        }

    @Test
    fun `이미 서버에 반영된 기록은 버리기를 골라도 지우지 않고 판정 없이 보관 문구다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = true
            holds.discardOutcome = DiscardOutcome.KEPT
            val vm = viewModel()

            vm.discard()
            advanceUntilIdle()

            assertEquals(ShortRunNotice.KEPT_WITHOUT_JUDGEMENT, vm.ready().header.shortRun)
        }

    @Test
    fun `워치만 짧은 기록은 결과 알림 진입에서만 묻고 버리기를 해도 지우지 않는다`() =
        runTest(dispatcher) {
            runs.value = shortRun.copy(mode = RunMode.WATCH, phonePosition = null)
            val vm = viewModel(handle(ReportEntry.NOTIFICATION))
            assertEquals(ShortRunNotice.ASK, vm.ready().header.shortRun)
            vm.discard()
            advanceUntilIdle()

            assertTrue(holds.discarded.isEmpty())
            assertEquals(ShortRunNotice.KEPT_WITHOUT_JUDGEMENT, vm.ready().header.shortRun)
        }

    @Test
    fun `워치만 짧은 기록도 종료 직후 진입에서는 묻지 않는다`() =
        runTest(dispatcher) {
            runs.value = shortRun.copy(mode = RunMode.WATCH, phonePosition = null)

            assertEquals(ShortRunNotice.NOT_JUDGED, viewModel(handle(ReportEntry.FINISH)).ready().header.shortRun)
        }

    @Test
    fun `답하지 않고 화면을 떠나면 hold를 푼다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = true
            viewModel(background = this)

            store.clear()
            advanceUntilIdle()

            assertEquals(listOf(ResultFixtures.RUN_ID), holds.released)
        }

    @Test
    fun `hold가 풀린 뒤 다시 만든 화면은 Room 값을 다시 읽어 묻지 않는다`() =
        runTest(dispatcher) {
            runs.value = shortRun
            holds.held.value = false
            val vm = viewModel()

            assertEquals(ShortRunNotice.NOT_JUDGED, vm.ready().header.shortRun)
            store.clear()
            advanceUntilIdle()
            assertTrue(holds.released.isEmpty())
        }

    @Test
    fun `늦게 온 AI 문장은 그 자리만 바꾼다`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val before = vm.ready()
            assertEquals(AiFeedbackState.HIDDEN, before.aiFeedback?.state)

            ai.value = AiFeedbackSlot(AiFeedbackState.READY, listOf("후반에도 페이스를 잘 지켰어요."), null)

            val after = vm.ready()
            assertEquals(AiFeedbackState.READY, after.aiFeedback?.state)
            assertEquals(before.header, after.header)
            assertEquals(before.summary, after.summary)
        }

    @Test
    fun `run이 지워지면 Missing이다`() =
        runTest(dispatcher) {
            val vm = viewModel()
            runs.value = null

            assertEquals(ResultUiState.Missing, vm.uiState.value)
        }

    @Test
    fun `측정 기록은 003으로 넘기는 상태다`() =
        runTest(dispatcher) {
            runs.value = record(kind = RunKind.ASSESSMENT, report = null)

            assertEquals(ResultUiState.Assessment(ResultFixtures.RUN_ID.toString()), viewModel().uiState.value)
        }

    @Test
    fun `종료 직후 진입이면 종료 처리를 한 번 부르고 끝날 때까지 판정 중이다`() =
        runTest(dispatcher) {
            runs.value = record(axis = Axis.RECORD, report = null)
            val vm = viewModel()

            assertEquals(1, writes)
            assertEquals(listOf(ResultFixtures.RUN_ID), judgementRequests)
            assertEquals(FinalizeStatus.DONE, vm.ready().finalize)
            assertEquals(Verdict.PASSED, vm.ready().header.verdict)

            // 다시 그려도(Room 갱신) 다시 부르지 않는다.
            runs.value = runs.value?.copy(report = report(ratio = 0.9, passed = true))
            assertEquals(1, writes)
        }

    @Test
    fun `결과 알림 진입도 종료 처리를 부른다`() =
        runTest(dispatcher) {
            runs.value = record(report = null)
            viewModel(handle(ReportEntry.NOTIFICATION))

            assertEquals(1, writes)
        }

    @Test
    fun `기록 목록에서 다시 열어도 report가 없으면 종료 처리를 한다`() =
        runTest(dispatcher) {
            runs.value = record(report = null)
            val vm = viewModel(handle(ReportEntry.RECORDS))

            assertEquals(1, writes)
            assertEquals(FinalizeStatus.DONE, vm.ready().finalize)
        }

    @Test
    fun `기록 목록에서 다시 연 결과에 report가 있으면 다시 계산하지 않는다`() =
        runTest(dispatcher) {
            runs.value = record(report = report(ratio = 0.8, passed = true))
            val vm = viewModel(handle(ReportEntry.RECORDS))

            assertEquals(0, writes)
            assertTrue(judgementRequests.isEmpty())
            assertEquals(FinalizeStatus.DONE, vm.ready().finalize)
        }

    @Test
    fun `종료 처리 중에 화면을 닫아도 앱 범위에서 끝까지 한다`() =
        runTest(dispatcher) {
            runs.value = record(axis = Axis.RECORD, report = null)
            writeGate = CompletableDeferred()
            viewModel(background = this)

            store.clear()
            writeGate!!.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, writes)
            assertNotNull(runs.value?.report)
            assertEquals(listOf(ResultFixtures.RUN_ID), judgementRequests)
        }

    @Test
    fun `같은 run의 종료 처리는 동시에 두 번 돌지 않는다`() =
        runTest(dispatcher) {
            runs.value = record(axis = Axis.RECORD, report = null)
            writeGate = CompletableDeferred()
            val first = viewModel()
            val second = viewModel(owner = ViewModelStore())

            writeGate!!.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, writes)
            assertEquals(FinalizeStatus.DONE, first.ready().finalize)
            assertEquals(FinalizeStatus.DONE, second.ready().finalize)
        }

    @Test
    fun `워치만 기록의 수신이 끝나지 않았으면 판정 중과 계산 중을 보인다`() =
        runTest(dispatcher) {
            receiptComplete = false
            runs.value = record(mode = RunMode.WATCH, axis = Axis.RECORD, report = null)
            val vm = viewModel(handle(ReportEntry.NOTIFICATION))

            assertEquals(0, writes)
            assertEquals(FinalizeStatus.AWAITING_WATCH_DATA, vm.ready().finalize)
            assertEquals(Verdict.PENDING, vm.ready().header.verdict)
            assertEquals(RecordLine.Calculating, vm.ready().header.record)
        }

    @Test
    fun `종료 처리가 실패하면 실패 상태로 두고 판정 중과 계산 중을 보인다`() =
        runTest(dispatcher) {
            writeFailure = DomainError.Unavailable()
            runs.value = record(axis = Axis.RECORD, report = null)
            val vm = viewModel()

            assertEquals(FinalizeStatus.FAILED, vm.ready().finalize)
            assertEquals(Verdict.PENDING, vm.ready().header.verdict)
            assertEquals(RecordLine.Calculating, vm.ready().header.record)
        }

    @Test
    fun `축하하지 않은 이정표가 있으면 종료 직후 보이고 화면에 보인 뒤 한 번만 축하 처리한다`() =
        runTest(dispatcher) {
            milestones.rows.value =
                listOf(
                    milestone("han-river-bridge", 1_000.0),
                    milestone("namsan", 10_000.0),
                )
            val vm = viewModel()
            assertEquals("namsan", vm.ready().celebration?.targetKey)
            assertTrue(milestones.marked.isEmpty())

            vm.onCelebrationShown()
            vm.onCelebrationShown()
            advanceUntilIdle()

            assertEquals(listOf("han-river-bridge", "namsan"), milestones.marked)
            // 이번 화면에서는 보인 축하를 그대로 둔다.
            assertEquals("namsan", vm.ready().celebration?.targetKey)
        }

    @Test
    fun `기록 목록에서 다시 연 결과와 이미 축하한 대상은 축하하지 않는다`() =
        runTest(dispatcher) {
            milestones.rows.value = listOf(milestone("namsan", 10_000.0))
            val reopened = viewModel(handle(ReportEntry.RECORDS))
            assertNull(reopened.ready().celebration)
            reopened.onCelebrationShown()
            assertTrue(milestones.marked.isEmpty())

            milestones.rows.value = listOf(milestone("namsan", 10_000.0, celebratedAt = Instant.EPOCH))
            store.clear()
            assertNull(viewModel().ready().celebration)
        }

    @Test
    fun `체감 강도를 고를 때마다 기록에 저장하고 화면에 그 값을 보인다`() =
        runTest(dispatcher) {
            val vm = viewModel()
            assertTrue(vm.ready().asksPerceivedExertion)
            assertNull(vm.ready().perceivedExertion)

            vm.selectPerceivedExertion(4)
            assertEquals(4, runs.value?.report?.perceivedExertion)
            assertEquals(4, vm.ready().perceivedExertion)

            vm.selectPerceivedExertion(2)
            assertEquals(2, runs.value?.report?.perceivedExertion)
            assertEquals(2, vm.ready().perceivedExertion)
            // 확정 값은 그대로다.
            assertEquals(0.88, runs.value?.report?.inRangeTimeRatio)
            assertEquals(true, runs.value?.report?.passed)
        }

    @Test
    fun `체감 강도를 고르지 않고 화면을 떠나면 비어 있는 채로 남는다`() =
        runTest(dispatcher) {
            viewModel()
            store.clear()

            assertNotNull(runs.value?.report)
            assertNull(runs.value?.report?.perceivedExertion)
        }

    @Test
    fun `고른 직후 화면을 닫아도 저장은 끝까지 한다`() =
        runTest(dispatcher) {
            val vm = viewModel()
            vm.selectPerceivedExertion(5)
            store.clear()

            assertEquals(5, runs.value?.report?.perceivedExertion)
        }

    @Test
    fun `체감 강도 저장이 실패하면 저장하지 못했다는 안내 이벤트를 낸다`() =
        runTest(dispatcher) {
            exertionWriter = PerceivedExertionWriter { _, _ -> DomainResult.Failure(DomainError.Unavailable()) }
            val vm = viewModel()
            val events = mutableListOf<ResultEvent>()
            backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

            vm.selectPerceivedExertion(4)

            assertEquals(listOf<ResultEvent>(ResultEvent.PerceivedExertionNotSaved), events)
            assertNull(runs.value?.report?.perceivedExertion)
            assertNull(vm.ready().perceivedExertion)
        }

    @Test
    fun `체감 강도 저장에 성공하면 안내 이벤트를 내지 않는다`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val events = mutableListOf<ResultEvent>()
            backgroundScope.launch(dispatcher) { vm.events.collect { events += it } }

            vm.selectPerceivedExertion(4)

            assertTrue(events.isEmpty())
        }

    @Test
    fun `측정 기록은 체감 강도를 묻지 않고 골라도 저장하지 않는다`() =
        runTest(dispatcher) {
            runs.value = record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))
            val vm = viewModel()
            assertTrue(vm.uiState.value is ResultUiState.Assessment)

            vm.selectPerceivedExertion(3)
            assertNull(runs.value?.report?.perceivedExertion)
        }

    private fun milestone(
        key: String,
        meters: Double,
        celebratedAt: Instant? = null,
    ) = MilestoneForRun(targetKey = key, targetName = key, distanceMeters = meters, celebratedAt = celebratedAt)

    private class FakeMilestones : DistanceMilestoneRepository {
        val rows = MutableStateFlow<List<MilestoneForRun>>(emptyList())
        val marked = mutableListOf<String>()

        override fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>> = rows

        override suspend fun markCelebrated(
            runId: RunId,
            targetKey: String,
        ): DomainResult<Unit> {
            marked += targetKey
            return DomainResult.Success(Unit)
        }
    }

    private class FakeHolds : UploadHoldRepository {
        val held = MutableStateFlow(false)
        val released = mutableListOf<RunId>()
        val discarded = mutableListOf<RunId>()
        var discardOutcome = DiscardOutcome.DISCARDED
        var releaseFailure: DomainError? = null

        override fun observeHeld(runId: RunId): Flow<Boolean> = held

        override suspend fun isHeld(runId: RunId): DomainResult<Boolean> = DomainResult.Success(held.value)

        override suspend fun hold(runId: RunId): DomainResult<Unit> {
            held.value = true
            return DomainResult.Success(Unit)
        }

        override suspend fun release(runId: RunId): DomainResult<Unit> {
            releaseFailure?.let { return DomainResult.Failure(it) }
            if (held.value) released += runId
            held.value = false
            return DomainResult.Success(Unit)
        }

        override suspend fun discard(runId: RunId): DomainResult<DiscardOutcome> {
            held.value = false
            if (discardOutcome == DiscardOutcome.DISCARDED) discarded += runId
            return DomainResult.Success(discardOutcome)
        }

        override suspend fun releaseAll(): DomainResult<Int> = DomainResult.Success(0)
    }
}
