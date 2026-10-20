package com.learnrun.feature.onboarding.experience

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.ZoneId

// 리뷰 반영: 프로필을 불러오기 전 선택, 불러온 경험에서 허용되지 않는 답, 저장소의 RUN_ANSWER_INVALID.
@OptIn(ExperimentalCoroutinesApi::class)
class ExperienceViewModelTest {
    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun withExperience(experience: Experience) {
        profiles.patch(ProfilePatch(experience = Patch.Set(experience)))
    }

    @Test
    fun `프로필을 불러오기 전에는 잘 모르겠어요를 보여 주지 않고 고르거나 넘어갈 수 없다`() =
        runTest {
            val gated = GatedProfiles(profiles)
            val onboarding = FakeOnboardingRepository(profiles)
            val viewModel = ExperienceViewModel(onboarding, gated)

            viewModel.selectRunAnswer(RunAnswerChoice.UNKNOWN)
            viewModel.submitRunAnswer()

            val state = viewModel.state.value
            assertFalse(state.loaded)
            assertFalse(RunAnswerChoice.UNKNOWN in state.runAnswerChoices)
            assertNull(state.runAnswer)
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `불러온 경험이 처음 달려요가 아니면 잘 모르겠어요가 없다`() =
        runTest {
            withExperience(Experience.CURRENT)

            val state = ExperienceViewModel(FakeOnboardingRepository(profiles), profiles).state.value

            assertTrue(state.loaded)
            assertEquals(RunAnswerChoice.entries - RunAnswerChoice.UNKNOWN, state.runAnswerChoices)
        }

    @Test
    fun `저장된 답이 불러온 경험에서 허용되지 않으면 미리 고르지 않는다`() =
        runTest {
            withExperience(Experience.CURRENT)
            val saved = OnboardingFixtures.interruptedAt(null).progress.copy(runAnswerChoice = RunAnswerChoice.UNKNOWN)

            val state = ExperienceViewModel(FakeOnboardingRepository(profiles, saved), profiles).state.value

            assertNull(state.runAnswer)
        }

    @Test
    fun `저장소가 RUN_ANSWER_INVALID를 돌려주면 답을 지우고 다시 고르라고 안내한다`() =
        runTest {
            withExperience(Experience.NEW)
            val onboarding = FakeOnboardingRepository(profiles)
            onboarding.failNext = DomainError.Validation(RunAnswerChoice.RUN_ANSWER_INVALID, "runAnswerChoice")
            val viewModel = ExperienceViewModel(onboarding, profiles)

            viewModel.selectRunAnswer(RunAnswerChoice.UNKNOWN)
            viewModel.submitRunAnswer()

            val state = viewModel.state.value
            assertNull(state.runAnswer)
            assertTrue(state.invalidAnswer)
            assertFalse(state.saveFailed)
        }

    /** [release] 전까지 observe()가 값을 내보내지 않는 프로필 저장소. */
    private class GatedProfiles(
        private val delegate: ProfileRepository,
    ) : ProfileRepository by delegate {
        private val gate = MutableStateFlow<UserProfile?>(null)

        override fun observe(): Flow<UserProfile> = gate.filterNotNull()
    }
}
