package com.learnrun.core.designsystem.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 입력 칸은 필터가 거부한 글자와 최대 글자 수를 넘는 글자를 받지 않고, 붙여넣기는 최대에서 자른다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunTextFieldFilterTest {
    @get:Rule val compose = createComposeRule()

    private var text by mutableStateOf("")

    private fun show(
        maxLength: Int? = null,
        filter: ((String, String) -> String?)? = null,
        showCounter: Boolean = false,
    ) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.testTag("field"),
                    maxLength = maxLength,
                    inputFilter = filter,
                    showCounter = showCounter,
                )
            }
        }
    }

    // 숫자만 받는 필터. 숫자가 아닌 글자가 섞이면 입력 전체를 버린다.
    private val digitsOnly: (String, String) -> String? = { _, new -> new.takeIf { it.all(Char::isDigit) } }

    @Test
    fun `필터가 거부한 글자는 들어가지 않고 이전 값이 남는다`() {
        show(filter = digitsOnly)
        compose.onNodeWithTag("field").performTextInput("12")
        compose.onNodeWithTag("field").performTextInput("a")
        compose.runOnIdle { assertEquals("12", text) }
        compose.onNodeWithTag("field").assertTextEquals("12")
    }

    @Test
    fun `최대 글자 수를 넘는 글자는 들어가지 않고 붙여넣기는 잘린다`() {
        show(maxLength = 3)
        "abcd".forEach { compose.onNodeWithTag("field").performTextInput(it.toString()) }
        compose.runOnIdle { assertEquals("abc", text) }
        compose.onNodeWithTag("field").performTextReplacement("가나다라마")
        compose.runOnIdle { assertEquals("가나다", text) }
    }

    @Test
    fun `글자 수 표시는 지금과 최대를 보여 준다`() {
        text = "러너"
        show(maxLength = 12, showCounter = true)
        compose.onNodeWithText("2 / 12").assertExists()
    }

    @Test
    fun `필터가 값을 바꾸면 바꾼 값이 칸에 보인다`() {
        show(filter = { _, new -> new.uppercase() })
        compose.onNodeWithTag("field").performTextInput("ab")
        compose.runOnIdle { assertEquals("AB", text) }
        compose.onNodeWithTag("field").assertTextEquals("AB")
    }

    @Test
    fun `밖에서 값을 바꾸면 칸도 따라간다`() {
        show()
        compose.onNodeWithTag("field").performTextInput("abc")
        compose.runOnIdle { text = "" }
        compose.onNodeWithTag("field").assertTextEquals("")
        compose.onNodeWithTag("field").performTextInput("x")
        compose.runOnIdle { assertEquals("x", text) }
    }

    @Test
    fun `acceptInput은 필터 결과와 최대 길이를 함께 적용한다`() {
        assertNull(acceptInput("ab", "abc", maxLength = 2, filter = null))
        assertEquals("ab", acceptInput("", "abcdef", maxLength = 2, filter = null))
        assertNull(acceptInput("1", "1x", maxLength = null, filter = digitsOnly))
        assertEquals("AB", acceptInput("", "ab", maxLength = null, filter = { _, new -> new.uppercase() }))
    }
}
