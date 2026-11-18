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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T048·T148: 체감 강도 5단계(FR-014~015). 한 번 고르면 바꿀 수 없어 고른 값만 보인다(2026-11-16). 기기 테스트는 androidTest/PerceivedExertionTest.kt이고, 에뮬레이터가 없어 여기 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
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
    fun `힘들어요를 누르면 4를 저장하고 고른 키만 눌린 채 나머지 키는 누를 수 없다`() {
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
    fun `이미 고른 기록은 고른 키만 눌린 채 보이고 다시 고를 수 없다`() {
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
    fun `고르지 않고 닫으면 저장하지 않고 체감 강도는 비어 있다`() {
        show(ready())

        composeRule.onNodeWithTag(ResultTestTags.CLOSE).performScrollTo().performClick()

        assertEquals(1, closed)
        assertTrue(saved.isEmpty())
        assertNull((current as ResultUiState.Ready).perceivedExertion)
    }

    @Test
    fun `측정 기록은 무효든 유효든 체감 강도 블록이 없다`() {
        show(ready(record(kind = RunKind.ASSESSMENT, report = report(ratio = null, passed = null))))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
        composeRule.onAllNodesWithText("얼마나 힘들었나요?").assertCountEquals(0)
    }

    @Test
    fun `종료 처리가 report를 쓰기 전에는 체감 강도를 묻지 않는다`() {
        show(ready(record(report = null)))

        composeRule.onNodeWithTag(ResultTestTags.block(ResultBlock.PERCEIVED_EXERTION)).assertDoesNotExist()
    }
}
