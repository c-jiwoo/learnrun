package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.component.LearnRunInfoTestTags
import com.learnrun.core.designsystem.route.RouteCanvasTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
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

// T027·T147: 결과 화면 카드 순서(2026-11-16 새 배치), 판정 카드 줄·실패 이유, 측정 안 됨("-"), 판정 중, 측정 넘김, 짧은 기록, 기록 상세 모드, 빈 자리.
// 기기 테스트. 에뮬레이터가 없어 지금은 컴파일만 하고, 같은 내용을 test/의 Robolectric 테스트로 돌린다.
@RunWith(AndroidJUnit4::class)
class ResultScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val openedAssessments = mutableListOf<String>()

    private fun show(
        state: ResultUiState,
        slots: ResultScreenSlots = ResultScreenSlots(),
        mode: ResultScreenMode = ResultScreenMode.RESULT,
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(
                    state = state,
                    onKeep = {},
                    onDiscard = {},
                    onClose = {},
                    onOpenAssessment = { openedAssessments += it },
                    slots = slots,
                    mode = mode,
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
            onShareCard = {},
        )

    private val shortRun =
        record(
            tracking = tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
            report = report(ratio = null, cv = null, passed = null),
        )

    @Test
    fun `카드는_기록_종류부터_오늘의_한_장까지_새_순서다`() {
        show(
            ready(
                record = record(report = report(ratio = null, passed = null)),
                fatigue = fatigue,
                aiFeedback = AiFeedbackSlot(AiFeedbackState.READY, listOf("후반에도 페이스를 잘 지켰어요."), null),
                xp = XpBadge(30),
            ),
            fullSlots,
        )

        // 판정 값이 없는 기록이라 판정 그래프(FR-041)는 없다. 판정 그래프 순서는 PaceJudgementScreenTest가 본다.
        assertOrder(ResultBlock.entries - ResultBlock.PACE_FLOW)
        // XP는 기록 종류 카드 안에 있다.
        val kind = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.HEADER)).getUnclippedBoundsInRoot()
        val xp = composeRule.onNodeWithTag(ResultSectionTestTags.XP).getUnclippedBoundsInRoot()
        assertTrue(xp.top >= kind.top && xp.bottom <= kind.bottom)
        composeRule.onNodeWithTag(ResultTestTags.KIND).assertExists()
        composeRule.onNodeWithText("기록 유지").assertExists()
        composeRule.onNodeWithText("+30 XP").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.SHARE_CARD).performScrollTo()
        composeRule.onNodeWithText("공유하기").assertExists()
    }

    @Test
    fun `러닝_결과는_오른쪽_닫기_기록_상세는_왼쪽_뒤로와_기록_상세_제목이다`() {
        show(ready())
        composeRule.onNodeWithText("러닝 결과").assertExists()
        composeRule.onNodeWithContentDescription("닫기").assertExists()
        composeRule.onNodeWithContentDescription("뒤로").assertDoesNotExist()
    }

    @Test
    fun `기록_상세_모드는_뒤로_키와_기록_상세_제목을_보인다`() {
        show(ready(), mode = ResultScreenMode.DETAIL)
        composeRule.onNodeWithText("기록 상세").assertExists()
        composeRule.onNodeWithContentDescription("뒤로").assertExists()
        composeRule.onNodeWithContentDescription("닫기").assertDoesNotExist()
    }

    @Test
    fun `목표_페이스_유지_비율과_기준_목표_거리_완주_줄을_보이고_점수나_별은_없다`() {
        show(ready(record(report = report(ratio = 0.88, passed = true))))

        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithText("목표 페이스 유지 88% · 70% 이상").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.check(JudgeCheckKind.GOAL_DISTANCE)).assertExists()
        composeRule.onNodeWithText("5.00km 완주").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.FAIL_REASON).assertDoesNotExist()
        composeRule.onAllNodes(hasText("점수", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("★", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("별", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `목표_거리를_못_채우면_그_줄에_실패_이유를_붙인다`() {
        show(ready(record(tracking = tracking(distanceMeters = 3_200.0, completed = false), report = report(ratio = 0.9, passed = false))))

        composeRule.onNodeWithText("실패").assertExists()
        composeRule.onNodeWithText("3.20km · 5km를 못 채웠어요").assertExists()
        composeRule
            .onNode(
                hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.GOAL_DISTANCE))),
            ).assertExists()
    }

    @Test
    fun `목표_페이스_유지가_기준_미만이면_비율_옆에_실패_이유를_붙인다`() {
        show(ready(record(report = report(ratio = 0.6, passed = false))))

        // 비율 문장이 화면 읽기용 한 문장으로 묶여 있어 태그는 합치지 않은 트리에서 찾는다.
        composeRule.onNodeWithTag(ResultTestTags.FAIL_REASON, useUnmergedTree = true).assertExists()
        composeRule
            .onNode(
                hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.GOAL_DISTANCE))),
            ).assertDoesNotExist()
    }

    @Test
    fun `줄이기는_목표_거리_완주와_목표_시간_이내_여부를_보인다`() {
        val base = record(axis = Axis.RECORD, tracking = tracking(distanceMeters = 3_000.0))
        val run =
            base.copy(
                start = base.start.copy(journeyKind = JourneyKind.REDUCE),
                goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.RECORD, distanceMeters = 3_000.0, targetTimeMs = 1_380_000)),
                report =
                    report(
                        passed = false,
                        measurement = TargetDistanceMeasurement(base.id, 3_000.0, 1_420_000, STARTED_AT, STARTED_AT, "report-1.3.0"),
                    ),
            )
        show(ready(run))

        composeRule.onNodeWithText("3.00km 완주").assertExists()
        composeRule.onNodeWithText("23:40 · 23:00 이내").assertExists()
        composeRule.onNodeWithText("목표보다 40초 느려요").assertExists()
        composeRule
            .onNode(
                hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.GOAL_TIME))),
            ).assertExists()
    }

    @Test
    fun `늘리기는_고정_시간_완주와_목표_거리_이상_여부를_보인다`() {
        val base = record(axis = Axis.DURATION, tracking = tracking(distanceMeters = 4_500.0, movingMs = 1_800_000))
        val run =
            base.copy(
                start = base.start.copy(journeyKind = JourneyKind.EXTEND),
                goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_600.0)),
                report =
                    report(passed = false).copy(
                        fixedTimeDistanceMeasurement =
                            FixedTimeDistanceMeasurement(
                                base.id,
                                1_800_000,
                                4_500.0,
                                STARTED_AT,
                                STARTED_AT,
                                "report-1.3.0",
                            ),
                    ),
            )
        show(ready(run))

        composeRule.onNodeWithText("4.50km · 4.60km 이상").assertExists()
        composeRule.onNodeWithText("목표까지 100m 모자라요").assertExists()
        composeRule.onNodeWithText("30:00 완주").assertExists()
    }

    @Test
    fun `늘리기에서_고정_시간을_못_채우면_목표_거리는_잴_수_없다고_보인다`() {
        val base = record(axis = Axis.DURATION, tracking = tracking(distanceMeters = 3_000.0, movingMs = 1_450_000, completed = false))
        val run =
            base.copy(
                start = base.start.copy(journeyKind = JourneyKind.EXTEND),
                goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_600.0)),
                report = report(passed = false),
            )
        show(ready(run))

        composeRule.onNodeWithText("30분을 못 채워 잴 수 없어요").assertExists()
        composeRule.onNodeWithText("24:10 · 30분을 못 채웠어요").assertExists()
    }

    @Test
    fun `심박_보충으로_결과_화면의_수집_간격_안내가_사라진다`() {
        val run = record()

        fun sample(second: Long) =
            HeartRateSample(second.toInt(), run.startedAt.plusSeconds(second), 150, true, HeartRateSource.HEALTH_CONNECT)
        val sparse = run.copy(tracking = run.tracking.copy(heartRateSamples = listOf(sample(0), sample(20))))
        val state = mutableStateOf(ready(sparse))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ResultScreen(state.value, {}, {}, {}, {})
            }
        }
        composeRule.onNodeWithText("심박이 드문드문 들어왔어요").assertExists()
        composeRule.runOnIdle {
            state.value = ready(sparse.copy(tracking = sparse.tracking.copy(heartRateSamples = listOf(sample(0), sample(10), sample(20)))))
        }
        composeRule.onNodeWithText("심박이 드문드문 들어왔어요").assertDoesNotExist()
    }

    @Test
    fun `워치_없이_달린_기록의_피로도_카드는_워치_안내만_보인다`() {
        show(ready(fatigue = fatigue))

        composeRule.onNodeWithText("워치를 차고 달리면 피로도를 볼 수 있어요").assertExists()
        composeRule.onNodeWithText("이번엔 피로 신호가 없었어요").assertDoesNotExist()
    }

    @Test
    fun `판정_i_버튼을_누르면_통과_기준_설명_창을_연다`() {
        show(ready())

        composeRule
            .onNode(hasTestTag(LearnRunInfoTestTags.BUTTON) and hasAnyAncestor(hasTestTag(ResultTestTags.block(ResultBlock.VERDICT))))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("이렇게 통과 여부를 정해요").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.info(ResultInfo.VERDICT)).assertExists()
    }

    @Test
    fun `미동의_안내는_AI_자리에만_표시하고_다른_블록_순서를_유지한다`() {
        show(
            ready(aiFeedback = AiFeedbackSlot(AiFeedbackState.CONSENT_OFF, emptyList(), null)),
            ResultScreenSlots(aiFeedbackConsentNotice = { Text("설정에서 AI 피드백을 켤 수 있어요") }),
        )
        composeRule.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertExists()
        assertOrder(listOf(ResultBlock.IMPROVEMENT, ResultBlock.AI_FEEDBACK, ResultBlock.PERCEIVED_EXERTION))
    }

    @Test
    fun `감춤_상태에는_미동의_안내를_표시하지_않는다`() {
        show(
            ready(aiFeedback = AiFeedbackSlot.HIDDEN),
            ResultScreenSlots(aiFeedbackConsentNotice = { Text("설정에서 AI 피드백을 켤 수 있어요") }),
        )
        composeRule.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.AI_FEEDBACK)).assertDoesNotExist()
    }

    @Test
    fun `케이던스가_없으면_케이던스와_걸음_수가_측정_안_됨이다`() {
        show(ready(record(tracking = tracking(cadence = false))))

        composeRule.onAllNodesWithText("-").assertCountEquals(2)
        composeRule.onNodeWithText("5.00 km").assertExists()
    }

    @Test
    fun `판정_중이면_통과_대신_판정_중과_계산_중을_보인다`() {
        show(ready(record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = null, judgement = JudgementStatus.PENDING)))

        composeRule.onNodeWithText("판정 중").assertExists()
        composeRule.onNodeWithText("계산 중").assertExists()
        composeRule.onNodeWithText("기록 도전").assertExists()
        composeRule.onAllNodesWithText("통과").assertCountEquals(0)
        composeRule.onAllNodesWithText("실패").assertCountEquals(0)
    }

    @Test
    fun `측정_기록은_003_결과_흐름으로_넘기고_체감_강도나_저장_질문을_보이지_않는다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))), fullSlots)
        composeRule.waitForIdle()

        assertEquals(listOf(ResultFixtures.RUN_ID.toString()), openedAssessments)
        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }

    @Test
    fun `기록_상세에서_연_측정_기록은_다른_기록_상세와_같은_카드로_그리고_003으로_넘기지_않는다`() {
        show(
            ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))),
            ResultScreenSlots(),
            ResultScreenMode.DETAIL,
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("실력 측정").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.SUMMARY)).assertExists()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.IMPROVEMENT)).assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.SHARE_CARD).assertDoesNotExist()
        assertTrue(openedAssessments.isEmpty())
    }

    @Test
    fun `hold가_있는_짧은_기록은_통과_대신_저장할까요를_묻는다`() {
        show(ready(shortRun, held = true))

        composeRule.onNodeWithText("이 러닝을 저장할까요?").assertExists()
        composeRule.onNodeWithText("저장").assertExists()
        composeRule.onNodeWithText("버리기").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.VERDICT).assertDoesNotExist()
        listOf(ResultBlock.PACE_FLOW, ResultBlock.FATIGUE, ResultBlock.PERCEIVED_EXERTION)
            .forEach { composeRule.onNodeWithTag(ResultTestTags.block(it)).assertDoesNotExist() }
    }

    @Test
    fun `기록_상세에서는_hold가_있어도_묻지_않고_판정하지_않았다고만_보인다`() {
        show(ready(shortRun, held = true), mode = ResultScreenMode.DETAIL)

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("0.5km 미만이라 판정하지 않았어요").assertExists()
    }

    @Test
    fun `hold가_풀린_뒤_복원된_화면에는_저장할까요가_없다`() {
        show(ready(shortRun, held = false))

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("0.5km 미만이라 판정하지 않았어요").assertExists()
    }

    @Test
    fun `이미_반영된_기록에서_버리기를_고르면_판정_없이_보관_문구를_보인다`() {
        show(ready(shortRun, held = false, answer = ShortRunAnswer.DISCARD_KEPT))

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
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

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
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
            listOf(
                ResultBlock.HEADER,
                ResultBlock.SUMMARY,
                ResultBlock.VERDICT,
                ResultBlock.ROUTE,
                ResultBlock.FATIGUE,
                ResultBlock.IMPROVEMENT,
                ResultBlock.PERCEIVED_EXERTION,
            ),
        )
        listOf(
            ResultBlock.RECOMMENDATION,
            ResultBlock.AI_FEEDBACK,
            ResultBlock.FOOTER,
        ).forEach { composeRule.onNodeWithTag(ResultTestTags.block(it)).assertDoesNotExist() }
        composeRule.onNodeWithTag(ResultTestTags.SHARE_CARD).assertDoesNotExist()
        composeRule.onNodeWithTag(ResultSectionTestTags.XP).assertDoesNotExist()
        composeRule.onNodeWithText("지금처럼 달려요").assertExists()
    }

    @Test
    fun `비교_대상_축하는_결과_화면에_보이지_않는다`() {
        show(ready(celebration = MilestoneForRun("marathon", "마라톤", 42_195.0, null)))

        composeRule.onAllNodes(hasText("마라톤", substring = true)).assertCountEquals(0)
    }
}
