package com.learnrun.feature.foundation.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.signup.NicknameError
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** S15P31E104-681: 닉네임 시트의 오류 표시와 작은 화면에서 기록 초기화 시트의 제목·키가 화면 안에 보이는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountSheetsLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun string(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private fun setSheet(content: @Composable ColumnScope.() -> Unit) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
                    LearnRunSheet(
                        visible = true,
                        onDismissRequest = {},
                        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.md).padding(bottom = LearnRunTheme.spacing.md),
                        content = content,
                    )
                }
            }
        }
    }

    @Test
    fun `닉네임이 길이를 벗어나면 칸이 오류 상태가 되고 아래 줄이 오류 문구로 바뀐다`() {
        val state =
            AccountUiState(
                account = AccountSnapshot(nickname = "러너01"),
                profileSheet = ProfileSheet.NICKNAME,
                nickname = "러",
                nicknameError = NicknameError.LENGTH,
            )
        setSheet { NicknameSheetContent(state, NicknameSheetActions()) }

        val message = string(R.string.signup_nickname_error_length)
        composeRule
            .onNodeWithTag(AccountTestTags.NICKNAME_FIELD)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, message))
        composeRule.onNodeWithTag(AccountTestTags.NICKNAME_ERROR).assertIsDisplayed().assertTextEquals(message)
        composeRule.onNodeWithText(string(R.string.account_nickname_help)).assertDoesNotExist()
    }

    @Test
    fun `맞는 닉네임이면 오류 없이 도움말을 보인다`() {
        val state =
            AccountUiState(
                account = AccountSnapshot(nickname = "러너01"),
                profileSheet = ProfileSheet.NICKNAME,
                nickname = "러너01",
            )
        setSheet { NicknameSheetContent(state, NicknameSheetActions()) }

        composeRule
            .onNodeWithTag(AccountTestTags.NICKNAME_FIELD)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        composeRule.onNodeWithTag(AccountTestTags.NICKNAME_ERROR).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.account_nickname_help)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `작은 화면에서도 기록 초기화 1단계의 제목과 키가 화면 안에 있고 내용은 스크롤한다`() {
        setSheet {
            DataResetSheetContent(DataResetStep.FIRST_CONFIRM, acknowledged = false, busy = false, pendingCount = 3, DataResetActions())
        }

        assertInsideScreen(
            composeRule
                .onNodeWithText(string(R.string.account_reset_first_title))
                .getUnclippedBoundsInRoot()
                .top.value,
        )
        composeRule.onNodeWithTag(AccountTestTags.RESET_CONTINUE).assertIsDisplayed()
        composeRule.onNodeWithTag(AccountTestTags.RESET_CANCEL).assertIsDisplayed()
        val cancelBottom =
            composeRule
                .onNodeWithTag(AccountTestTags.RESET_CANCEL)
                .getUnclippedBoundsInRoot()
                .bottom.value
        assertTrue("취소 키가 화면 아래로 넘치면 안 된다", cancelBottom <= rootHeight())
        composeRule.onNodeWithTag(AccountTestTags.RESET_BODY).assert(hasScrollAction())
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `작은 화면에서도 기록 초기화 2단계의 제목과 초기화 키가 보인다`() {
        setSheet {
            DataResetSheetContent(DataResetStep.FINAL_CONFIRM, acknowledged = true, busy = false, pendingCount = 0, DataResetActions())
        }

        assertInsideScreen(
            composeRule
                .onNodeWithText(string(R.string.account_reset_final_title))
                .getUnclippedBoundsInRoot()
                .top.value,
        )
        composeRule.onNodeWithTag(AccountTestTags.RESET_CONFIRM).assertIsDisplayed()
        composeRule.onNodeWithTag(AccountTestTags.RESET_ACKNOWLEDGE).assertIsDisplayed()
    }

    private fun rootHeight(): Float =
        composeRule
            .onRoot()
            .getUnclippedBoundsInRoot()
            .bottom.value

    private fun assertInsideScreen(top: Float) {
        assertTrue("제목이 화면 위로 넘치면 안 된다: top=$top", top >= 0f)
    }
}
