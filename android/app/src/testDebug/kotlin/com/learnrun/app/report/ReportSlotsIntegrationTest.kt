package com.learnrun.app.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.engagement.DefaultXpRepository
import com.learnrun.core.data.engagement.XpAwardStore
import com.learnrun.core.data.feedback.DefaultFeedbackRepository
import com.learnrun.core.data.feedback.FeedbackApi
import com.learnrun.core.data.feedback.FeedbackEntity
import com.learnrun.core.data.feedback.FeedbackStatusCode
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.XpRules
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.fatigue.report.FatigueSectionState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.IntervalSectionMapper
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.domain.report.slot.XpSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.feature.fatigue.FatigueContextLoader
import com.learnrun.feature.fatigue.FatigueFinalizerImpl
import com.learnrun.feature.feedback.FeedbackAiSource
import com.learnrun.feature.interval.result.IntervalResultSection
import com.learnrun.feature.interval.result.IntervalResultSectionTestTags
import com.learnrun.feature.report.ResultBlock
import com.learnrun.feature.report.ResultScreen
import com.learnrun.feature.report.ResultTestTags
import com.learnrun.feature.report.ResultUiState
import com.learnrun.feature.report.ResultUiStateFactory
import com.learnrun.feature.report.di.ResultScreenModule
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.sections.ResultSectionTestTags
import com.learnrun.feature.report.usecase.FinalizeOutcome
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.UUID

