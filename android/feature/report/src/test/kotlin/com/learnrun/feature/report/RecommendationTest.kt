package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.XpSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.RunRepositoryPerceivedExertionWriter
import com.learnrun.core.fixtures.fake.RunRepositoryReportUpdateWriter
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.card.FakeCardImages
import com.learnrun.feature.report.card.FakeRecordCards
import com.learnrun.feature.report.card.RecordCardMaker
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.usecase.ComparisonPhrase
import com.learnrun.feature.report.usecase.CumulativeDistanceCard
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.MilestoneCelebration
import com.learnrun.feature.report.usecase.MilestoneForRun
import com.learnrun.feature.report.usecase.RunResultFinalizer
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

// T055: 고칠 점 하나, 추천 문구와 "알겠어요" 버튼 하나, 체감 4~5 선택 시 추천이 MAINTENANCE로 바뀜,
// 닫을 때 recommendationClosedAt 확정, 004 예약 생성 0건. 실제 ResultViewModel을 fake 저장소에 붙여 결과 화면으로 확인한다.
// 같은 내용의 기기 테스트는 androidTest/RecommendationTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecommendationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now: Instant = Instant.parse("2026-10-20T06:40:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(ReportStarts.LADDER_ID, clock, SeededIdGenerator(1))
    private val details = FakeDetails()
    private val store = ViewModelStore()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val challenge =
        record(
            kind = RunKind.CHALLENGE,
            axis = Axis.RECORD,
            report =
                report(
                    ratio = 0.97,
                    improvement = Improvement(ImprovementKind.SLOW, ReportPhrases.FIX_SLOW, mapOf("slowOutRatio" to 0.12)),
                    recommendation = RecommendationKind.CHALLENGE,
                ),
            judgement = JudgementStatus.PASSED,
        )

    private var levelGuide: com.learnrun.core.domain.stage.ResultLevelGuide? = null
    private lateinit var vm: ResultViewModel

    @After
    fun tearDown() = background.cancel()

    private fun show(record: RunRecord = challenge) {
        runBlocking { runs.restore(record) }
        val viewModel = viewModel().also { vm = it }
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultRoute(viewModel = viewModel, onClose = {}, onOpenAssessment = {})
            }
        }
        composeRule.waitForIdle()
    }

    private fun viewModel(): ResultViewModel {
        val finalize =
            FinalizeRunResultUseCase(
                runs = runs,
                watchReceipt = WatchReceiptStatus { true },
                elevation = FakeElevationRepository(),
                fatigueFinalizer =
                    object : FatigueFinalizer {
                        override suspend fun finish(runId: RunId) = DomainResult.Failure(DomainError.Unavailable())
                    },
                engine = ReportJudgementEngine(clock, ReportRules.from(ReportRuleSet.Default)),
                writer = FinalReportWriter { _, _, _ -> DomainResult.Success(Unit) },
                stageJudgement = StageJudgementRequest { com.learnrun.core.domain.report.StageFinalizeResult.PROCESSED },
                storedGap = StoredGapSource { DomainResult.Success(null) },
                rules = ReportRuleSet.Default,
            )
        val factory =
            viewModelFactory {
                initializer {
                    ResultViewModel(
                        savedStateHandle =
                            SavedStateHandle(mapOf(ReportRoutes.RUN_ID to ResultFixtures.RUN_ID.toString())),
                        runs = runs,
                        details = details,
                        holds = NoHolds,
                        fatigueSource = FatigueSectionSource.None,
                        aiFeedbackSource = AiFeedbackSource { flowOf(AiFeedbackSlot.HIDDEN) },
                        xpSource = XpSource.None,
                        rules = ReportRuleSet.Default,
                        backgroundScope = background,
                        finalizer = RunResultFinalizer(finalize, background),
                        celebration = MilestoneCelebration(NoMilestones),
                        clock = clock,
                        updatePerceivedExertion = UpdatePerceivedExertionUseCase(RunRepositoryPerceivedExertionWriter(runs)),
                        reportUpdates = RunRepositoryReportUpdateWriter(runs),
                        cardMaker = RecordCardMaker(runs, FakeRecordCards(), FakeCardImages(), SeededIdGenerator(2), clock),
                        levelGuides =
                            com.learnrun.core.domain.report
                                .ResultLevelGuideSource { _, _ -> DomainResult.Success(levelGuide) },
                    )
                }
            }
        return ViewModelProvider.create(store, factory)[ResultViewModel::class]
    }

    private fun stored(): RunRecord = requireNotNull(runs.records().single())

    // 결과 화면처럼 체감 강도를 고른다. 저장한 바로 뒤 같은 잠금 안에서 추천을 다시 계산한다.
    private fun choosePerceivedExertion(value: Int) {
        composeRule.runOnUiThread { vm.selectPerceivedExertion(value) }
        composeRule.waitForIdle()
    }

    @Test
    fun `체감이 낮아지면 수준 안내가 돌아오고 닫은 뒤에는 재계산하지 않는다`() {
        levelGuide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                com.learnrun.core.domain.stage
                    .ResultLevelBasis(distanceMeters = 4700.0),
            )
        show()
        choosePerceivedExertion(5)
        assertEquals(null, stored().report!!.recommendation!!.levelGuidance)
        choosePerceivedExertion(3)
        assertEquals(
            7,
            stored()
                .report!!
                .recommendation!!
                .levelGuidance!!
                .stageNumber,
        )
        composeRule.runOnUiThread { store.clear() }
        composeRule.waitForIdle()
        choosePerceivedExertion(5)
        assertEquals(
            7,
            stored()
                .report!!
                .recommendation!!
                .levelGuidance!!
                .stageNumber,
        )
    }

    @Test
    fun `판정이 PENDING이던 기록은 화면에서 판정이 확정되면 수준 안내를 한 번 채운다`() {
        levelGuide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                com.learnrun.core.domain.stage
                    .ResultLevelBasis(distanceMeters = 4700.0),
            )
        val pending = challenge.copy(judgement = challenge.judgement.copy(status = JudgementStatus.PENDING, finalizedAt = null))
        show(pending)
        assertEquals(null, stored().report!!.recommendation!!.levelGuidance)

        runBlocking { runs.restore(stored().copy(judgement = challenge.judgement)) }
        composeRule.waitForIdle()

        assertEquals(
            7,
            stored()
                .report!!
                .recommendation!!
                .levelGuidance!!
                .stageNumber,
        )
        composeRule.onNodeWithText("오늘 기록이면 7단계도 깰 수 있어요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `판정이 먼저 확정되고 report가 나중에 저장돼도 수준 안내를 채운다`() {
        levelGuide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                com.learnrun.core.domain.stage
                    .ResultLevelBasis(distanceMeters = 4700.0),
            )
        // 워치 수신 대기처럼 report 없이 판정이 먼저 확정된 기록이다.
        show(challenge.copy(report = null))
        assertEquals(null, stored().report)

        runBlocking { runs.restore(challenge) }
        composeRule.waitForIdle()

        assertEquals(
            7,
            stored()
                .report!!
                .recommendation!!
                .levelGuidance!!
                .stageNumber,
        )
    }

    @Test
    fun `판정 확정 전에 화면을 닫으면 확정 뒤에도 수준 안내를 채우지 않는다`() {
        levelGuide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                com.learnrun.core.domain.stage
                    .ResultLevelBasis(distanceMeters = 4700.0),
            )
        show(challenge.copy(judgement = challenge.judgement.copy(status = JudgementStatus.PENDING, finalizedAt = null)))
        composeRule.runOnUiThread { store.clear() }
        composeRule.waitForIdle()
        assertEquals(1, details.closed.size)

        runBlocking { runs.restore(stored().copy(judgement = challenge.judgement)) }
        composeRule.waitForIdle()

        assertEquals(null, stored().report!!.recommendation!!.levelGuidance)
    }

    @Test
    fun `수준 안내는 버튼 없이 보이고 체감 5면 기록 유지로 바뀐다`() {
        val guide =
            com.learnrun.core.domain.model.run.LevelGuidance(
                com.learnrun.core.domain.model.run.LevelGuidanceKind.CAN_CLEAR_HIGHER,
                7,
            )
        show(
            challenge.copy(
                report =
                    challenge.report!!.copy(
                        recommendation =
                            com.learnrun.core.domain.model.run
                                .Recommendation(RecommendationKind.CHALLENGE, null, null, null, guide),
                    ),
            ),
        )
        composeRule.onNodeWithText("오늘 기록이면 7단계도 깰 수 있어요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).assertDoesNotExist()
        composeRule.onNodeWithText(ReportPhrases.text(ReportPhrases.RECOMMEND_CHALLENGE)).assertDoesNotExist()
        choosePerceivedExertion(5)
        assertEquals(RecommendationKind.MAINTENANCE, stored().report!!.recommendation!!.kind)
        assertEquals(null, stored().report!!.recommendation!!.levelGuidance)
    }

    @Test
    fun `다시 도전 안내도 버튼 없이 보인다`() {
        val guide =
            com.learnrun.core.domain.model.run.LevelGuidance(
                com.learnrun.core.domain.model.run.LevelGuidanceKind.TRY_AGAIN,
                null,
            )
        show(
            challenge.copy(
                report =
                    challenge.report!!.copy(
                        recommendation =
                            com.learnrun.core.domain.model.run
                                .Recommendation(RecommendationKind.CHALLENGE, null, null, null, guide),
                    ),
            ),
        )
        composeRule.onNodeWithText("다시 도전해 볼까요?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).assertDoesNotExist()
    }

    @Test
    fun `고칠 점은 하나만 보인다`() {
        show()

        val fixTexts =
            listOf(ReportPhrases.FIX_VARIATION, ReportPhrases.FIX_FAST, ReportPhrases.FIX_SLOW, ReportPhrases.FIX_NONE)
                .map(ReportPhrases::text)
        val shown = fixTexts.sumOf { composeRule.onAllNodesWithText(it).fetchSemanticsNodes().size }
        assertEquals(1, shown)
        composeRule.onNodeWithText(ReportPhrases.text(ReportPhrases.FIX_SLOW)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `추천 문구와 알겠어요 버튼 하나가 보인다`() {
        show()

        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.RECOMMENDATION)).assertExists()
        composeRule.onNodeWithText(ReportPhrases.text(ReportPhrases.RECOMMEND_CHALLENGE)).assertExists()
        composeRule.onAllNodesWithText(ACKNOWLEDGE).assertCountEquals(1)
        composeRule.onAllNodesWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).assertCountEquals(1)
    }

    @Test
    fun `체감 강도 4~5를 고르면 추천이 기록 유지로 바뀐다`() {
        show()

        choosePerceivedExertion(4)

        composeRule.onNodeWithText(ReportPhrases.text(ReportPhrases.RECOMMEND_MAINTENANCE)).assertExists()
        composeRule.onAllNodesWithText(ReportPhrases.text(ReportPhrases.RECOMMEND_CHALLENGE)).assertCountEquals(0)
        assertEquals(RecommendationKind.MAINTENANCE, stored().report?.recommendation?.kind)
        assertEquals("RPE_HIGH", stored().report?.recommendation?.reason)

        choosePerceivedExertion(5)
        assertEquals(RecommendationKind.MAINTENANCE, stored().report?.recommendation?.kind)
    }

    @Test
    fun `알겠어요를 누르면 응답을 저장하고 닫을 때 recommendationClosedAt을 확정한다`() {
        show()

        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(Recommendation(RecommendationKind.CHALLENGE, null, "ACKNOWLEDGED", now), stored().report?.recommendation)
        composeRule.onAllNodesWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).assertCountEquals(0)
        assertTrue(details.closed.isEmpty())

        composeRule.runOnUiThread { store.clear() }
        composeRule.waitForIdle()

        assertEquals(listOf(ResultFixtures.RUN_ID to now), details.closed)
        // 닫힌 뒤에는 체감 강도를 바꿔도 다시 계산하지 않는다.
        choosePerceivedExertion(5)
        assertEquals(RecommendationKind.CHALLENGE, stored().report?.recommendation?.kind)
    }

    @Test
    fun `추천에 응답해도 004 예약이나 판정은 생기지 않는다`() {
        show()

        choosePerceivedExertion(5)
        composeRule.onNodeWithTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.runOnUiThread { store.clear() }
        composeRule.waitForIdle()

        // ResultViewModel은 004 port를 받지 않는다. 바뀐 곳은 report 영역의 체감 강도·추천뿐이고 시작 조건·판정은 그대로다.
        val after = stored()
        assertEquals(challenge.start, after.start)
        assertEquals(challenge.judgement, after.judgement)
        assertEquals(challenge.report?.copy(perceivedExertion = 5, recommendation = after.report?.recommendation), after.report)
    }

    private class FakeDetails : ReportDetailRepository {
        val closed = mutableListOf<Pair<RunId, Instant>>()
        private val row =
            MutableStateFlow<ReportDetail?>(
                ReportDetail(
                    runId = ResultFixtures.RUN_ID,
                    judgementSkippedReason = null,
                    inRangeMs = 1_746_000,
                    judgedMs = 1_800_000,
                    fastOutMs = 0,
                    slowOutMs = 216_000,
                    durationGoalAchieved = null,
                    finalizedAt = ResultFixtures.STARTED_AT,
                    recommendationClosedAt = null,
                ),
            )

        override fun observe(runId: RunId): Flow<ReportDetail?> = row

        override suspend fun get(runId: RunId): DomainResult<ReportDetail?> = DomainResult.Success(row.value)

        override suspend fun save(detail: ReportDetail): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun closeRecommendation(
            runId: RunId,
            closedAt: Instant,
        ): DomainResult<Unit> {
            closed += runId to closedAt
            row.value = row.value?.let { if (it.recommendationClosedAt == null) it.copy(recommendationClosedAt = closedAt) else it }
            return DomainResult.Success(Unit)
        }
    }

    private object NoHolds : UploadHoldRepository {
        override fun observeHeld(runId: RunId): Flow<Boolean> = flowOf(false)

        override suspend fun isHeld(runId: RunId): DomainResult<Boolean> = DomainResult.Success(false)

        override suspend fun hold(runId: RunId): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun release(runId: RunId): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun discard(runId: RunId): DomainResult<DiscardOutcome> = DomainResult.Success(DiscardOutcome.KEPT)

        override suspend fun releaseAll(): DomainResult<Int> = DomainResult.Success(0)
    }

    private object NoMilestones : DistanceMilestoneRepository {
        override fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>> = flowOf(emptyList())

        override suspend fun markCelebrated(
            runId: RunId,
            targetKey: String,
        ): DomainResult<Unit> = DomainResult.Success(Unit)

        override fun observeCumulative(): Flow<CumulativeDistanceCard> =
            flowOf(CumulativeDistanceCard(totalMeters = 0.0, phrases = emptyList(), emptyGuide = true))

        override fun phrasesFor(
            totalMeters: Double,
            previousFirstKey: String?,
        ): List<ComparisonPhrase> = emptyList()
    }

    private companion object {
        const val ACKNOWLEDGE = "알겠어요"
    }
}
