package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.route.RouteCanvasTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.ResultFixtures.ready
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.ResultFixtures.tracking
import com.learnrun.feature.report.sections.ResultSectionTestTags
import com.learnrun.feature.report.usecase.MilestoneForRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// T027: 결과 화면 블록 순서(FR-008), 판정 줄 문구, 측정 안 됨, 판정 중, 측정 넘김, 짧은 기록 질문, 경로 블록, 빈 자리.
// 기기 테스트. 에뮬레이터가 없어 지금은 컴파일만 하고, 같은 내용을 test/의 Robolectric 테스트로 돌린다.
@RunWith(AndroidJUnit4::class)
class ResultScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val openedAssessments = mutableListOf<String>()
    private var celebrationShown = 0

    private fun show(
        state: ResultUiState,
        slots: ResultScreenSlots = ResultScreenSlots(),
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(
                    state = state,
                    onKeep = {},
                    onDiscard = {},
                    onClose = {},
                    onOpenAssessment = { openedAssessments += it },
                    onCelebrationShown = { celebrationShown++ },
                    slots = slots,
                )
            }
        }
    }

    private fun top(block: ResultBlock): Dp = composeRule.onNodeWithTag(ResultTestTags.block(block)).getUnclippedBoundsInRoot().top

    private fun assertOrder(blocks: List<ResultBlock>) {
        val tops = blocks.map(::top)
        tops.zipWithNext().forEachIndexed { index, (a, b) -> assertTrue("${blocks[index]} → ${blocks[index + 1]}", a < b) }
    }

    private val fatigue =
        FatigueSectionModel(
            state = FatigueSectionState.NO_SIGNAL,
            notEvaluatedText = null,
            noSignalText = "이번엔 피로 신호가 없었어요",
            firstSignal = null,
            heartRate = null,
            improvementHint = null,
            ruleVersion = "fatigue-1.0.0",
        )

    private val fullSlots =
        ResultScreenSlots(
            recordCard = { Box(Modifier.testTag("card")) },
            onOpenDetails = {},
        )

    @Test
    fun `늘리기는 고정 시간 안 거리와 목표를 보인다`() {
        val state = ready() as ResultUiState.Ready
        show(
            state.copy(
                header =
                    state.header.copy(
                        fixedTimeDistance = FixedTimeDistanceLine.Measured(1_800_000, 4500.0, 4600.0),
                        record = null,
                        paceCollapsed = false,
                    ),
            ),
        )
        composeRule.onNodeWithText("30분 안에 4.5km · 목표 4.6km").assertExists()
        composeRule.onNodeWithText("고정 시간 안 목표 거리를 채우지 못했어요").assertExists()
    }

    @Test
    fun `늘리기는 아직 계산하지 않았거나 고정 시간에 못 닿은 이유를 보인다`() {
        val state = ready() as ResultUiState.Ready
        show(
            state.copy(
                header =
                    state.header.copy(
                        fixedTimeDistance = FixedTimeDistanceLine.NotReached,
                        record = null,
                        paceCollapsed = false,
                    ),
            ),
        )
        composeRule.onNodeWithText("고정 시간 미달").assertExists()
    }

    @Test
    fun `블록은_판정_줄부터_축하·카드·자세히_보기까지_FR-008_순서다`() {
        show(
            ready(
                record = ResultFixtures.record(report = ResultFixtures.report(ratio = null, passed = null)),
                fatigue = fatigue,
                aiFeedback = AiFeedbackSlot(AiFeedbackState.READY, listOf("후반에도 페이스를 잘 지켰어요."), null),
                xp = XpBadge(30),
                celebration = MilestoneForRun("marathon", "마라톤", 42_195.0, null),
            ),
            fullSlots,
        )

        // 판정 값이 없는 기록이라 판정 그래프(FR-041)는 없다. 판정 그래프 순서는 PaceJudgementScreenTest가 본다.
        assertOrder(ResultBlock.entries - ResultBlock.PACE_FLOW)
        // XP 자리는 판정 줄 안에 있다.
        val header = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.HEADER)).getUnclippedBoundsInRoot()
        val xp = composeRule.onNodeWithTag(ResultSectionTestTags.XP).getUnclippedBoundsInRoot()
        assertTrue(xp.top >= header.top && xp.bottom <= header.bottom)
        composeRule.onNodeWithText("+30 XP").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.CELEBRATION).assertExists()
        composeRule.onNodeWithTag(ResultTestTags.DETAILS).assertExists()
    }

    @Test
    fun `목표_페이스로_달린_시간과_기준을_함께_보이고_점수나_별은_없다`() {
        show(ready(record(report = report(ratio = 0.88, passed = true))))

        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithText("목표보다 느려지지 않은 시간 88% · 기준 70%").assertExists()
        composeRule.onAllNodes(hasText("점수", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("★", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("별", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `케이던스가_없으면_케이던스와_걸음_수가_측정_안_됨이다`() {
        show(ready(record(tracking = tracking(cadence = false))))

        composeRule.onAllNodesWithText("측정 안 됨").assertCountEquals(2)
        composeRule.onNodeWithText("5.00 km").assertExists()
    }

    @Test
    fun `판정_중이면_통과_대신_판정_중과_실측_기록_계산_중을_보인다`() {
        show(ready(record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = null, judgement = JudgementStatus.PENDING)))

        composeRule.onNodeWithText("판정 중").assertExists()
        composeRule.onNodeWithText("계산 중").assertExists()
        composeRule.onAllNodesWithText("통과").assertCountEquals(0)
        composeRule.onAllNodesWithText("실패").assertCountEquals(0)
    }

    @Test
    fun `측정_기록은_003_결과_흐름으로_넘기고_체감_강도나_저장_질문을_보이지_않는다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))), fullSlots)
        composeRule.waitForIdle()

        assertEquals(listOf(ResultFixtures.RUN_ID.toString()), openedAssessments)
        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }

    @Test
    fun `hold가_있는_짧은_기록은_통과_대신_저장할까요를_묻는다`() {
        val short =
            record(
                tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
                report = report(ratio = null, cv = null, passed = null),
            )
        show(ready(short, held = true))

        composeRule.onNodeWithText("저장할까요?").assertExists()
        composeRule.onNodeWithText("보관").assertExists()
        composeRule.onNodeWithText("버리기").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.VERDICT).assertDoesNotExist()
    }

    @Test
    fun `hold가_풀린_뒤_복원된_화면에는_저장할까요가_없다`() {
        val short =
            record(
                tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
                report = report(ratio = null, cv = null, passed = null),
            )
        show(ready(short, held = false))

        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("짧은 기록이라 판정하지 않았어요.").assertExists()
    }

    @Test
    fun `이미_반영된_기록에서_버리기를_고르면_판정_없이_보관_문구를_보인다`() {
        val short =
            record(
                tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
                report = report(ratio = null, cv = null, passed = null),
            )
        show(ready(short, held = false, answer = ShortRunAnswer.DISCARD_KEPT))

        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("판정 없이 보관", substring = true).assertExists()
    }

    private val watchShort =
        record(
            mode = RunMode.WATCH,
            tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
            report = report(ratio = null, cv = null, passed = null),
        )

    @Test
    fun `워치만_짧은_기록은_버리기_뒤에도_지우지_않고_판정_없이_보관_문구를_보인다`() {
        show(ready(watchShort, held = false, answer = ShortRunAnswer.DISCARD_KEPT))

        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("판정 없이 보관", substring = true).assertExists()
    }

    @Test
    fun `테스트_환경의_경로_블록은_RouteCanvas로_그린다`() {
        show(ready())

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assertExists()
    }

    @Test
    fun `자리_모델이_비어도_나머지_순서는_그대로다`() {
        show(ready(record(report = report(recommendation = null))))

        // 체감 강도는 다른 스펙 자리가 아니라 report가 있으면 항상 묻는다(FR-014).
        assertOrder(
            listOf(ResultBlock.HEADER, ResultBlock.ROUTE, ResultBlock.SUMMARY, ResultBlock.IMPROVEMENT, ResultBlock.PERCEIVED_EXERTION),
        )
        listOf(
            ResultBlock.FATIGUE,
            ResultBlock.RECOMMENDATION,
            ResultBlock.AI_FEEDBACK,
            ResultBlock.FOOTER,
        ).forEach { composeRule.onNodeWithTag(ResultTestTags.block(it)).assertDoesNotExist() }
        composeRule.onNodeWithTag(ResultSectionTestTags.XP).assertDoesNotExist()
        composeRule.onNodeWithText("지금처럼 달려요").assertExists()
    }

    @Test
    fun `비교_대상_축하는_맨_아래_블록에_대상_이름으로_보이고_보인_뒤_한_번_알린다`() {
        show(ready(celebration = MilestoneForRun("marathon", "마라톤", 42_195.0, null)))

        composeRule.onNodeWithTag(ResultTestTags.CELEBRATION).assertExists()
        composeRule.onNodeWithText("지금까지 모두 마라톤만큼 달렸어요.").assertExists()
        composeRule.waitForIdle()
        assertEquals(1, celebrationShown)
    }

    @Test
    fun `축하_대상이_없으면_축하_블록이_없다`() {
        show(ready())

        composeRule.onNodeWithTag(ResultTestTags.CELEBRATION).assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.FOOTER)).assertDoesNotExist()
        assertEquals(0, celebrationShown)
    }
}
