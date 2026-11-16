package com.learnrun.feature.onboarding.frequency

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

// S15P31E104-645: 부제·범위 문구가 빠져 카드 아래가 다음 키까지 크게 비었다. 세로가 긴 화면에서 −/+ 카드가
// 제목과 다음 키 사이 가운데에 오는지 노드 배치로 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class FrequencyLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                FrequencyScreen(FrequencyUiState(loaded = true, count = 2), onDecrease = {}, onIncrease = {}, onNext = {})
            }
        }
    }

    // 남는 공간이 없는 짧은 화면에서는 카드가 제목 아래 lg 간격에 붙고, 다음 키는 스크롤해서 닿는다.
    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `짧은 화면에서는 카드가 제목과 겹치지 않고 다음 키는 스크롤로 닿는다`() {
        show()

        val title = compose.onNodeWithText("일주일에 몇 회 달릴까요?").getUnclippedBoundsInRoot()
        val stepper = compose.onNodeWithTag(FrequencyTestTags.MINUS).getUnclippedBoundsInRoot()
        assertTrue("제목 ${title.bottom} / 카드 안 키 ${stepper.top}", stepper.top - title.bottom >= MIN_SHORT_GAP)

        compose.onNodeWithTag(FrequencyTestTags.NEXT).performScrollTo().assertIsDisplayed()
        val next = compose.onNodeWithTag(FrequencyTestTags.NEXT).getUnclippedBoundsInRoot()
        val stepperAfter = compose.onNodeWithTag(FrequencyTestTags.MINUS).getUnclippedBoundsInRoot()
        assertTrue("카드 안 키 ${stepperAfter.bottom} / 다음 ${next.top}", next.top > stepperAfter.bottom)
    }

    @Test
    fun `긴 화면에서 빈도 카드는 제목과 다음 키 사이 가운데에 온다`() {
        show()

        val title = compose.onNodeWithText("일주일에 몇 회 달릴까요?").getUnclippedBoundsInRoot()
        val stepper = compose.onNodeWithTag(FrequencyTestTags.MINUS).getUnclippedBoundsInRoot()
        val next = compose.onNodeWithTag(FrequencyTestTags.NEXT).getUnclippedBoundsInRoot()

        val above = stepper.top - title.bottom
        val below = next.top - stepper.bottom
        // 위에는 제목 아래 lg, 아래에는 버튼 위 xxl이 더 붙어 몇 dp 차이가 난다. 예전처럼 한쪽만 크게 비지 않으면 된다.
        assertTrue("위 $above / 아래 $below", abs((above - below).value) <= TOLERANCE.value)
        assertTrue("카드 위가 비어 있어야 한다: $above", above > MIN_GAP)
    }

    private companion object {
        val TOLERANCE: Dp = 24.dp
        val MIN_GAP: Dp = 48.dp

        // 제목 아래 lg(16dp)와 카드 위 여백(xxl, 24dp)을 합친 최소 간격.
        val MIN_SHORT_GAP: Dp = 40.dp
    }
}
