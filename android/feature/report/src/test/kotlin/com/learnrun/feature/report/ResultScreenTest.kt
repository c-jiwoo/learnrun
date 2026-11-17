package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
import com.learnrun.core.domain.model.run.SyncState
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// T027·T147: 결과 화면 카드 순서(2026-11-16 새 배치), 판정 카드 줄·실패 이유, 측정 안 됨("-"), 판정 중, 측정 넘김, 짧은 기록, 기록 상세 모드, 빈 자리.
// 같은 내용의 기기 테스트는 androidTest/ResultScreenTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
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

    // 좁은 폭·큰 글씨 재현용. 결과 화면 자체가 세로 스크롤이라 폭만 고정한다.
    private fun showNarrow(
        state: ResultUiState,
        width: Dp,
        fontScale: Float,
    ) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                LearnRunTheme(darkTheme = false) {
                    Box(Modifier.requiredWidth(width)) {
                        ResultScreen(state = state, onKeep = {}, onDiscard = {}, onClose = {}, onOpenAssessment = {})
                    }
                }
            }
        }
    }

    private fun failReasonText() =
        composeRule.onNode(
            hasText("실패 이유") and hasAnyAncestor(hasTestTag(ResultTestTags.FAIL_REASON)),
            useUnmergedTree = true,
        )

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
    fun `카드는 기록 종류부터 오늘의 한 장까지 새 순서다`() {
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
    fun `러닝 결과는 오른쪽 닫기, 기록 상세는 왼쪽 뒤로와 기록 상세 제목이다`() {
        show(ready())
        composeRule.onNodeWithText("러닝 결과").assertExists()
        composeRule.onNodeWithContentDescription("닫기").assertExists()
        composeRule.onNodeWithContentDescription("뒤로").assertDoesNotExist()
    }

    @Test
    fun `기록 상세 모드는 뒤로 키와 기록 상세 제목을 보인다`() {
        show(ready(), mode = ResultScreenMode.DETAIL)
        composeRule.onNodeWithText("기록 상세").assertExists()
        composeRule.onNodeWithContentDescription("뒤로").assertExists()
        composeRule.onNodeWithContentDescription("닫기").assertDoesNotExist()
    }

    @Test
    fun `서버에 반영되지 않은 기록에도 업로드 전 배지를 보이지 않는다`() {
        show(ready(record().copy(syncState = SyncState.RETRY), xp = XpBadge(20)), mode = ResultScreenMode.DETAIL)

        composeRule.onNodeWithText("업로드 전", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `서버에 반영된 기록은 업로드 전 배지가 없다`() {
        show(ready(), mode = ResultScreenMode.DETAIL)

        composeRule.onNodeWithText("업로드 전", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `목표 페이스 유지 비율과 기준, 목표 거리 완주 줄을 보이고 점수나 별은 없다`() {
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
    fun `목표 거리를 못 채우면 그 줄에 실패 이유를 붙인다`() {
        show(ready(record(tracking = tracking(distanceMeters = 3_200.0, completed = false), report = report(ratio = 0.9, passed = false))))

        composeRule.onNodeWithText("실패").assertExists()
        composeRule.onNodeWithText("3.20km · 5km를 못 채웠어요").assertExists()
        composeRule
            .onNode(
                hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.GOAL_DISTANCE))),
            ).assertExists()
    }

    @Test
    fun `목표 페이스 유지가 기준 미만이면 비율 옆에 실패 이유를 붙인다`() {
        show(ready(record(report = report(ratio = 0.6, passed = false))))

        // 비율 문장이 화면 읽기용 한 문장으로 묶여 있어 태그는 합치지 않은 트리에서 찾는다.
        composeRule.onNodeWithTag(ResultTestTags.FAIL_REASON, useUnmergedTree = true).assertExists()
        composeRule
            .onNode(
                hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.check(JudgeCheckKind.GOAL_DISTANCE))),
            ).assertDoesNotExist()
    }

    @Test
    fun `줄이기는 목표 거리 완주와 목표 시간 이내 여부를 보인다`() {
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
    fun `늘리기는 고정 시간 완주와 목표 거리 이상 여부를 보인다`() {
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
    fun `늘리기에서 고정 시간을 못 채우면 목표 거리는 잴 수 없다고 보인다`() {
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
    fun `심박 보충으로 결과 화면의 수집 간격 안내가 사라진다`() {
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
    fun `워치 없이 달린 기록의 피로도 카드는 워치 안내만 보인다`() {
        show(ready(fatigue = fatigue))

        composeRule.onNodeWithText("워치를 차고 달리면 피로도를 볼 수 있어요").assertExists()
        composeRule.onNodeWithText("이번엔 피로 신호가 없었어요").assertDoesNotExist()
    }

    @Test
    fun `판정 i 버튼을 누르면 통과 기준 설명 창을 연다`() {
        show(ready())

        composeRule
            .onNode(hasTestTag(LearnRunInfoTestTags.BUTTON) and hasAnyAncestor(hasTestTag(ResultTestTags.block(ResultBlock.VERDICT))))
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("이렇게 통과 여부를 정해요").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.info(ResultInfo.VERDICT)).assertExists()
    }

    @Test
    fun `미동의 안내는 AI 자리에만 표시하고 다른 블록 순서를 유지한다`() {
        show(
            ready(aiFeedback = AiFeedbackSlot(AiFeedbackState.CONSENT_OFF, emptyList(), null)),
            ResultScreenSlots(aiFeedbackConsentNotice = { Text("설정에서 AI 피드백을 켤 수 있어요") }),
        )
        composeRule.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertExists()
        assertOrder(listOf(ResultBlock.IMPROVEMENT, ResultBlock.AI_FEEDBACK, ResultBlock.PERCEIVED_EXERTION))
    }

    @Test
    fun `감춤 상태에는 미동의 안내를 표시하지 않는다`() {
        show(
            ready(aiFeedback = AiFeedbackSlot.HIDDEN),
            ResultScreenSlots(aiFeedbackConsentNotice = { Text("설정에서 AI 피드백을 켤 수 있어요") }),
        )
        composeRule.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.AI_FEEDBACK)).assertDoesNotExist()
    }

    @Test
    fun `케이던스가 없으면 케이던스와 걸음 수가 대시로 보인다`() {
        show(ready(record(tracking = tracking(cadence = false))))

        composeRule.onAllNodesWithText("-").assertCountEquals(2)
        composeRule.onNodeWithText("5.00 km").assertExists()
    }

    @Test
    fun `판정 중이면 통과 대신 판정 중과 계산 중을 보인다`() {
        show(ready(record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = null, judgement = JudgementStatus.PENDING)))

        composeRule.onNodeWithText("판정 중").assertExists()
        composeRule.onNodeWithText("계산 중").assertExists()
        composeRule.onNodeWithText("기록 도전").assertExists()
        composeRule.onAllNodesWithText("통과").assertCountEquals(0)
        composeRule.onAllNodesWithText("실패").assertCountEquals(0)
    }

    @Test
    fun `측정 기록은 003 결과 흐름으로 넘기고 체감 강도나 저장 질문을 보이지 않는다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))), fullSlots)
        composeRule.waitForIdle()

        assertEquals(listOf(ResultFixtures.RUN_ID.toString()), openedAssessments)
        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }

    @Test
    fun `기록 상세에서 연 측정 기록은 다른 기록 상세와 같은 카드로 그리고 003으로 넘기지 않는다`() {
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
        // AI 피드백이 없으면 코치 카드에 그릴 것이 없어 카드째 빠진다(T157).
        composeRule.onNodeWithTag(ResultTestTags.COACH).assertDoesNotExist()
        assertTrue(openedAssessments.isEmpty())
    }

    @Test
    fun `기록 유지·도전은 AI 피드백이 없어도 고칠 점이 있는 코치 카드를 그린다`() {
        show(ready(record()), ResultScreenSlots(), ResultScreenMode.DETAIL)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ResultTestTags.COACH).assertExists()
    }

    @Test
    fun `hold가 있는 짧은 기록은 통과 대신 저장할까요를 묻는다`() {
        show(ready(shortRun, held = true))

        composeRule.onNodeWithText("이 러닝을 저장할까요?").assertExists()
        composeRule.onNodeWithText("저장").assertExists()
        composeRule.onNodeWithText("버리기").assertExists()
        composeRule.onNodeWithTag(ResultTestTags.VERDICT).assertDoesNotExist()
        listOf(ResultBlock.PACE_FLOW, ResultBlock.FATIGUE, ResultBlock.PERCEIVED_EXERTION)
            .forEach { composeRule.onNodeWithTag(ResultTestTags.block(it)).assertDoesNotExist() }
    }

    @Test
    fun `기록 상세에서는 hold가 있어도 묻지 않고 판정하지 않았다고만 보인다`() {
        show(ready(shortRun, held = true), mode = ResultScreenMode.DETAIL)

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("달린 거리가 0.5km가 안 돼 판정하지 않았어요").assertExists()
    }

    @Test
    fun `hold가 풀린 뒤 복원된 화면에는 저장할까요가 없다`() {
        show(ready(shortRun, held = false))

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("달린 거리가 0.5km가 안 돼 판정하지 않았어요").assertExists()
    }

    @Test
    fun `이미 반영된 기록에서 버리기를 고르면 판정 없이 보관 문구를 보인다`() {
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
    fun `워치만 짧은 기록은 버리기 뒤에도 지우지 않고 판정 없이 보관 문구를 보인다`() {
        show(ready(watchShort, held = false, answer = ShortRunAnswer.DISCARD_KEPT))

        composeRule.onAllNodesWithText("이 러닝을 저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithText("판정 없이 보관", substring = true).assertExists()
    }

    @Test
    fun `테스트 환경의 경로 블록은 RouteCanvas로 그린다`() {
        show(ready())

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assertExists()
    }

    @Test
    fun `자리 모델이 비어도 나머지 순서는 그대로다`() {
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
    fun `비교 대상 축하는 결과 화면에 보이지 않는다`() {
        show(ready(celebration = MilestoneForRun("marathon", "마라톤", 42_195.0, null)))

        composeRule.onAllNodes(hasText("마라톤", substring = true)).assertCountEquals(0)
    }

    // 2026-11-17 코드 리뷰(S15P31E104-661): 큰 숫자 옆 실패 이유 태그가 좁은 폭·큰 글씨에서 잘리거나 카드 밖으로 넘치지 않는다.
    // 실제 글자 폭으로 재야 해서 NATIVE 그래픽으로 돌린다.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `좁은 폭과 큰 글씨에서도 비율 옆 실패 이유 태그가 잘리지 않고 카드 안에 있다`() {
        showNarrow(ready(record(report = report(ratio = 0.69, passed = false))), width = 280.dp, fontScale = 2f)

        val card = composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.VERDICT)).getUnclippedBoundsInRoot()
        val tag =
            composeRule
                .onNode(
                    hasTestTag(ResultTestTags.FAIL_REASON) and hasAnyAncestor(hasTestTag(ResultTestTags.block(ResultBlock.VERDICT))),
                    useUnmergedTree = true,
                ).getUnclippedBoundsInRoot()
        assertTrue("태그가 카드 밖으로 넘쳤다: $tag / $card", tag.right <= card.right && tag.left >= card.left)

        val layouts = mutableListOf<TextLayoutResult>()
        failReasonText()
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(layouts)
        val layout = layouts.single()
        // hasVisualOverflow는 Robolectric 글꼴 줄 높이 때문에 참으로 나올 수 있어 보지 않는다. 폭이 모자라면 말줄임으로 드러난다.
        assertFalse("실패 이유 글자가 말줄임됐다", layout.isLineEllipsized(layout.lineCount - 1))
        // 화면 읽기는 그대로 한 문장이다.
        composeRule.onNodeWithText("목표 페이스 유지 69% · 70% 이상 · 실패 이유").assertExists()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `보통 글씨에서는 실패 이유 태그가 큰 숫자와 같은 줄에 있다`() {
        showNarrow(ready(record(report = report(ratio = 0.69, passed = false))), width = 360.dp, fontScale = 1f)

        val number =
            composeRule
                .onNode(hasText("69%") and hasAnyAncestor(hasTestTag(ResultTestTags.block(ResultBlock.VERDICT))), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
        val tag = composeRule.onNodeWithTag(ResultTestTags.FAIL_REASON, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("태그가 다음 줄로 내려갔다: $tag / $number", tag.top < number.bottom && tag.left >= number.right)
    }

    // 판정 중에는 비율 줄이 비어 있고, 상태는 제목 줄 "판정 중" 태그 하나로 읽힌다(비율 줄에서 같은 말을 또 읽지 않는다).
    @Test
    fun `판정 중에는 판정 중을 한 번만 읽는다`() {
        show(ready(record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = null, judgement = JudgementStatus.PENDING)))

        composeRule.onAllNodesWithText("판정 중").assertCountEquals(1)
        composeRule.onNodeWithTag(ResultTestTags.VERDICT).assertExists()
    }
}
