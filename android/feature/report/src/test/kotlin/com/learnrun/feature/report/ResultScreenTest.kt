package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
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
import com.learnrun.core.designsystem.route.RouteCanvasTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T027: 결과 화면 블록 순서(FR-008), 판정 줄 문구, 측정 안 됨, 판정 중, 측정 넘김, 짧은 기록 질문, 경로 블록, 빈 자리.
// 같은 내용의 기기 테스트는 androidTest/ResultScreenTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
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
    fun `목표 달성과 스테이지 실패를 구분하고 이동 시간과 총 시간을 함께 보인다`() {
        val base = record(axis = Axis.DURATION, report = report(passed = false))
        val run =
            base.copy(
                goalSnapshot =
                    base.goalSnapshot.copy(
                        goal =
                            com.learnrun.core.domain.model
                                .Goal(Axis.DURATION, durationMs = 600_000),
                    ),
                tracking =
                    base.tracking.copy(
                        movingMs = 600_000,
                        maxContinuousMovingMs = 600_000,
                        elapsedMs = 620_000,
                        endedAt = base.startedAt.plusSeconds(620),
                        trackingEndReason = com.learnrun.core.domain.model.run.TrackingEndReason.GOAL,
                    ),
            )
        show(ready(run))
        composeRule.onNodeWithText("목표 시간 10:00 · 달성").assertExists()
        composeRule.onNodeWithText("목표에 인정된 시간 10:00").assertExists()
        composeRule.onNodeWithText("총 소요 시간 10:20 · 멈춤·일시정지 포함").assertExists()
        composeRule.onNodeWithText("목표를 달성해 러닝을 마쳤어요").assertExists()
    }

    @Test
    fun `시간 목표 미달과 멈춤·일시정지 시간을 저장값대로 보인다`() {
        val base = record(axis = Axis.DURATION, report = report(passed = false))
        val run =
            base.copy(
                goalSnapshot =
                    base.goalSnapshot.copy(
                        goal =
                            com.learnrun.core.domain.model
                                .Goal(Axis.DURATION, durationMs = 1_200_000),
                    ),
                tracking =
                    tracking(movingMs = 600_000, completed = false).copy(
                        maxContinuousMovingMs = 600_000,
                        elapsedMs = 900_000,
                        endedAt = base.startedAt.plusSeconds(900),
                        pauses =
                            listOf(
                                com.learnrun.core.domain.model.run.Pause(
                                    base.startedAt.plusSeconds(300),
                                    base.startedAt.plusSeconds(600),
                                    com.learnrun.core.domain.model.run.PauseKind.MANUAL,
                                ),
                            ),
                    ),
            )
        show(ready(run))
        composeRule.onNodeWithText("목표 시간 20:00 · 미달").assertExists()
        composeRule.onNodeWithText("목표에 인정된 시간 10:00").assertExists()
        composeRule.onNodeWithText("총 소요 시간 15:00 · 멈춤·일시정지 포함").assertExists()
        composeRule.onNodeWithText("멈춤·일시정지 5:00").assertExists()
    }

    @Test
    fun `거리 목표는 미달과 정보 없음을 구분하고 멈춤이 없으면 멈춤 줄을 숨긴다`() {
        val unmet = record(tracking = tracking(distanceMeters = 3_200.0, completed = false))
        show(ready(unmet))
        composeRule.onNodeWithText("목표 거리 5.00km · 미달").assertExists()
        composeRule.onNodeWithText("목표에 인정된 거리 3.20km").assertExists()
        composeRule.onAllNodes(hasText("멈춤·일시정지 ", substring = true).and(!hasText("포함", substring = true))).assertCountEquals(0)
    }

    @Test
    fun `완료 여부가 없는 옛 거리 기록은 정보 없음으로 보인다`() {
        show(ready(record(tracking = tracking(completed = null))))
        composeRule.onNodeWithText("목표 거리 5.00km · 정보 없음").assertExists()
    }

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
    fun `블록은 판정 줄부터 축하·카드·자세히 보기까지 FR-008 순서다`() {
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
    fun `목표보다 느려지지 않은 시간과 기준을 함께 보이고 점수나 별은 없다`() {
        show(ready(record(report = report(ratio = 0.88, passed = true))))

        composeRule.onNodeWithText("통과").assertExists()
        composeRule.onNodeWithText("목표보다 느려지지 않은 시간 88% · 기준 70%").assertExists()
        composeRule.onAllNodes(hasText("점수", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("★", substring = true)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("별", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `케이던스가 없으면 케이던스와 걸음 수가 측정 안 됨이다`() {
        show(ready(record(tracking = tracking(cadence = false))))

        composeRule.onAllNodesWithText("측정 안 됨").assertCountEquals(2)
        composeRule.onNodeWithText("5.00 km").assertExists()
    }

    @Test
    fun `판정 중이면 통과 대신 판정 중과 실측 기록 계산 중을 보인다`() {
        show(ready(record(kind = RunKind.CHALLENGE, axis = Axis.RECORD, report = null, judgement = JudgementStatus.PENDING)))

        composeRule.onNodeWithText("판정 중").assertExists()
        composeRule.onNodeWithText("계산 중").assertExists()
        composeRule.onAllNodesWithText("통과").assertCountEquals(0)
        composeRule.onAllNodesWithText("실패").assertCountEquals(0)
    }

    @Test
    fun `측정 기록은 003 결과 흐름으로 넘기고 체감 강도나 저장 질문을 보이지 않는다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))), fullSlots)
        composeRule.waitForIdle()

        assertEquals(listOf(ResultFixtures.RUN_ID.toString()), openedAssessments)
        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }

    @Test
    fun `hold가 있는 짧은 기록은 통과 대신 저장할까요를 묻는다`() {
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
    fun `hold가 풀린 뒤 복원된 화면에는 저장할까요가 없다`() {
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
    fun `이미 반영된 기록에서 버리기를 고르면 판정 없이 보관 문구를 보인다`() {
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
    fun `워치만 짧은 기록은 버리기 뒤에도 지우지 않고 판정 없이 보관 문구를 보인다`() {
        show(ready(watchShort, held = false, answer = ShortRunAnswer.DISCARD_KEPT))

        composeRule.onAllNodesWithText("저장할까요?").assertCountEquals(0)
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
    fun `비교 대상 축하는 맨 아래 블록에 대상 이름으로 보이고 보인 뒤 한 번 알린다`() {
        show(ready(celebration = MilestoneForRun("marathon", "마라톤", 42_195.0, null)))

        composeRule.onNodeWithTag(ResultTestTags.CELEBRATION).assertExists()
        composeRule.onNodeWithText("지금까지 모두 마라톤만큼 달렸어요.").assertExists()
        composeRule.waitForIdle()
        assertEquals(1, celebrationShown)
    }

    @Test
    fun `축하 대상이 없으면 축하 블록이 없다`() {
        show(ready())

        composeRule.onNodeWithTag(ResultTestTags.CELEBRATION).assertDoesNotExist()
        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.FOOTER)).assertDoesNotExist()
        assertEquals(0, celebrationShown)
    }
}
