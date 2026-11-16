package com.learnrun.feature.foundation.signup

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S15P31E104-625: 가입 2/3 신체 정보 카드의 체중·키 칸이 반씩 나란히 폭을 가지고 고른 값이 보인다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignupBodyFieldsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `체중·키 칸이 반씩 나란히 보이고 고른 값이 보인다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SignupContent(
                    SignupUiState(step = SignupStep.BIRTH_DATE, weightKg = "65.0", heightCm = "170.0"),
                    SignupActions(),
                )
            }
        }

        val weightNode = composeRule.onNodeWithTag(SignupTestTags.WEIGHT_FIELD).performScrollTo()
        weightNode.assertIsDisplayed().assertTextContains("65.0")
        composeRule.onNodeWithTag(SignupTestTags.HEIGHT_FIELD).assertIsDisplayed().assertTextContains("170.0")

        val weight = weightNode.getUnclippedBoundsInRoot()
        val height = composeRule.onNodeWithTag(SignupTestTags.HEIGHT_FIELD).getUnclippedBoundsInRoot()
        val weightWidth = weight.right - weight.left
        val heightWidth = height.right - height.left
        assertEquals(weightWidth.value, heightWidth.value, 0.5f)
        assertTrue("키 칸은 체중 칸 오른쪽에 나란히 있어야 한다", height.left >= weight.right)
        assertEquals("두 칸은 같은 줄에 있어야 한다", weight.top.value, height.top.value, 0.5f)
        // 카드 안쪽 폭의 절반쯤이어야 한다. 예전 버그는 체중 칸이 카드 폭을 다 차지하고 키 칸이 글자 한 개 폭으로 줄었다.
        assertTrue("두 칸이 카드 폭을 나눠 가져야 한다", weightWidth > (height.right - weight.left) / 3)
    }
}
