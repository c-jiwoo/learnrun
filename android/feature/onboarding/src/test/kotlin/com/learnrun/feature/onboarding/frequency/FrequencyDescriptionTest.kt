package com.learnrun.feature.onboarding.frequency

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

// quickstart 3-1(spec US3 AS1): 경험·기본값과 관계없이 제목 "일주일에 몇 회 달릴까요?"만 두고, 제목과 같은 말인 설명과
// 범위 안내(끝에 닿으면 −/+ 키가 막힌다), 3회를 권하는 문구는 없다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FrequencyDescriptionTest {
    @get:Rule
    val compose = createComposeRule()

    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))

    private fun setFrequency(experience: Experience) {
        runBlocking { profiles.patch(ProfilePatch(experience = Patch.Set(experience))) }
        val viewModel = FrequencyViewModel(FakeOnboardingRepository(profiles), profiles)
        compose.setContent { LearnRunTheme(darkTheme = false) { FrequencyRoute(viewModel, onNext = {}) } }
    }

    private fun assertTitleOnly(count: String) {
        compose.onNodeWithTag(FrequencyTestTags.COUNT).assertTextEquals(count)
        compose.onNodeWithText(TITLE).assertExists()
        compose.onNodeWithText(OLD_DESCRIPTION).assertDoesNotExist()
        compose.onNodeWithText(OLD_RANGE, substring = true).assertDoesNotExist()
        compose.onNodeWithText(OLD_RECOMMENDATION, substring = true).assertDoesNotExist()
    }

    @Test
    fun `처음 달려요는 기본값 2와 제목만 보인다`() {
        setFrequency(Experience.NEW)
        assertTitleOnly("2")
    }

    @Test
    fun `가끔 달려요는 기본값 2와 제목만 보인다`() {
        setFrequency(Experience.PAST)
        assertTitleOnly("2")
    }

    @Test
    fun `꾸준히 달려요는 기본값 3과 제목만 보인다`() {
        setFrequency(Experience.CURRENT)
        assertTitleOnly("3")
    }

    private companion object {
        const val TITLE = "일주일에 몇 회 달릴까요?"
        const val OLD_DESCRIPTION = "일주일에 몇 번 달릴지 정해요."
        const val OLD_RANGE = "사이로 정할 수 있어요"
        const val OLD_RECOMMENDATION = "3번을 권해요"
    }
}
