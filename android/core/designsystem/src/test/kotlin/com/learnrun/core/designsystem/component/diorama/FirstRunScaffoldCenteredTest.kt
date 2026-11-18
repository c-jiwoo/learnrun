package com.learnrun.core.designsystem.component.diorama

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// FirstRunScaffold의 가운데 칸(S15P31E104-645). 남는 공간이 없거나 아래 버튼이 스크롤 밖에 고정돼도
// 가운데 칸은 제목 아래 lg 간격 이상 떨어져 그려지고, 버튼과 겹치지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h640dp")
class FirstRunScaffoldCenteredTest {
    @get:Rule val compose = createComposeRule()

    private fun show(bottomBarInScroll: Boolean) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                FirstRunScaffold(
                    scene = FirstRunScene.FREQUENCY,
                    bottomBarInScroll = bottomBarInScroll,
                    bottomBar = { Text("다음", Modifier.testTag(BUTTON)) },
                    centered = { Text("가운데", Modifier.testTag(CENTERED)) },
                ) {
                    Text("제목", Modifier.testTag(TITLE))
                }
            }
        }
    }

    private fun gapBelowTitle(): Float {
        val title = compose.onNodeWithTag(TITLE).getUnclippedBoundsInRoot()
        val centered = compose.onNodeWithTag(CENTERED).getUnclippedBoundsInRoot()
        return (centered.top - title.bottom).value
    }

    @Test
    fun `버튼을 내용 끝에 두면 가운데 칸은 제목 아래에 있고 버튼은 그 아래에 닿는다`() {
        show(bottomBarInScroll = true)

        assertTrue("제목 아래 간격 ${gapBelowTitle()}", gapBelowTitle() >= MIN_GAP)
        compose.onNodeWithTag(BUTTON).performScrollTo().assertIsDisplayed()
        val centered = compose.onNodeWithTag(CENTERED).getUnclippedBoundsInRoot()
        val button = compose.onNodeWithTag(BUTTON).getUnclippedBoundsInRoot()
        assertTrue("가운데 ${centered.bottom} / 버튼 ${button.top}", button.top > centered.bottom)
    }

    @Test
    fun `버튼을 화면 아래에 고정해도 가운데 칸은 제목 아래 lg 간격에 그려진다`() {
        show(bottomBarInScroll = false)

        assertTrue("제목 아래 간격 ${gapBelowTitle()}", gapBelowTitle() >= MIN_GAP)
        compose.onNodeWithTag(CENTERED).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(BUTTON).assertIsDisplayed()
    }

    private companion object {
        const val TITLE = "title"
        const val CENTERED = "centered"
        const val BUTTON = "button"

        // 제목 칸과 가운데 칸 사이 lg(16dp). 제목 칸 아래 여백은 없다.
        val MIN_GAP = 16.dp.value
    }
}
