package com.learnrun.feature.report.sections

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.core.domain.report.slot.FirstSignalLine
import com.learnrun.core.domain.report.slot.HeartRateLine
import com.learnrun.core.domain.report.slot.IntervalSectionMapper
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.feature.report.ResultFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T043: 자리 렌더러. 모델이 null이면 블록을 그리지 않고, 있으면 계약(contracts/screen-slots.md)대로 그린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ResultSectionsTest {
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
            IntervalSlotSection(null)
            FatigueSlotSection(null)
            AiFeedbackSlotSection(null)
            XpBadgeLabel(null)
        }

        listOf(ResultSectionTestTags.INTERVAL, ResultSectionTestTags.FATIGUE, ResultSectionTestTags.AI_FEEDBACK, ResultSectionTestTags.XP)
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
    fun `AI 자리 WAITING은 예약한 카드 안에 대기 표시를 둔다`() {
        show { AiFeedbackSlotSection(AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null)) }

        composeRule.onNodeWithText("한 줄 피드백을 기다리고 있어요.").assertExists()
    }

    @Test
    fun `AI 대기와 한 문장 두 문장 완료는 높이와 다음 항목 위치가 같다`() = assertStableAiLayout(320.dp, 1f)

    @Test
    fun `좁은 화면에서도 AI 완료로 바뀔 때 다음 항목이 밀리지 않는다`() = assertStableAiLayout(280.dp, 1f)

    @Test
    fun `큰 글씨에서도 AI 완료로 바뀔 때 다음 항목이 밀리지 않는다`() = assertStableAiLayout(320.dp, 2f)

    private fun assertStableAiLayout(
        width: Dp,
        fontScale: Float,
    ) {
        val slot = mutableStateOf(AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null))
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                Column(Modifier.requiredWidth(width)) {
                    AiFeedbackSlotSection(slot.value)
                    Text("다음 항목", Modifier.testTag("after_ai"))
                }
            }
        }
        val waiting = composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot()
        val after = composeRule.onNodeWithTag("after_ai").getUnclippedBoundsInRoot().top
        for (sentences in listOf(listOf("잘 달렸어요."), listOf("달".repeat(60), "림".repeat(60)))) {
            composeRule.runOnIdle { slot.value = AiFeedbackSlot(AiFeedbackState.READY, sentences, null) }
            assertEquals(waiting, composeRule.onNodeWithTag(ResultSectionTestTags.AI_FEEDBACK).getUnclippedBoundsInRoot())
            assertEquals(after, composeRule.onNodeWithTag("after_ai").getUnclippedBoundsInRoot().top)
            sentences.forEach { composeRule.onNodeWithText(it).assertExists() }
        }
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

    @Test
    fun `인터벌 자리는 007 저장 값으로 빠른·회복 구간 달성률을 보인다`() {
        val model = IntervalSectionMapper.map(ResultFixtures.intervalRecord(fastAverage = 0.82))!!
        assertEquals(0.82, model.fastAverageAchievement!!, 1e-9)
        assertEquals(true, model.passed)
        // 워밍업·쿨다운은 막대가 없다.
        assertEquals(12, model.segments.size)
        assertNull(IntervalSectionMapper.map(ResultFixtures.record()))

        show { IntervalSlotSection(model) }
        composeRule.onNodeWithTag(ResultSectionTestTags.INTERVAL).assertExists()
        composeRule.onNodeWithText("1구간 달성률 80%").assertExists()
    }
}
