package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.feature.report.ResultFixtures.ready
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// T048·T148: 체감 강도 5단계(FR-014~015). 한 번 고르면 바꿀 수 없어 고른 값만 보인다(2026-11-16).
// 같은 내용을 test/PerceivedExertionTest.kt에서 Robolectric으로 돌린다.
@RunWith(AndroidJUnit4::class)
class PerceivedExertionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val saved = mutableListOf<Int>()
    private var closed = 0
    private var current: ResultUiState? = null

    // 고르면 ViewModel처럼 저장하고, Room이 바뀐 것처럼 상태의 체감 강도를 바꾼다.
    private fun show(initial: ResultUiState) {
        composeRule.setContent {
            var state by remember { mutableStateOf(initial) }
            current = state
            LearnRunTheme(darkTheme = false) {
                ResultScreen(
                    state = state,
                    onKeep = {},
                    onDiscard = {},
                    onClose = { closed++ },
                    onOpenAssessment = {},
                    onPerceivedExertion = { level ->
                        saved += level
                        state = (state as ResultUiState.Ready).copy(perceivedExertion = level)
                    },
                )
            }
        }
    }

    private fun option(level: Int) = composeRule.onNodeWithTag(PerceivedExertionTestTags.option(level))

    @Test
    fun `힘들어요를_누르면_4를_저장하고_고른_키만_눌린_채_나머지_키는_누를_수_없다`() {
        show(ready())

        composeRule.onNodeWithText("얼마나 힘들었나요?").assertExists()
        listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요").forEach { composeRule.onNodeWithText(it).assertExists() }
        (1..5).forEach { option(it).assertIsNotSelected() }

        composeRule.onNodeWithText("힘들어요").performScrollTo().performClick()

        assertEquals(listOf(4), saved)
        composeRule.onNodeWithTag(PerceivedExertionTestTags.CHOSEN).assertIsSelected().assertTextEquals("4", "힘들어요")
        listOf(1, 2, 3, 5).forEach { option(it).assertIsNotSelected().assertIsNotEnabled() }
    }

    @Test
    fun `이미_고른_기록은_고른_키만_눌린_채_보이고_다시_고를_수_없다`() {
        show(ready(record(report = report(perceivedExertion = 3))))

        composeRule
            .onNodeWithTag(PerceivedExertionTestTags.CHOSEN)
            .performScrollTo()
            .assertIsSelected()
            .assertTextEquals("3", "적당해요")
        composeRule.onAllNodesWithText("얼마나 힘들었나요?").assertCountEquals(0)
        listOf(1, 2, 4, 5).forEach { option(it).assertIsNotSelected().assertIsNotEnabled() }
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `고르지_않고_닫으면_저장하지_않고_체감_강도는_비어_있다`() {
        show(ready())

        composeRule.onNodeWithTag(ResultTestTags.CLOSE).performScrollTo().performClick()

        assertEquals(1, closed)
        assertTrue(saved.isEmpty())
        assertNull((current as ResultUiState.Ready).perceivedExertion)
    }

    @Test
    fun `측정_기록은_무효든_유효든_체감_강도_블록이_없다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
        composeRule.onAllNodesWithText("얼마나 힘들었나요?").assertCountEquals(0)
    }

    @Test
    fun `종료_처리가_report를_쓰기_전에는_체감_강도를_묻지_않는다`() {
        show(ready(record(report = null)))

        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }
}
