package com.learnrun.feature.onboarding.goal

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.port.WeightReading
import com.learnrun.core.fixtures.onboarding.FakeHealthWeightReader
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.scrollToIfNeeded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

// T062. quickstart US4 4-1~4-5. 체중 목표는 004 후속 설계 전까지 목표 화면에 붙이지 않으므로 체중 입력 화면만 따로 띄운다.
@RunWith(AndroidJUnit4::class)
class WeightGoalScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val submitted = mutableListOf<WeightGoalInput>()

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun open(reading: WeightReading? = null) {
        val viewModel = WeightGoalViewModel(FakeHealthWeightReader(reading))
        composeRule.setContent { LearnRunTheme { WeightGoalRoute(viewModel, onSubmitted = { submitted += it }) } }
    }

    private fun tag(tag: String) = composeRule.onNodeWithTag(tag).scrollToIfNeeded()

    @Test
    fun healthConnectWeightIsDefaultWithDate() {
        open(WeightReading(69.8, LocalDate.of(2026, 10, 19)))

        tag(WeightGoalTestTags.CURRENT).assertTextContains("69.8")
        tag(WeightGoalTestTags.DEFAULT_DATE).assertTextContains("10월 19일", substring = true)
    }

    @Test
    fun outOfRangeHealthWeightIsNotUsed() {
        open(WeightReading(25.0, LocalDate.of(2026, 10, 19)))

        tag(WeightGoalTestTags.CURRENT).assertTextContains("현재 체중", substring = true)
        composeRule.onNodeWithTag(WeightGoalTestTags.DEFAULT_DATE).assertDoesNotExist()
        tag(WeightGoalTestTags.SAVE).performClick()
        tag(WeightGoalTestTags.ERROR).assertTextEquals(string(R.string.onboarding_weight_error_required))
    }

    @Test
    fun steepLossWarnsOnceThenSaves() {
        open(WeightReading(80.0, LocalDate.of(2026, 10, 19)))
        tag(WeightGoalTestTags.TARGET).performTextReplacement("70")
        tag(WeightGoalTestTags.PERIOD).performTextReplacement("4")

        tag(WeightGoalTestTags.SAVE).performClick()
        tag(WeightGoalTestTags.WARNING).assertTextEquals(string(R.string.onboarding_weight_warning))
        assertTrue(submitted.isEmpty())

        tag(WeightGoalTestTags.SAVE).performClick()
        composeRule.waitUntil { submitted.size == 1 }
        assertEquals(WeightGoalInput(80.0, GoalInput(targetWeightKg = 70.0, periodWeeks = 4)), submitted.single())
    }

    @Test
    fun targetOnlyIsSaved() {
        open()
        tag(WeightGoalTestTags.CURRENT).performTextReplacement("72.4")
        tag(WeightGoalTestTags.TARGET).performTextReplacement("68")

        tag(WeightGoalTestTags.SAVE).performClick()
        composeRule.waitUntil { submitted.size == 1 }

        assertEquals(WeightGoalInput(72.4, GoalInput(targetWeightKg = 68.0)), submitted.single())
    }

    @Test
    fun targetNotLowerIsRejected() {
        open(WeightReading(70.0, LocalDate.of(2026, 10, 19)))
        tag(WeightGoalTestTags.TARGET).performTextReplacement("72")

        tag(WeightGoalTestTags.SAVE).performClick()

        tag(WeightGoalTestTags.ERROR).assertTextEquals(string(R.string.onboarding_weight_error_not_lower))
        assertTrue(submitted.isEmpty())
    }
}
