package com.learnrun.feature.prerun

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.feature.prerun.section.WeatherSection
import com.learnrun.feature.prerun.section.WeatherSectionTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** 인터넷이 없을 때 날씨 칩이 보관본 시각과 오프라인 상태를 알리는지 검증한다(019 FR-024). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeatherSectionTest {
    @get:Rule val composeRule = createComposeRule()
    private val now = Instant.parse("2026-10-23T05:12:00Z")

    private fun loaded(
        fetchedAgo: Duration,
        stale: Boolean,
        offline: Boolean = stale,
    ) = WindForecast.Loaded(
        listOf(WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), 3.2, 270.0)),
        strongWind = false,
        fetchedAt = now.minus(fetchedAgo),
        stale = stale,
        offline = offline,
    )

    private fun show(forecast: WindForecast) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { WeatherSection(forecast, now = now) } }
    }

    @Test
    fun `새로 받지 못한 보관본은 몇 분 전 값인지와 오프라인을 함께 보여 준다`() {
        show(loaded(Duration.ofMinutes(12), stale = true))
        composeRule.onNodeWithTag(WeatherSectionTags.NOW).assertIsDisplayed()
        composeRule.onNodeWithText("12분 전 기준 · 오프라인").assertIsDisplayed()
    }

    @Test
    fun `인터넷은 되는데 서버에서 못 받은 보관본은 오프라인 없이 몇 분 전 값인지만 보여 준다`() {
        show(loaded(Duration.ofMinutes(12), stale = true, offline = false))
        composeRule.onNodeWithText("12분 전 기준").assertIsDisplayed()
        composeRule.onNodeWithText("오프라인", substring = true).assertDoesNotExist()
    }

    @Test
    fun `now를 넘기지 않으면 보관본을 보이는 동안 1분마다 다시 잰다`() {
        var clockNow = now
        val stale = loaded(Duration.ofSeconds(30), stale = true)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { WeatherSection(stale, clock = { clockNow }) } }
        composeRule.onNodeWithText("방금 전 기준 · 오프라인").assertIsDisplayed()

        clockNow = now.plus(Duration.ofMinutes(2))
        composeRule.mainClock.advanceTimeBy(61_000)

        composeRule.onNodeWithText("2분 전 기준 · 오프라인").assertIsDisplayed()
    }

    @Test
    fun `1분 안에 받은 보관본은 방금 전 기준으로 보여 준다`() {
        show(loaded(Duration.ofSeconds(30), stale = true))
        composeRule.onNodeWithText("방금 전 기준 · 오프라인").assertIsDisplayed()
    }

    @Test
    fun `일부러 다시 묻지 않은 1시간 안 값에는 오프라인 표시를 붙이지 않는다`() {
        show(loaded(Duration.ofMinutes(12), stale = false))
        composeRule.onNodeWithTag(WeatherSectionTags.NOW).assertIsDisplayed()
        composeRule.onNodeWithTag(WeatherSectionTags.STALE).assertDoesNotExist()
    }

    @Test
    fun `인터넷이 없고 보관본도 없으면 연결되면 보여 준다고 알린다`() {
        show(WindForecast.Offline)
        composeRule.onNodeWithText("인터넷에 연결되면 날씨를 보여 줘요").assertIsDisplayed()
    }

    @Test
    fun `바람이 강하면 칩을 눌러 바람 안내를 연다`() {
        var opened = 0
        val strong = loaded(Duration.ofMinutes(1), stale = false).copy(strongWind = true)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { WeatherSection(strong, now = now, onStrongWind = { opened += 1 }) } }
        composeRule.onNodeWithTag(WeatherSectionTags.STRONG_WIND).assertHasClickAction().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `바람이 약하면 칩을 누를 수 없다`() {
        show(loaded(Duration.ofMinutes(1), stale = false))
        composeRule.onNodeWithTag(WeatherSectionTags.STRONG_WIND).assertDoesNotExist()
    }

    @Test
    fun `인터넷 문제가 아닌 실패는 날씨를 못 가져왔다고 알린다`() {
        show(WindForecast.Unavailable)
        composeRule.onNodeWithText("날씨를 못 가져왔어요").assertIsDisplayed()
    }
}
