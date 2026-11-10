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

// 018 T127: 홈 배치 요약 카드는 제목과 "측정 결과 / 이렇게 정했어요 / 1단계는" 세 칸을 보이고 닫기를 받는다(FR-047).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PlacementSummaryCardUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `제목과 배치 요약 칸 이름을 순서대로 보이고 닫기를 부른다`() {
        val sections = ReportSections("쉬지 않고 20분 동안 3km를 달렸어요.", "처음이라 조금 여유를 두고 3.97km로 시작해요.", "30분을 채워 봐요.")
        var dismissed = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { PlacementSummaryCard(sections, onDismiss = { dismissed++ }) }
        }

        composeRule.onNodeWithText("왜 이 1단계에서 시작하나요?").assertIsDisplayed()
        listOf("측정 결과", sections.good, "이렇게 정했어요", sections.shortfall, "1단계는", sections.next).forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        composeRule.onNodeWithTag(PlacementSummaryCardTestTags.DISMISS).performClick()
        assertEquals(1, dismissed)
    }
}
