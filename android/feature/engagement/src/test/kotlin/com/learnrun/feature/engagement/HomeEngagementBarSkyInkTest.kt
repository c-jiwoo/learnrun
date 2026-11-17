package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LocalSkyContentColor
import com.learnrun.feature.engagement.home.HomeEngagementBar
import com.learnrun.feature.engagement.home.HomeEngagementBarTestTags
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// S15P31E104-673: 홈 위 줄은 우주 하늘 위에서도 진한 textPrimary로 그려져 숫자가 묻혔다. 홈이 넣어 준 하늘 글자색으로 그려야 한다.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class HomeEngagementBarSkyInkTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `하늘 글자색을 받으면 누적 XP 숫자를 그 색으로 그린다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                CompositionLocalProvider(LocalSkyContentColor provides Color.White) {
                    HomeEngagementBar(totalXp = 888, currentStreak = 0, modifier = Modifier.background(SPACE_SKY))
                }
            }
        }
        val pixels = composeRule.onNodeWithTag(HomeEngagementBarTestTags.TOTAL_XP).captureToImage().toPixelMap()
        var bright = 0
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) {
                if (pixels[x, y].luminance() > BRIGHT) bright++
            }
        }
        assertTrue("우주 하늘 위 숫자에 흰 글자 픽셀이 있어야 한다: $bright", bright > 0)
    }

    private fun Color.luminance() = 0.2126f * red + 0.7152f * green + 0.0722f * blue

    private companion object {
        val SPACE_SKY = Color(0xFF070A22)
        const val BRIGHT = 0.8f
    }
}
