package com.learnrun.feature.onboarding.goal

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeGoalSettingsRepository
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.assertHasDescendantText
import com.learnrun.feature.onboarding.scrollToIfNeeded
import com.learnrun.feature.onboarding.settings.GoalSettingsRoute
import com.learnrun.feature.onboarding.settings.GoalSettingsTestTags
import com.learnrun.feature.onboarding.settings.GoalSettingsViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.ZoneId

// T037·T102. quickstart US2 2-1~2-7, US4 4-1·4-2. 체중 줄이기를 고르면 체중 입력이 붙는다.
@RunWith(AndroidJUnit4::class)
class GoalScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val onboarding = FakeOnboardingRepository(profiles)
    private var nextCount = 0

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun setGoal(experience: Experience) {
        runBlocking { profiles.patch(ProfilePatch(experience = Patch.Set(experience))) }
        val viewModel = GoalViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { GoalRoute(viewModel, onNext = { nextCount++ }) } }
    }

    private fun tag(tag: String) = composeRule.onNodeWithTag(tag).scrollToIfNeeded()

    private fun savedGoal(): OnboardingStepInput.GoalAnswer = onboarding.saved.single() as OnboardingStepInput.GoalAnswer

    @Test
    fun recommendedAxisIsPreselectedByExperience() {
        setGoal(Experience.CURRENT)

        tag(GoalTestTags.axis(Axis.DISTANCE)).assertIsSelected()
        // 체중 카드는 Figma 208대로 보이지만 경험별 추천으로 미리 고르지는 않는다.
        tag(GoalTestTags.axis(Axis.WEIGHT)).assertIsNotSelected()
    }

    @Test
    fun weightShowsWeightInputAndSavesCurrentWeight() {
        setGoal(Experience.NEW)

        tag(GoalTestTags.axis(Axis.WEIGHT)).performClick()
        tag(GoalTestTags.axis(Axis.WEIGHT)).assertIsSelected()
        tag(WeightGoalTestTags.CURRENT).performTextInput("70")
        tag(WeightGoalTestTags.TARGET).performTextInput("63")
        tag(GoalTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        val saved = savedGoal()
        assertEquals(Axis.WEIGHT, saved.axis)
        assertEquals(70.0, saved.currentWeightKg)
        assertEquals(Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0)), saved.goal.goal)
    }

    @Test
    fun weightWithoutCurrentWeightIsNotSaved() {
        setGoal(Experience.NEW)

        tag(GoalTestTags.axis(Axis.WEIGHT)).performClick()
        tag(GoalTestTags.NEXT).performClick()

        tag(WeightGoalTestTags.ERROR).assertIsDisplayed().assertTextContains(string(R.string.onboarding_weight_error_required))
        assertEquals(0, nextCount)
        assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
    }

    @Test
    fun newRunnerStartsWithDuration() {
        setGoal(Experience.NEW)

        tag(GoalTestTags.axis(Axis.DURATION)).assertIsSelected()
    }

    @Test
    fun distancePresetIsSaved() {
        setGoal(Experience.CURRENT)

        tag(GoalTestTags.preset(5_000.0)).performClick()
        tag(GoalTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        val saved = savedGoal()
        assertEquals(Axis.DISTANCE, saved.axis)
        assertEquals(Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)), saved.goal.goal)
        assertEquals(Axis.DISTANCE, saved.recommendedAxis)
    }

    @Test
    fun invalidValueShowsReasonAndIsNotSaved() {
        setGoal(Experience.NEW)

        tag(GoalTestTags.DURATION_INPUT).performTextInput("12")
        tag(GoalTestTags.NEXT).performClick()

        tag(GoalTestTags.ERROR).assertIsDisplayed().assertTextContains(string(R.string.onboarding_goal_error_duration_step))
        assertEquals(0, nextCount)
        assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
    }

    @Test
    fun emptyValueIsSaved() {
        setGoal(Experience.NEW)

        tag(GoalTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        assertEquals(Patch.Set(null), savedGoal().goal.goal)
    }

    @Test
    fun recordWithoutTargetTimeIsSaved() {
        setGoal(Experience.PAST)

        tag(GoalTestTags.axis(Axis.RECORD)).performClick()
        tag(GoalTestTags.preset(10_000.0)).performClick()
        tag(GoalTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        val saved = savedGoal()
        assertEquals(Axis.RECORD, saved.axis)
        assertEquals(Patch.Set(10_000.0), saved.goal.targetDistanceMeters)
        assertEquals(Patch.Set(Goal(Axis.RECORD, distanceMeters = 10_000.0, targetTimeMs = null)), saved.goal.goal)
        assertEquals(Axis.DURATION, saved.recommendedAxis)
    }

    @Test
    fun recordTimeIsSavedFromMinutesAndSeconds() {
        setGoal(Experience.PAST)

        tag(GoalTestTags.axis(Axis.RECORD)).performClick()
        tag(GoalTestTags.preset(5_000.0)).performClick()
        tag(GoalTestTags.RECORD_MINUTES).performTextInput("28")
        tag(GoalTestTags.RECORD_SECONDS).performTextInput("30")
        tag(GoalTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        val expected = Duration.ofMinutes(28).plusSeconds(30).toMillis()
        assertEquals(Patch.Set(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = expected)), savedGoal().goal.goal)
    }

    @Test
    fun settingsShowSavedGoal() {
        runBlocking {
            profiles.patch(
                ProfilePatch(
                    axis = Patch.Set(Axis.DURATION),
                    goal = Patch.Set(Goal(Axis.DURATION, durationMs = Duration.ofMinutes(30).toMillis())),
                    weeklyFrequency = Patch.Set(2),
                ),
            )
        }
        val viewModel = GoalSettingsViewModel(FakeGoalSettingsRepository(profiles), clock)
        composeRule.setContent { LearnRunTheme { GoalSettingsRoute(viewModel) } }

        // 설정 화면(Figma 181)은 목표 종류 키에 짧은 이름("시간")을 쓴다. 지금 종류는 고른 키로 보인다.
        tag(GoalSettingsTestTags.axis(Axis.DURATION))
            .assertIsSelected()
            .assertTextContains(string(R.string.settings_goal_axis_duration), substring = true)
        // 값 카드·주간 빈도 카드는 자식 글자를 합치지 않으므로 자식에서 찾는다. 주간 빈도는 스테퍼 숫자로 보인다.
        tag(GoalSettingsTestTags.VALUE).assertHasDescendantText("30")
        tag(GoalSettingsTestTags.frequencyStepper.count).assertTextContains("2", substring = true)
    }
}
