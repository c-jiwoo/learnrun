package com.learnrun.feature.onboarding.frequency

import androidx.activity.ComponentActivity
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.FakeReminderLabels
import com.learnrun.feature.onboarding.FakeReminderPrompt
import com.learnrun.feature.onboarding.reminder.ReminderRoute
import com.learnrun.feature.onboarding.reminder.ReminderStepViewModel
import com.learnrun.feature.onboarding.scrollToIfNeeded
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

// T048. quickstart US3 3-1~3-5. 알림 시간·요일 저장은 012가 하므로 002는 결과(reminderOutcome)만 남긴다.
@RunWith(AndroidJUnit4::class)
class FrequencyAndReminderTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val onboarding = FakeOnboardingRepository(profiles)
    private var nextCount = 0
    private var completedCount = 0

    private fun setFrequency(experience: Experience) {
        runBlocking { profiles.patch(ProfilePatch(experience = Patch.Set(experience))) }
        val viewModel = FrequencyViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { FrequencyRoute(viewModel, onNext = { nextCount++ }) } }
    }

    private fun setReminder() {
        val viewModel = ReminderStepViewModel(onboarding)
        composeRule.setContent {
            LearnRunTheme {
                ReminderRoute(
                    viewModel = viewModel,
                    reminderContent = { onDone, onSkip, frame -> frame(Modifier, {}, {}) { FakeReminderPrompt(onDone, onSkip) } },
                    onCompleted = { completedCount++ },
                )
            }
        }
    }

    private fun tag(tag: String) = composeRule.onNodeWithTag(tag).scrollToIfNeeded()

    @Test
    fun newRunnerStartsAtTwoAndCannotGoLower() {
        setFrequency(Experience.NEW)

        tag(FrequencyTestTags.COUNT).assertTextEquals("2")
        tag(FrequencyTestTags.MINUS).assertIsNotEnabled()
        tag(FrequencyTestTags.PLUS).assertIsEnabled()
        // 제목과 같은 말인 설명은 두지 않고, 기본값 2인데 3회를 권하는 문구도 없다(quickstart 3-1).
        composeRule.onNodeWithText("일주일에 몇 회 달릴까요?").assertExists()
        composeRule.onNodeWithText("일주일에 몇 번 달릴지 정해요.").assertDoesNotExist()
        composeRule.onNodeWithText("3번을 권해요", substring = true).assertDoesNotExist()
    }

    @Test
    fun currentRunnerStartsAtThree() {
        setFrequency(Experience.CURRENT)

        tag(FrequencyTestTags.COUNT).assertTextEquals("3")
        composeRule.onNodeWithText("일주일에 몇 회 달릴까요?").assertExists()
    }

    @Test
    fun plusStopsAtFive() {
        setFrequency(Experience.CURRENT)

        tag(FrequencyTestTags.PLUS).performClick()
        tag(FrequencyTestTags.PLUS).performClick()

        tag(FrequencyTestTags.COUNT).assertTextEquals("5")
        tag(FrequencyTestTags.PLUS).assertIsNotEnabled()
    }

    @Test
    fun savesChosenCountWithoutTouchingReminderDays() {
        setFrequency(Experience.NEW)

        tag(FrequencyTestTags.PLUS).performClick()
        tag(FrequencyTestTags.PLUS).performClick()
        tag(FrequencyTestTags.NEXT).performClick()
        composeRule.waitUntil { nextCount == 1 }

        assertEquals(listOf(OnboardingStepInput.WeeklyFrequencyAnswer(count = 4, recommended = 2)), onboarding.saved)
        val profile = runBlocking { profiles.observe().first() }
        assertEquals(4, profile.weeklyFrequency)
        assertTrue(profile.notificationDays.isEmpty())
        assertNull(profile.notificationTime)
    }

    @Test
    fun skippingReminderCompletesOnboardingAsSkipped() {
        setReminder()

        composeRule.onNodeWithText(FakeReminderLabels.SKIP).performClick()
        composeRule.waitUntil { completedCount == 1 }

        assertEquals(listOf(OnboardingStepInput.ReminderAnswer(ReminderOutcome.SKIPPED)), onboarding.saved)
        assertTrue(runBlocking { onboarding.observeCompleted().first() })
    }

    @Test
    fun turningOnReminderCompletesOnboardingAsEnabled() {
        setReminder()

        composeRule.onNodeWithText(FakeReminderLabels.DONE).performClick()
        composeRule.waitUntil { completedCount == 1 }

        assertEquals(listOf(OnboardingStepInput.ReminderAnswer(ReminderOutcome.ENABLED)), onboarding.saved)
        assertTrue(runBlocking { onboarding.observeCompleted().first() })
        // 002는 알림 설정을 직접 저장하지 않는다(012 RunReminderPrompt가 저장한다).
        assertTrue(runBlocking { profiles.observe().first() }.notificationDays.isEmpty())
    }
}
