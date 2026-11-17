package com.learnrun.app.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-676: 탭 화면 큰 제목과 하위 화면 뒤로 키 줄은 같은 위 여백(상태 표시줄 + pageTopPadding)에서 시작한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PageTopSpacingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun settingsTabTitleStartsAtTheSameTopAsSubPageBackKey() {
        var pageTop = Dp.Unspecified
        var headingGap = Dp.Unspecified
        var keyInset = Dp.Unspecified
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                pageTop = LearnRunTopBarDefaults.pageTopPadding
                // 탭 머리말(LearnRunPageHeading)은 제목 위에 xxs를 두고 그린다.
                headingGap = LearnRunTheme.spacing.xxs
                // 뒤로 키는 보이는 크기(roundButton)보다 큰 터치 영역(touchTarget) 가운데에 그려진다.
                keyInset = (LearnRunTheme.sizes.touchTarget - LearnRunTheme.sizes.roundButton) / 2
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { SettingsScreen(onItemClick = {}) }
                    Box(Modifier.weight(1f)) {
                        LearnRunSettingsPage(title = "운동 목표", onBack = {}, backContentDescription = "설정으로") {}
                    }
                }
            }
        }

        val backKey = composeRule.onNodeWithContentDescription("설정으로").getUnclippedBoundsInRoot()
        val title = composeRule.onNodeWithText("설정").getUnclippedBoundsInRoot()
        // 테스트 창에는 상태 표시줄 인셋이 없으므로 위 여백만 남는다.
        assertEquals(pageTop + keyInset, backKey.top)
        assertEquals(pageTop + headingGap, title.top)
    }
}
