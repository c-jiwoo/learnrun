package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 휠 칸은 넘겨받은 modifier를 바깥 묶음에, fieldModifier를 누르는 칸에 붙여, 가입 2/3처럼 Row 안에서 weight로 나란히 둬도 두 칸이 반씩 폭을 가진다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunPickerFieldTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `Row 안에서 weight로 나란히 두면 두 칸이 반씩 폭을 가지고 고른 값이 보인다`() {
        var clicked: String? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                Row(Modifier.width(ROW_WIDTH), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                    LearnRunPickerField(
                        value = "65.0",
                        onClick = { clicked = WEIGHT },
                        label = "체중(kg)",
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag(WEIGHT),
                    )
                    LearnRunPickerField(
                        value = "170.0",
                        onClick = { clicked = HEIGHT },
                        label = "키(cm)",
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag(HEIGHT),
                    )
                }
            }
        }

        val weight = compose.onNodeWithTag(WEIGHT).getUnclippedBoundsInRoot()
        val height = compose.onNodeWithTag(HEIGHT).getUnclippedBoundsInRoot()
        val weightWidth = weight.right - weight.left
        assertEquals(weightWidth.value, (height.right - height.left).value, 0.5f)
        assertTrue("두 칸이 나란히 Row 폭을 나눠 가져야 한다", weightWidth < ROW_WIDTH / 2 && weightWidth > ROW_WIDTH / 3)
        assertTrue("키 칸은 체중 칸 오른쪽에 있어야 한다", height.left >= weight.right)
        compose.onNodeWithText("65.0").assertIsDisplayed()
        compose.onNodeWithText("170.0").assertIsDisplayed()
        compose.onNodeWithTag(WEIGHT).assertTextContains("65.0")

        compose.onNodeWithTag(HEIGHT).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(HEIGHT, clicked)
    }

    @Test
    fun `세로로 쌓으면 test tag를 붙인 칸이 전체 폭을 쓰고 눌린다`() {
        var clicked = false
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                Column(Modifier.width(ROW_WIDTH)) {
                    LearnRunPickerField(
                        value = "",
                        onClick = { clicked = true },
                        label = "몸무게",
                        placeholder = "골라 주세요",
                        suffix = "kg",
                        modifier = Modifier.fillMaxWidth(),
                        fieldModifier = Modifier.testTag(WEIGHT),
                    )
                }
            }
        }

        val bounds = compose.onNodeWithTag(WEIGHT).getUnclippedBoundsInRoot()
        assertEquals(ROW_WIDTH.value, (bounds.right - bounds.left).value, 0.5f)
        compose.onNodeWithTag(WEIGHT).performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(clicked)
    }

    private companion object {
        const val WEIGHT = "weight"
        const val HEIGHT = "height"
        val ROW_WIDTH = 320.dp
    }
}
