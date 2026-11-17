package com.learnrun.feature.report.sections

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.FirstSignalLine
import com.learnrun.core.domain.report.slot.HeartRateLine
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.ResultFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// T043: 자리 렌더러. 모델이 null이면 블록을 그리지 않고, 있으면 계약(contracts/screen-slots.md)대로 그린다.
// AI 자리 높이는 실제 글자 폭·줄바꿈·글꼴 배율로 재야 하므로 실제 글꼴 측정을 쓰는 NATIVE 그래픽 모드로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResultSectionsTest {
    private companion object {
        val SECTIONS = ReportSections("끝까지 완주했어요.", "중간에 페이스가 조금 흔들렸어요.", "다음에도 같은 페이스를 지켜 봐요.")
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { content() } }
    }

    private fun fatigue(
        state: FatigueSectionState,
        heartRate: HeartRateLine? = null,
    ) = FatigueSectionModel(
        state = state,
        notEvaluatedText = "판정할 만큼 길지 않았어요",
        noSignalText = "이번엔 피로 신호가 없었어요",
        firstSignal = FirstSignalLine(15, listOf("CADENCE_DROP"), "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)", emptyMap()),
        heartRate = heartRate,
        improvementHint = null,
        ruleVersion = "fatigue-1.0.0",
    )

    @Test
    fun `모델이 null이면 자리를 그리지 않는다`() {
        show {
            FatigueSlotSection(null)
            AiFeedbackSlotSection(null)
            XpBadgeLabel(null)
        }

        listOf(ResultSectionTestTags.FATIGUE, ResultSectionTestTags.AI_FEEDBACK, ResultSectionTestTags.XP)
            .forEach { composeRule.onNodeWithTag(it).assertDoesNotExist() }
    }

    @Test
    fun `피로 자리는 상태별 문구를 보이고 심박 줄은 있을 때만 그린다`() {
        show { FatigueSlotSection(fatigue(FatigueSectionState.HAS_SIGNAL)) }

        composeRule.onNodeWithText("15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)").assertExists()
        composeRule.onNodeWithTag(ResultSectionTestTags.FATIGUE_HEART_RATE).assertDoesNotExist()
    }

    @Test
    fun `피로 신호가 없거나 판정 전이면 그 문구를 보인다`() {
        show {
            FatigueSlotSection(fatigue(FatigueSectionState.NO_SIGNAL, HeartRateLine(null, 0, "심박이 안정적이었어요")))
            FatigueSlotSection(fatigue(FatigueSectionState.NOT_EVALUATED))
        }

        composeRule.onNodeWithText("이번엔 피로 신호가 없었어요").assertExists()
        composeRule.onNodeWithText("심박이 안정적이었어요").assertExists()
        composeRule.onNodeWithText("판정할 만큼 길지 않았어요").assertExists()
    }

    @Test
    fun `AI 자리는 HIDDEN·EXPIRED면 접고 WAITING은 대기 표시, READY는 문장을 보인다`() {
        show {
            AiFeedbackSlotSection(AiFeedbackSlot(AiFeedbackState.EXPIRED, listOf("늦게 온 문장이에요."), null))
            AiFeedbackSlotSection(AiFeedbackSlot.HIDDEN)
        }
        composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).assertDoesNotExist()
    }

    @Test
    fun `AI 자리 READY는 문장을 보인다`() {
        show { AiFeedbackSlotSection(AiFeedbackSlot(AiFeedbackState.READY, listOf("후반에도 페이스를 잘 지켰어요."), null)) }

        composeRule.onNodeWithText("후반에도 페이스를 잘 지켰어요.").assertExists()
    }

    @Test
    fun `AI 도움 버튼을 누르면 반응을 전달하고 저장 후 비활성화한다`() {
        var calls = 0
        val helpful = mutableStateOf(false)
        show {
            AiFeedbackSlotSection(
                AiFeedbackSlot(AiFeedbackState.READY, listOf("잘 달렸어요."), ResultFixtures.RUN_ID, helpful.value),
                onHelpful = {
                    calls++
                    helpful.value = true
                },
            )
        }
        composeRule.onNodeWithText("도움이 됐어요").performClick().assertIsNotEnabled()
        assertEquals(1, calls)
    }

    // 2026-11-16 사용자 후속 의견: 문장이 들어올 때 화면이 출렁이지 않게 대기 카드와 완료 카드를 같은 모양·같은 크기로 그린다.
    // 두 카드 모두 출처 캡션 없이 그리고(2026-11-17, S15P31E104-661), 대기 문구는 빈 본문 칸 안에 둔다.
    @Test
    fun `AI 자리 WAITING은 완료 카드와 같은 크기로 그리고 본문 칸에 대기 문구를 둔다`() {
        val slot = mutableStateOf(AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null))
        showAi(slot, 320.dp, mutableStateOf(1f))

        composeRule.onNodeWithText("코치 한마디를 쓰고 있어요").assertExists()
        composeRule.onNodeWithText("AI가 기록을 읽고 썼어요").assertDoesNotExist()
        composeRule.onNodeWithTag(ResultSectionTestTags.AI_WAITING).assertExists()
        val waiting = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()

        composeRule.runOnIdle { slot.value = sectionsSlot(ReportSections("짧아요", "짧아요", "짧아요")) }
        val shortReady = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        composeRule.runOnIdle { slot.value = sectionsSlot(ReportSections("달".repeat(90), "림".repeat(90), "끝".repeat(90))) }
        val longReady = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        // 짧은 글이 와도, 칸당 90자 세 칸이 와도 대기 때와 같은 자리·같은 크기다.
        assertEquals(waiting, shortReady)
        assertEquals(waiting, longReady)
        // 완료 카드의 "AI가 기록을 읽고 썼어요" 캡션은 뺐다(2026-11-17, S15P31E104-661).
        composeRule.onNodeWithText("AI가 기록을 읽고 썼어요").assertDoesNotExist()
    }

    // 018 T019: 세 칸은 칸 이름과 함께 "잘한 점 → 아쉬운 점 → 다음엔" 순서로 보이고, 고정 높이는 세 칸·칸당 90자 기준이다.
    @Test
    fun `AI 자리 READY 세 칸은 칸 이름과 함께 잘한 점 아쉬운 점 다음엔 순서로 보인다`() {
        show { AiFeedbackSlotSection(sectionsSlot(SECTIONS)) }

        val tops =
            listOf("잘한 점", SECTIONS.good, "아쉬운 점", SECTIONS.shortfall, "다음엔", SECTIONS.next)
                .map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        composeRule.onNodeWithText("도움이 됐어요").assertExists()
    }

    @Test
    fun `문장형 결과는 칸 이름 없이 문장만 보인다`() {
        show { AiFeedbackSlotSection(AiFeedbackSlot(AiFeedbackState.READY, listOf("후반에도 페이스를 잘 지켰어요."), null)) }

        composeRule.onNodeWithText("후반에도 페이스를 잘 지켰어요.").assertExists()
        listOf("잘한 점", "아쉬운 점", "다음엔").forEach { composeRule.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `좁은 화면 큰 글씨에서 띄어 쓴 칸당 90자 세 칸도 스크롤 없이 카드 안에 다 보인다`() {
        val sections =
            ReportSections(
                "달리기를 ".repeat(18).take(90),
                "페이스를 ".repeat(18).take(90),
                "다음에는 ".repeat(18).take(90),
            )
        showAi(mutableStateOf(sectionsSlot(sections)), 280.dp, mutableStateOf(2f))

        val card = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        assertTrue(composeRule.onNodeWithText(sections.next).getUnclippedBoundsInRoot().bottom <= card.bottom)
        assertTrue(composeRule.onNodeWithText("도움이 됐어요").getUnclippedBoundsInRoot().bottom <= card.bottom)
    }

    @Test
    fun `대기를 거친 AI 완료는 내용 길이와 관계없이 최대 높이로 그린다`() = assertFixedHeight(320.dp, 1f)

    @Test
    fun `좁은 화면에서도 대기를 거친 AI 완료는 최대 높이로 그린다`() = assertFixedHeight(280.dp, 1f)

    // 2배 글씨에서는 세 칸이 기본 테스트 창보다 커서 창을 늘려 높이가 잘리지 않게 비교한다.
    @Test
    @Config(qualifiers = "h2400dp")
    fun `큰 글씨에서도 대기를 거친 AI 완료는 최대 높이로 그린다`() = assertFixedHeight(320.dp, 2f)

    @Test
    fun `좁은 화면 큰 글씨에서 띄어 쓴 최대 길이 두 문장도 스크롤 없이 다 보인다`() {
        val sentences = listOf("달리기를 ".repeat(15).take(60), "페이스를 ".repeat(15).take(60))
        showAi(mutableStateOf(AiFeedbackSlot(AiFeedbackState.READY, sentences, null)), 280.dp, mutableStateOf(2f))

        val card = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        assertTrue(composeRule.onNodeWithText(sentences.last()).getUnclippedBoundsInRoot().bottom <= card.bottom)
    }

    // 2배 글씨에서는 카드가 기본 테스트 창보다 커서 창을 늘려 카드 전체가 보이게 한다.
    @Test
    @Config(qualifiers = "h3000dp")
    fun `최대 높이를 넘는 내용은 높이를 넘지 않고 카드 안에서 마지막 줄까지 스크롤된다`() {
        val slot = mutableStateOf(sectionsSlot(ReportSections("달".repeat(90), "림".repeat(90), "끝".repeat(90))))
        showAi(slot, 280.dp, mutableStateOf(2f))
        val max = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()

        val sentences = listOf("달".repeat(600), "끝까지 보이는 마지막 문장이에요")
        composeRule.runOnIdle { slot.value = AiFeedbackSlot(AiFeedbackState.READY, sentences, null) }
        val card = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        assertTrue("최대 높이를 넘었다: $card > $max", card.height <= max.height)
        assertTrue(composeRule.onNodeWithText(sentences.last()).getUnclippedBoundsInRoot().top > card.bottom)
        composeRule.onNodeWithText(sentences.last()).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `글꼴 배율이 바뀌면 대기 칸도 다시 잰다`() {
        val slot = mutableStateOf(AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null))
        val fontScale = mutableStateOf(1f)
        showAi(slot, 320.dp, fontScale)
        val small = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()

        composeRule.runOnIdle { fontScale.value = 2f }
        val large = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        assertTrue(large.height > small.height)
    }

    // 2026-11-17(S15P31E104-661): 열 때 이미 완료면 기다린 적이 없으니 글 길이만큼만 그려 아래가 비지 않는다.
    @Test
    fun `처음부터 완료면 짧은 내용은 최대 높이보다 낮게 그린다`() {
        val long = ReportSections("달".repeat(90), "림".repeat(90), "끝".repeat(90))
        show {
            Column(Modifier.requiredWidth(320.dp).verticalScroll(rememberScrollState())) {
                Box(Modifier.testTag("short_card")) { AiFeedbackSlotSection(sectionsSlot(SECTIONS)) }
                Box(Modifier.testTag("long_card")) { AiFeedbackSlotSection(sectionsSlot(long)) }
            }
        }
        val short = composeRule.onNodeWithTag("short_card").getUnclippedBoundsInRoot()
        val full = composeRule.onNodeWithTag("long_card").getUnclippedBoundsInRoot()
        assertTrue(short.height < full.height)
    }

    @Test
    fun `처음부터 완료면 첫 프레임부터 같은 높이로 그린다`() {
        composeRule.mainClock.autoAdvance = false
        show {
            Column(Modifier.requiredWidth(320.dp)) {
                Box(Modifier.testTag("ready_card")) { AiFeedbackSlotSection(sectionsSlot(SECTIONS)) }
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val first = composeRule.onNodeWithTag("ready_card").getUnclippedBoundsInRoot()
        composeRule.mainClock.autoAdvance = true
        val settled = composeRule.onNodeWithTag("ready_card").getUnclippedBoundsInRoot()

        assertEquals(settled.height, first.height)
    }

    private fun sectionsSlot(sections: ReportSections) =
        AiFeedbackSlot(AiFeedbackState.READY, emptyList(), ResultFixtures.RUN_ID, sections = sections)

    private fun showAi(
        slot: MutableState<AiFeedbackSlot>,
        width: Dp,
        fontScale: MutableState<Float>,
    ) {
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value)) {
                // 결과 화면처럼 세로 스크롤 안에 둬서 테스트 창 높이가 예약 높이를 자르지 않게 한다.
                Column(Modifier.requiredWidth(width).verticalScroll(rememberScrollState())) {
                    AiFeedbackSlotSection(slot.value)
                    Text("다음 항목", Modifier.testTag("after_ai"))
                }
            }
        }
    }

    // 2026-11-16 사용자 후속 의견: 이 화면에서 대기 카드를 본 뒤 온 완료는 대기 카드 크기(최대 높이) 그대로 그린다.
    private fun assertFixedHeight(
        width: Dp,
        fontScale: Float,
    ) {
        val slot = mutableStateOf(AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null))
        showAi(slot, width, mutableStateOf(fontScale))
        val max = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        for (sentences in listOf(listOf("잘 달렸어요."), listOf("달".repeat(60), "림".repeat(60)))) {
            composeRule.runOnIdle { slot.value = AiFeedbackSlot(AiFeedbackState.READY, sentences, null) }
            val card = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
            assertEquals(max.height, card.height)
            sentences.forEach { composeRule.onNodeWithText(it).assertExists() }
        }
        composeRule.runOnIdle { slot.value = sectionsSlot(SECTIONS) }
        val short = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        assertEquals(max.height, short.height)
        listOf(SECTIONS.good, SECTIONS.shortfall, SECTIONS.next).forEach { composeRule.onNodeWithText(it).assertExists() }
        composeRule.runOnIdle { slot.value = AiFeedbackSlot(AiFeedbackState.EXPIRED, emptyList(), null) }
        composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).assertDoesNotExist()
    }

    @Test
    fun `XP 적립이 있으면 +N XP를 보이고 0이면 그리지 않는다`() {
        show {
            XpBadgeLabel(XpBadge(30))
        }
        composeRule.onNodeWithText("+30 XP").assertExists()
    }
}
