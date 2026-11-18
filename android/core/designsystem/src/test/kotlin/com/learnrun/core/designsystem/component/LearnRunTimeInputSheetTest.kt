package com.learnrun.core.designsystem.component

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

/** 알림 시간 시트는 휠과 직접 입력 둘 다로 시각을 고르고, 직접 입력은 시 1~12·분 00~59 밖의 숫자를 받지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunTimeInputSheetTest {
    @get:Rule val compose = createComposeRule()

    private var confirmed: LocalTime? = null

    // core/domain InputFilters.hour12·minute와 같은 규칙(designsystem은 domain을 보지 않아 테스트에 둔다). 규칙 자체는 InputFiltersTest가 본다.
    private val hour12: (String, String) -> String? = { _, new -> new.takeIf { it.length < 2 || it.toIntOrNull() in 1..12 } }
    private val minute: (String, String) -> String? = { _, new -> new.takeIf { it.length < 2 || it.toIntOrNull() in 0..59 } }

    private fun editable(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text))

    private fun show(initial: LocalTime = LocalTime.of(7, 0)) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunTimeInputPanel(
                    title = "알림 시간",
                    initial = initial,
                    onConfirm = { confirmed = it },
                    hourFilter = hour12,
                    minuteFilter = minute,
                )
            }
        }
    }

    @Test
    fun `휠로 고른 시각을 확인으로 넘긴다`() {
        show()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MERIDIEM_WHEEL).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitForIdle()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_WHEEL).performSemanticsAction(SemanticsActions.SetProgress) { it(45f) }
        compose.waitForIdle()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(19, 45), confirmed) }
    }

    @Test
    fun `직접 입력은 범위 밖 숫자를 막고 확인하면 그 시각이다`() {
        show()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        val hour = compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD)
        val minute = compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD)
        hour.assert(editable("7"))
        hour.performTextClearance()
        "13".forEach { hour.performTextInput(it.toString()) }
        hour.assert(editable("1"))
        hour.performImeAction()
        minute.assertIsFocused()
        minute.performTextClearance()
        "61".forEach { minute.performTextInput(it.toString()) }
        minute.assert(editable("6"))
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MERIDIEM_WHEEL).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(13, 6), confirmed) }
    }

    @Test
    fun `시를 비우면 확인이 잠긴다`() {
        show()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextClearance()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).assertIsNotEnabled()
    }

    @Test
    fun `가운데 숫자를 눌러 입력하고 완료하면 같은 휠에 반영된다`() {
        show()
        compose.onNodeWithTag("learnrun_time_tab_wheel").assertDoesNotExist()
        compose.onNodeWithTag("learnrun_time_tab_typing").assertDoesNotExist()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).assertIsFocused().performTextReplacement("35")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).assertDoesNotExist()
        compose
            .onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_WHEEL)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35"))
        compose.runOnIdle { assertNull(confirmed) }
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(7, 35), confirmed) }
    }

    @Test
    fun `시 입력 뒤 분을 눌러도 시 입력이 유지된다`() {
        show(LocalTime.of(12, 59))
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextReplacement("9")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).performTextReplacement("05")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(21, 5), confirmed) }
    }

    @Test
    fun `시를 비운 뒤 분 휠을 누르면 마지막 유효한 시로 복구한다`() {
        show()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextClearance()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).performTextReplacement("35")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).assertDoesNotExist()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(7, 35), confirmed) }
    }

    @Test
    fun `시를 비운 뒤 다음과 완료를 눌러도 확인할 수 있다`() {
        show(LocalTime.of(21, 15))
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextClearance()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.MINUTE_FIELD).assertIsFocused().performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(21, 15), confirmed) }
    }

    @Test
    fun `시가 0인 채 다른 칸으로 옮기면 직전에 입력한 유효한 시를 유지한다`() {
        show()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_WHEEL).performClick()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextReplacement("9")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performTextReplacement("0")
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).assertIsNotEnabled()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.HOUR_FIELD).performImeAction()
        compose.onNodeWithTag(LearnRunTimeInputTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(9, 0), confirmed) }
    }

    @Test
    fun `직접 입력 값을 해석한다`() {
        assertEquals(LocalTime.of(0, 5), typedTime("12", "05", pm = false))
        assertEquals(LocalTime.of(12, 0), typedTime("12", "", pm = true))
        assertEquals(LocalTime.of(21, 9), typedTime("9", "9", pm = true))
        assertNull(typedTime("0", "00", pm = false))
        assertNull(typedTime("", "30", pm = false))
    }
}
