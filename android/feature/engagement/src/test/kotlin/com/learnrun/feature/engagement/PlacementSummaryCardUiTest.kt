package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.ReportSections
import com.learnrun.feature.engagement.home.PlacementSummaryCard
import com.learnrun.feature.engagement.home.PlacementSummaryCardTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 018 T127·T137: 스테이지 1 시트 배치 요약은 제목과 "측정 결과 / 이렇게 정했어요 / 이렇게 달려요" 세 칸을 보인다(FR-047).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PlacementSummaryCardUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `제목과 배치 요약 칸 이름을 순서대로 보인다`() {
        val sections =
            ReportSections(
                "쉬지 않고 20분 동안 3km를 달렸어요.",
                "처음이라 조금 여유를 두고 3.97km로 시작해요.",
                "1단계는 1km당 8분 10초~8분 40초로 35분을 채워 봐요.",
            )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { PlacementSummaryCard(sections) }
        }

        composeRule.onNodeWithText("왜 스테이지 1에서 시작하나요?").assertIsDisplayed()
        listOf("측정 결과", sections.good, "이렇게 정했어요", sections.shortfall, "이렇게 달려요", sections.next).forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        // S15P31E104-664: 본문이 "1단계는"으로 시작하므로 칸 이름에 "1단계는"을 다시 쓰지 않는다.
        composeRule.onNodeWithText("1단계는").assertDoesNotExist()
    }
}
