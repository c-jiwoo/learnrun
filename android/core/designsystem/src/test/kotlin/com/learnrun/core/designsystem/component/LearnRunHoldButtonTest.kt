package com.learnrun.core.designsystem.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-575: 종료 키를 짧게 누르면 끝내지 않고 길게 눌러야 한다는 안내를 잠깐 띄운다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunHoldButtonTest {
    @get:Rule val compose = createComposeRule()

    private var completed = 0

    private fun show(hint: String?) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunHoldButton(
                    icon = R.drawable.ic_lucide_square,
                    contentDescription = "길게 눌러 종료",
                    holdMillis = 1_500,
                    onHoldComplete = { completed++ },
                    modifier = Modifier.testTag(BUTTON),
                    releaseHint = hint,
                )
            }
        }
    }

    @Test
    fun `짧게 누르면 끝내지 않고 안내를 띄웠다가 지운다`() {
        show("길게 눌러 끝내요")

        compose.onNodeWithTag(BUTTON).performTouchInput {
            down(center)
            advanceEventTime(100)
            up()
        }

        compose.onNodeWithText("길게 눌러 끝내요").assertIsDisplayed()
        assertEquals(0, completed)
        compose.mainClock.advanceTimeBy(2_500)
        compose.onNodeWithTag(LearnRunHoldButtonTags.HINT).assertDoesNotExist()
    }

    @Test
    fun `안내 문구가 없으면 짧게 눌러도 아무것도 띄우지 않는다`() {
        show(null)

        compose.onNodeWithTag(BUTTON).performTouchInput {
            down(center)
            advanceEventTime(100)
            up()
        }

        compose.onNodeWithTag(LearnRunHoldButtonTags.HINT).assertDoesNotExist()
        assertEquals(0, completed)
    }

    @Test
    fun `끝까지 누르면 끝내고 안내를 띄우지 않는다`() {
        show("길게 눌러 끝내요")

        compose.onNodeWithTag(BUTTON).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_700)
        compose.onNodeWithTag(BUTTON).performTouchInput { up() }

        assertEquals(1, completed)
        compose.onNodeWithTag(LearnRunHoldButtonTags.HINT).assertDoesNotExist()
    }

    private companion object {
        const val BUTTON = "hold_button"
    }
}
