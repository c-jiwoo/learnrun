package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.engagement.home.HomeEngagementBar
import com.learnrun.feature.engagement.home.HomeEngagementBarTestTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T019: 011 상단과 홈 상단이 같은 누적 XP(행 합계)를 보이고 새 행이 들어오면 함께 바뀐다(FR-005).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class TotalXpDisplayTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `두 화면이 같은 누적 XP를 보이고 값이 바뀌면 함께 갱신한다`() {
        var total by mutableIntStateOf(1_240)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column {
                    EngagementSummaryHeader(totalXp = total)
                    HomeEngagementBar(totalXp = total)
                }
            }
        }

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.TOTAL_XP).assertTextEquals("1,240")
        composeRule.onNodeWithTag(HomeEngagementBarTestTags.TOTAL_XP).assertTextEquals("1,240")

        total = 1_250
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.TOTAL_XP).assertTextEquals("1,250")
        composeRule.onNodeWithTag(HomeEngagementBarTestTags.TOTAL_XP).assertTextEquals("1,250")
    }

    @Test
    fun `적립 행이 없으면 0 XP다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column {
                    EngagementSummaryHeader(totalXp = 0)
                    HomeEngagementBar(totalXp = 0)
                }
            }
        }

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.TOTAL_XP).assertTextEquals("0")
        composeRule.onNodeWithTag(HomeEngagementBarTestTags.TOTAL_XP).assertTextEquals("0")
    }
}
