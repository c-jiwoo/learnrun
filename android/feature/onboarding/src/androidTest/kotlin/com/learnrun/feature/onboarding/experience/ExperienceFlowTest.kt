package com.learnrun.feature.onboarding.experience

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.scrollToIfNeeded
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

// T024. quickstart US1 1-1·1-2·1-3·1-5.
@RunWith(AndroidJUnit4::class)
class ExperienceFlowTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val onboarding = FakeOnboardingRepository(profiles)
    private var nextCount = 0

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun setExperience() {
        val viewModel = ExperienceViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { ExperienceRoute(viewModel, onNext = { nextCount++ }) } }
    }

    private fun setRunAnswer(experience: Experience) {
        runBlocking { profiles.patch(ProfilePatch(experience = Patch.Set(experience))) }
        val viewModel = ExperienceViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { RunAnswerRoute(viewModel, onNext = { nextCount++ }) } }
    }

    @Test
    fun experienceShowsThreeOptionsAndKeepsOneSelected() {
        setExperience()

        composeRule.onNodeWithText(string(R.string.onboarding_experience_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.NEW)).scrollToIfNeeded().performClick()
        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.CURRENT)).scrollToIfNeeded().performClick()

        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.CURRENT)).assertIsSelected()
        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.NEW)).assertIsNotSelected()
        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.PAST)).assertIsNotSelected()
    }

    @Test
    fun experienceSavesAndMovesOn() {
        setExperience()

        composeRule.onNodeWithTag(ExperienceTestTags.option(Experience.PAST)).scrollToIfNeeded().performClick()
        composeRule.onNodeWithTag(ExperienceTestTags.NEXT).scrollToIfNeeded().performClick()
        composeRule.waitUntil { nextCount == 1 }

        assertEquals(listOf(OnboardingStepInput.ExperienceAnswer(Experience.PAST)), onboarding.saved)
    }

    @Test
    fun experienceWithoutChoiceAsksToChoose() {
        setExperience()

        composeRule.onNodeWithTag(ExperienceTestTags.NEXT).scrollToIfNeeded().performClick()

        composeRule.onNodeWithTag(ExperienceTestTags.MISSING).scrollToIfNeeded().assertIsDisplayed()
        assertEquals(0, nextCount)
        assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
    }

    @Test
    fun runAnswerForNewRunnerOffersUnknown() {
        setRunAnswer(Experience.NEW)

        composeRule.onNodeWithText(string(R.string.onboarding_run_answer_title)).assertIsDisplayed()
        RunAnswerChoice.entries.forEach { composeRule.onNodeWithTag(RunAnswerTestTags.option(it)).scrollToIfNeeded().assertIsDisplayed() }
    }

    @Test
    fun runAnswerForCurrentRunnerHidesUnknown() {
        setRunAnswer(Experience.CURRENT)

        (RunAnswerChoice.entries - RunAnswerChoice.UNKNOWN).forEach {
            composeRule.onNodeWithTag(RunAnswerTestTags.option(it)).scrollToIfNeeded().assertIsDisplayed()
        }
        composeRule.onNodeWithTag(RunAnswerTestTags.option(RunAnswerChoice.UNKNOWN)).assertDoesNotExist()
    }

    @Test
    fun runAnswerWithoutChoiceAsksToChoose() {
        setRunAnswer(Experience.NEW)

        composeRule.onNodeWithTag(RunAnswerTestTags.NEXT).scrollToIfNeeded().performClick()

        composeRule.onNodeWithTag(RunAnswerTestTags.MISSING).scrollToIfNeeded().assertIsDisplayed()
        assertEquals(0, nextCount)
    }

    @Test
    fun runAnswerSavesUnknownForNewRunnerAndMovesOn() {
        setRunAnswer(Experience.NEW)

        composeRule.onNodeWithTag(RunAnswerTestTags.option(RunAnswerChoice.UNKNOWN)).scrollToIfNeeded().performClick()
        composeRule.onNodeWithTag(RunAnswerTestTags.NEXT).scrollToIfNeeded().performClick()
        composeRule.waitUntil { nextCount == 1 }

        assertEquals(listOf(OnboardingStepInput.RunAnswer(RunAnswerChoice.UNKNOWN)), onboarding.saved)
    }
}
