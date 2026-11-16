package com.learnrun.feature.onboarding.experience

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingStepInput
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.ZoneId

// 리뷰 반영: 프로필을 불러오기 전 선택, 불러온 경험 미리 고르기, 저장 실패 안내.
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
    fun `프로필을 불러오기 전에는 고르거나 넘어갈 수 없다`() =
        runTest {
            val gated = GatedProfiles(profiles)
            val onboarding = FakeOnboardingRepository(profiles)
            val viewModel = ExperienceViewModel(onboarding, gated)

            viewModel.selectExperience(Experience.NEW)
            viewModel.submitExperience()

            val state = viewModel.state.value
            assertFalse(state.loaded)
            assertEquals(null, state.experience)
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `저장된 경험이 있으면 미리 고른 상태로 보여 준다`() =
        runTest {
            withExperience(Experience.CURRENT)

            val state = ExperienceViewModel(FakeOnboardingRepository(profiles), profiles).state.value

            assertTrue(state.loaded)
            assertEquals(Experience.CURRENT, state.experience)
        }

    @Test
    fun `저장에 실패하면 고른 경험을 두고 다시 시도하라고 안내한다`() =
        runTest {
            val onboarding = FakeOnboardingRepository(profiles)
            onboarding.failNext = DomainError.Validation("REQUIRED", "experience")
            val viewModel = ExperienceViewModel(onboarding, profiles)

            viewModel.selectExperience(Experience.NEW)
            viewModel.submitExperience()

            val state = viewModel.state.value
            assertEquals(Experience.NEW, state.experience)
            assertTrue(state.saveFailed)
            assertFalse(state.saving)
        }

    /** [release] 전까지 observe()가 값을 내보내지 않는 프로필 저장소. */
    private class GatedProfiles(
        private val delegate: ProfileRepository,
    ) : ProfileRepository by delegate {
        private val gate = MutableStateFlow<UserProfile?>(null)

        override fun observe(): Flow<UserProfile> = gate.filterNotNull()
    }
}