/**
 * T079: 다른 spec의 실제 구현을 fake 대신 결과 화면 종료 처리에 연결한다.
 * feature 모듈끼리는 서로 참조할 수 없어(루트 build.gradle.kts 검사) 모두를 의존하는 app 모듈 테스트에 둔다.
 *
 * - 008 `FatigueFinalizerImpl`(+ `FatigueContextLoader`): 실제 구현. 저장은 core:data 구현과 같은 방식의 fixture 저장소로 한다.
 * - 007 저장값 → `IntervalSectionMapper` → 007 `IntervalResultSection`: 실제 구현.
 * - FATIGUE·AI_FEEDBACK·XP 자리: 앱과 같은 바인딩(009 `ResultScreenModule`의 008 `FatigueSectionMapper`·012 `XpRepositoryXpSource`,
 *   010 `FeedbackModule`의 `FeedbackAiSource`)에 010 `DefaultFeedbackRepository`·012 `DefaultXpRepository`를 in-memory Room으로 붙인다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReportSlotsIntegrationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val rules = ReportRuleSet.Default

    private class Harness(
        val runs: InMemoryRunRepository,
        val profiles: InMemoryProfileRepository,
        val clock: FixedClock,
    )

    private fun harness(
        owner: Id,
        clock: FixedClock,
        seed: Long,
    ) = Harness(
        InMemoryRunRepository(owner, clock, SeededIdGenerator(seed)),
        InMemoryProfileRepository(owner, clock, SeededIdGenerator(seed)),
        clock,
    )

    // GAP 쓰기와 report 쓰기 순서를 남긴다.
    private fun recording(runs: RunRepository): RunRepository =
        object : RunRepository by runs {
            override suspend fun supplementTracking(
                id: RunId,
                supplement: TrackingSupplement,
            ): DomainResult<Unit> {
                calls += if (supplement is TrackingSupplement.Gap) "gap" else "supplement:${supplement.group}"
                return runs.supplementTracking(id, supplement)
            }
        }

    private fun useCase(
        h: Harness,
        fatigue: FatigueFinalizer,
    ): FinalizeRunResultUseCase {
        val runs = recording(h.runs)
        return FinalizeRunResultUseCase(
            runs = runs,
            watchReceipt = WatchReceiptStatus { true },
            elevation = FakeElevationRepository().apply { behavior = FakeElevationRepository.Behavior.Slope(30.0, 0.0) },
            fatigueFinalizer = fatigue,
            engine = ReportJudgementEngine(h.clock, ReportRules.from(rules)),
            writer =
                FinalReportWriter { id, report, _ ->
                    calls += "report"
                    h.runs.supplementReport(id, report)
                },
            // 004 JudgementApplier가 report 저장을 감시하므로 앱 기본 바인딩은 아무것도 하지 않는다(ReportModule).
            stageJudgement = StageJudgementRequest { calls += "judgement" },
            storedGap = StoredGapSource { DomainResult.Success(null) },
            rules = rules,
        )
    }

    // 실제 008 마감을 감싸 호출 시점만 남긴다.
    private fun realFatigue(h: Harness): Pair<FatigueFinalizer, RunBackedFatigueEvaluationRepository> {
        val evaluations = RunBackedFatigueEvaluationRepository(h.runs)
        val real = FatigueFinalizerImpl(h.runs, evaluations, FatigueContextLoader(h.runs, h.profiles), h.clock)
        val recorded =
            object : FatigueFinalizer {
                override suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation> {
                    calls += "fatigue"
                    return real.finish(runId)
                }
            }
        return recorded to evaluations
    }

    private fun RunRecord.unfinalized(): RunRecord = copy(report = null, judgement = Judgement.initial(), supplementedGroups = emptySet())

    private suspend fun stored(
        h: Harness,
        id: RunId,
    ): RunRecord = h.runs.observe(id).first()!!

    // 달리는 중 008 세션이 신호를 저장했고 아직 종료 처리 전인 기록. 마지막 신호는 열린 채로 둬 008 마감이 닫는지 본다.
    private suspend fun fatigueRun(): Pair<Harness, RunRecord> {
        val scenario = FatigueScenarios.cadenceDrop15Min()
        val h = harness(FatigueScenarios.OWNER, FatigueScenarios.clock(), FatigueScenarios.SEED)
        val live = FatigueEngine.replay(scenario.run, scenario.context()).signals
        assertTrue(live.any { it.kind == FatigueSignalKind.FATIGUE })
        val run =
            scenario.run
                .unfinalized()
                .copy(
                    tracking =
                        scenario.run.tracking.copy(
                            fatigueSignals = live.map { it.copy(endedAt = null) },
                            fatigueEvaluation = null,
                        ),
                )
        assertEquals(DomainResult.Success(Unit), h.runs.restore(run))
        h.profiles.patch(
            ProfilePatch(experience = Patch.Set(scenario.profile.experience), birthYear = Patch.Set(scenario.profile.birthYear)),
        )
        return h to run
    }

    @Test
    fun `종료 처리는 GAP 확정 뒤 실제 008 마감을 한 번 부르고 마감한 신호로 추천을 낸다`() =
        runBlocking {
            val (h, run) = fatigueRun()
            val (fatigue, evaluations) = realFatigue(h)
            val finalize = useCase(h, fatigue)

            val outcome = finalize(run.id, ReportEntry.FINISH)

            assertTrue("$outcome", outcome is FinalizeOutcome.Finalized)
            // GAP 확정 → 008 마감 → report → 004 순서이고 마감(008 저장)은 한 번이다.
            assertEquals(listOf("gap", "fatigue", "report", "judgement"), calls)
            assertEquals(1, evaluations.saveCount)
            val saved = stored(h, run.id)
            val evaluation = saved.tracking.fatigueEvaluation
            assertNotNull(evaluation)
            assertTrue(evaluation!!.evaluated)
            assertTrue(TrackingSupplementGroup.GAP in saved.supplementedGroups)
            assertTrue(TrackingSupplementGroup.FATIGUE in saved.supplementedGroups)
            // 008이 열린 신호를 run 종료 시각으로 닫고 후반 값을 채웠다.
            assertTrue(saved.tracking.fatigueSignals.all { it.endedAt != null })
            assertTrue(saved.tracking.fatigueSignals.any { "laterCadenceSpm" in it.evidence })
            // 009 추천은 008이 마감한 신호를 읽어 기록 도전을 권하지 않는다(RP-04).
            val recommendation = saved.report!!.recommendation!!
            assertEquals(RecommendationKind.MAINTENANCE, recommendation.kind)
            assertTrue(recommendation.reason!!.contains("FATIGUE_SIGNAL"))

            // 다시 열면 종료 처리를 하지 않아 008 마감도 다시 부르지 않는다.
            calls.clear()
            assertEquals(FinalizeOutcome.AlreadyFinalized, finalize(run.id, ReportEntry.FINISH))
            assertEquals(emptyList<String>(), calls)
            assertEquals(1, evaluations.saveCount)
        }

    @Test
    fun `인터벌 기록은 007이 저장한 값으로 판정 줄과 INTERVAL 자리를 채우고 007 화면이 그대로 그린다`() {
        val record = IntervalSamples.completed()
        val clock = FixedClock(record.endedAt!!.plusSeconds(60), IntervalSamples.ZONE)
        val h = harness(record.userId, clock, IntervalSamples.DEFAULT_SEED)
        val saved =
            runBlocking {
                assertEquals(DomainResult.Success(Unit), h.runs.restore(record.unfinalized()))
                val (fatigue, _) = realFatigue(h)
                val outcome = useCase(h, fatigue)(record.id, ReportEntry.FINISH)
                assertTrue("$outcome", outcome is FinalizeOutcome.Finalized)
                stored(h, record.id)
            }
        val summary = saved.tracking.intervalSummary!!

        // 판정 줄은 007 빠른 구간 평균 달성률과 통과 여부를 그대로 쓴다(다시 계산하지 않는다).
        assertEquals(summary.passed, saved.report!!.passed)
        val model = IntervalSectionMapper.map(saved)!!
        assertEquals(summary.fastAverageRatio, model.fastAverageAchievement)
        assertEquals(summary.passed, model.passed)
        assertEquals(saved.tracking.intervals, model.intervals)
        // 008 마감도 인터벌 기록에 한 번 돌았다.
        assertNotNull(saved.tracking.fatigueEvaluation)

        // 앱이 결과 화면 INTERVAL 자리에 넘기는 007 화면(MainActivity ResultScreenSlots)이 모델 값을 그린다.
        compose.setContent { LearnRunTheme(darkTheme = false) { IntervalResultSection(model.intervals, model.summary) } }
        compose.onNodeWithTag(IntervalResultSectionTestTags.SECTION).assertIsDisplayed()
        model.segments.forEach { bar -> compose.onNodeWithTag(IntervalResultSectionTestTags.bar(bar.index)).assertExists() }
    }

    @Test
    fun `피로 AI XP 자리는 앱 바인딩의 008 010 012 실제 구현이 저장값으로 채우고 결과 화면이 그린다`() {
        val sentences = listOf("오늘 목표 페이스 안에서 꾸준히 달렸어요.", "15분쯤부터 케이던스가 떨어졌어요.")
        val (h, saved) =
            runBlocking {
                val (h, run) = fatigueRun()
                val (fatigue, _) = realFatigue(h)
                val outcome = useCase(h, fatigue)(run.id, ReportEntry.FINISH)
                assertTrue("$outcome", outcome is FinalizeOutcome.Finalized)
                h to stored(h, run.id)
            }
        // 004 판정이 끝난 뒤 012가 적립한다. 004는 이 테스트 범위가 아니라 판정만 끝난 값으로 둔다.
        val judged = saved.copy(judgement = saved.judgement.copy(status = JudgementStatus.NOT_APPLICABLE))
        val draft = requireNotNull(XpRules.award(judged, measurement = null))

        val databases =
            UserDatabaseProvider(ApplicationProvider.getApplicationContext()) { context, _ ->
                Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).allowMainThreadQueries().build()
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val db = runBlocking { databases.open(saved.userId) }
            runBlocking {
                // 010·012 행은 run 행을 따라간다. 서버에서 받은 AI 문장과 012가 남긴 적립 행을 Room에 둔다.
                db.runDao().upsertAggregate(saved.toAggregate())
                val at = h.clock.now()
                db.feedbackDao().upsertResult(
                    FeedbackEntity(saved.id.toString(), FeedbackStatusCode.GENERATED, sentences, true, at, at, 1, at),
                )
                XpAwardStore().insertProvisional(db, saved.userId, Id(UUID.randomUUID()), draft, at)
            }

            // 앱 Hilt 그래프와 같은 바인딩: 009 ResultScreenModule(008 FatigueSectionMapper·012 XpRepositoryXpSource), 010 FeedbackModule(FeedbackAiSource).
            val fatigueSource: FatigueSectionSource = ResultScreenModule.fatigueSectionSource()
            val xpSource: XpSource = ResultScreenModule.xpSource(DefaultXpRepository(databases))
            val consents = InMemoryConsentRepository(saved.userId, h.clock, SeededIdGenerator(1), emptyMap())
            val feedback =
                DefaultFeedbackRepository(
                    databases = databases,
                    api = unusedApi<FeedbackApi>(),
                    syncCoordinator = IdleSync,
                    consents = consents,
                    clock = h.clock,
                    scope = scope,
                    outbox = OutboxWriter(SeededIdGenerator(10066)),
                )
            val aiSource: AiFeedbackSource = FeedbackAiSource(feedback, consents, h.clock)

            val ai = runBlocking { withTimeout(TIMEOUT_MS) { aiSource.observe(saved.id).first { it.state == AiFeedbackState.READY } } }
            val xp = runBlocking { withTimeout(TIMEOUT_MS) { xpSource.observe(saved.id).first() } }
            // ResultViewModel이 자리 port 값으로 만드는 상태와 같은 경로다.
            val state =
                ResultUiStateFactory.create(
                    record = saved,
                    detail = null,
                    held = false,
                    entry = ReportEntry.FINISH,
                    answer = null,
                    fatigue = fatigueSource.section(saved),
                    aiFeedback = ai,
                    xp = xp,
                ) as ResultUiState.Ready

            // 008: 008이 마감해 저장한 판정·신호를 그대로 옮긴다(다시 판정하지 않는다).
            assertEquals(FatigueSectionMapper.map(saved, saved.tracking.fatigueEvaluation), state.fatigue)
            assertEquals(FatigueSectionState.HAS_SIGNAL, state.fatigue!!.state)
            assertTrue(FatigueCauses.CADENCE_DROP in state.fatigue!!.firstSignal!!.causes)
            // 010: 8초 안에 받은 문장을 띄우고 결과 화면 진입·노출 시각을 남긴다.
            assertEquals(AiFeedbackSlot(AiFeedbackState.READY, sentences, saved.id), state.aiFeedback)
            val reaction = runBlocking { db.feedbackDao().getReaction(saved.id.toString()) }!!
            assertEquals(h.clock.now(), reaction.resultOpenedAt)
            assertEquals(h.clock.now(), reaction.shownOnResultAt)
            // 012: 적립 행의 합계가 "+N XP"가 된다.
            assertEquals(XpBadge(draft.amount), state.xp)
            assertTrue(draft.amount > 0)

            compose.setContent {
                LearnRunTheme(darkTheme = false) {
                    ResultScreen(state = state, onKeep = {}, onDiscard = {}, onClose = {}, onOpenAssessment = {})
                }
            }
            compose.onNodeWithTag(ResultTestTags.block(ResultBlock.FATIGUE)).assertExists()
            compose.onNodeWithTag(ResultSectionTestTags.FATIGUE).assertExists()
            compose.onNodeWithTag(ResultTestTags.block(ResultBlock.AI_FEEDBACK)).assertExists()
            sentences.forEach { compose.onNodeWithText(it).assertExists() }
            compose.onNodeWithTag(ResultSectionTestTags.XP).assertExists()
            compose.onNodeWithText("+${draft.amount} XP").assertExists()
        } finally {
            scope.cancel()
            runBlocking { databases.lock() }
        }
    }

    private object IdleSync : SyncCoordinator {
        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))
    }

    // 서버를 부르면 안 되는 테스트용 API. 받은 문장은 Room에 이미 있어 polling·보강 요청이 없다.
    private inline fun <reified T> unusedApi(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            throw UnsupportedOperationException(method.name)
        } as T

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
