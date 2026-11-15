package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 휠은 굴리거나 접근성 동작으로 값을 고르고, 숫자 휠은 범위 끝에서 소수부를 끝까지만 남긴다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunWheelPickerTest {
    @get:Rule val compose = createComposeRule()

    private val hours = (1..12).map { it.toString() }

    private fun stateIs(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun `위로 굴리면 다음 값에서 멈추고 알린다`() {
        var selected by mutableIntStateOf(0)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunWheelPicker(
                    items = hours,
                    selectedIndex = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag("wheel"),
                )
            }
        }
        compose.onNodeWithTag("wheel").assert(stateIs("1"))
        compose.onNodeWithTag("wheel").performTouchInput { swipeUp(startY = centerY, endY = centerY - 200f) }
        compose.waitForIdle()
        assertTrue("굴린 뒤 값 $selected", selected > 0)
        compose.onNodeWithTag("wheel").assert(stateIs(hours[selected]))
    }

    @Test
    fun `접근성 늘리기·줄이기와 값 정하기로 고른다`() {
        var selected by mutableIntStateOf(5)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunWheelPicker(items = hours, selectedIndex = selected, onSelect = {
                    selected = it
                }, modifier = Modifier.testTag("wheel"), label = "시")
            }
        }
        val wheel = compose.onNodeWithTag("wheel")
        wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("시")))
        val actions = wheel.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.first { it.label == "다음 값" }.action() }
        compose.runOnIdle { assertEquals(6, selected) }
        compose.runOnIdle { actions.first { it.label == "이전 값" }.action() }
        compose.runOnIdle { assertEquals(5, selected) }
        wheel.performSemanticsAction(SemanticsActions.SetProgress) { it(11f) }
        compose.runOnIdle { assertEquals(11, selected) }
        wheel.assert(stateIs("12"))
    }

    @Test
    fun `접근성 다음 값을 연달아 불러도 한 칸씩 쌓이고 되돌아가지 않는다`() {
        var selected by mutableIntStateOf(2)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunWheelPicker(
                    items = hours,
                    selectedIndex = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag("wheel"),
                )
            }
        }
        val actions = compose.onNodeWithTag("wheel").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle {
            repeat(3) { actions.first { it.label == "다음 값" }.action() }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(5, selected) }
        compose.onNodeWithTag("wheel").assert(stateIs("6"))
    }

    @Test
    fun `줄을 누르면 그 값을 고른다`() {
        var selected by mutableIntStateOf(5)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunWheelPicker(
                    items = hours,
                    selectedIndex = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag("wheel"),
                )
            }
        }
        compose.onNodeWithTag("wheel").performTouchInput { click(center.copy(y = centerY - height / 5f)) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(4, selected) }
    }

    @Test
    fun `밖에서 값을 바꾸면 그 줄로 옮긴다`() {
        var selected by mutableIntStateOf(0)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunWheelPicker(
                    items = hours,
                    selectedIndex = selected,
                    onSelect = { selected = it },
                    modifier = Modifier.testTag("wheel"),
                )
            }
        }
        compose.runOnIdle { selected = 9 }
        compose.waitForIdle()
        compose.onNodeWithTag("wheel").assert(stateIs("10"))
        compose.runOnIdle { assertEquals(9, selected) }
    }

    @Test
    fun `숫자 휠은 최대 정수에서 소수부를 0만 남긴다`() {
        var value by mutableDoubleStateOf(249.5)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNumberWheel(value = value, onValueChange = { value = it }, min = 100.0, max = 250.0, unit = "cm", label = "키")
            }
        }
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.INTEGER).performSemanticsAction(SemanticsActions.SetProgress) { it(150f) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(250.0, value, 0.0) }
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.FRACTION).assert(stateIs("0"))
        val range =
            compose
                .onNodeWithTag(
                    LearnRunNumberWheelTestTags.FRACTION,
                ).fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f, range.current)
    }

    @Test
    fun `숫자 휠 범위는 끝 정수에서 소수부를 자른다`() {
        val range = TenthRange(30.5, 200.0)
        assertEquals((5..9).toList(), range.fractionsFor(30))
        assertEquals((0..9).toList(), range.fractionsFor(100))
        assertEquals(listOf(0), range.fractionsFor(200))
        assertEquals(305, range.clamp(10))
        assertEquals(2000, range.clamp(99_999))
        assertEquals(1700, 170.0.toTenths())
        assertEquals(65.4, 654.fromTenths(), 0.0)
        assertEquals(305, range.clamp(Double.NaN.toTenths()))
        assertEquals(305, range.clamp(Double.POSITIVE_INFINITY.toTenths()))
    }

    @Test
    fun `숫자 휠 시트가 열린 채로 값이 바뀌면 새 값에서 시작한다`() {
        var loaded by mutableDoubleStateOf(170.0)
        var confirmed: Double? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNumberWheelSheet(
                    visible = true,
                    title = "키",
                    value = loaded,
                    min = 100.0,
                    max = 250.0,
                    unit = "cm",
                    onConfirm = { confirmed = it },
                    onDismissRequest = {},
                )
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { loaded = 182.4 }
        compose.waitForIdle()
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(182.4, confirmed!!, 0.0) }
    }

    @Test
    fun `숫자 휠 시트는 확인을 눌러야 값을 넘긴다`() {
        var confirmed: Double? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNumberWheelSheet(
                    visible = true,
                    title = "몸무게",
                    value = 65.0,
                    min = 30.0,
                    max = 200.0,
                    unit = "kg",
                    onConfirm = { confirmed = it },
                    onDismissRequest = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.FRACTION).performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(null, confirmed) }
        compose.onNodeWithTag(LearnRunNumberWheelTestTags.CONFIRM).performClick()
        compose.runOnIdle { assertEquals(65.3, confirmed!!, 0.0) }
    }

    @Test
    fun `시트 안 휠이 끝 값에서 더 끌리거나 튕겨도 시트를 닫지 않는다`() {
        var dismissed = 0
        var selected by mutableIntStateOf(0)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    LearnRunSheet(visible = true, onDismissRequest = { dismissed++ }) {
                        LearnRunWheelPicker(
                            items = hours,
                            selectedIndex = selected,
                            onSelect = { selected = it },
                            modifier = Modifier.testTag("wheel"),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("wheel").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 400) }
        compose.waitForIdle()
        compose.onNodeWithTag("wheel").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 40) }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(0, selected)
    }
}
