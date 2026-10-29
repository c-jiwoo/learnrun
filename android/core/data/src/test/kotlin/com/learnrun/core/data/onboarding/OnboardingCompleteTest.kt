package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeWeightRecordRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Duration

// T047·T100. 완료 조건(data-model 2절, FR-024·SC-002): 경험·맞춤 질문 답·축·주간 빈도, RECORD면 목표 거리, WEIGHT면 현재 체중.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingCompleteTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private lateinit var account: TestAccount
    private lateinit var repository: OnboardingRepository

    private val complete =
        UserProfile.initial(RunFixtures.USER_ID).copy(
            experience = Experience.NEW,
            continuousRunAnswerMinutes = 5,
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(30).toMillis()),
            weeklyFrequency = 2,
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository =
            OnboardingRepositoryImpl(
                account.databases,
                OutboxWriter(SeededIdGenerator(5)),
                NotStartedApi,
                clock,
                FakeWeightRecordRepository(),
            )
    }

    @After
    fun tearDown() = account.close()

    // 서버에서 복원한 프로필처럼 앱 검증 없이 넣는다.
    private suspend fun givenProfile(profile: UserProfile) = account.db.userProfileDao().upsert(profile.toEntity(null, null))

    private suspend fun givenReminderSaved(outcome: ReminderOutcome? = ReminderOutcome.ENABLED) {
        val progress =
            OnboardingProgress.start(account.userId, RunFixtures.START).copy(
                lastSavedStep = OnboardingStep.REMINDER,
                lastSavedAt = RunFixtures.START,
                reminderOutcome = outcome,
            )
        account.db.onboardingProgressDao().upsert(progress.toEntity(null))
    }

    private suspend fun progress() = account.db.onboardingProgressDao().get(account.userId.toString())!!

    private fun incomplete(field: String) = DomainError.Validation(OnboardingRepositoryImpl.ONBOARDING_INCOMPLETE, field)

    @Test
    fun `필수 값이 모두 있으면 COMPLETED와 완료 시각을 남긴다`() =
        runTest {
            givenProfile(complete)
            givenReminderSaved()
            clock.advance(Duration.ofSeconds(90))

            assertEquals(Unit, repository.complete().getOrNull())

            assertEquals(OnboardingStep.COMPLETED, progress().lastSavedStep)
            assertEquals(RunFixtures.START.plusSeconds(90), progress().completedAt)
            assertEquals(ReminderOutcome.ENABLED, progress().reminderOutcome)
            assertTrue(repository.observeCompleted().first())
        }

    @Test
    fun `알림 단계 결과가 없으면 SKIPPED로 남기고 완료한다`() =
        runTest {
            givenProfile(complete)
            givenReminderSaved(outcome = null)

            repository.complete()

            assertEquals(ReminderOutcome.SKIPPED, progress().reminderOutcome)
        }

    @Test
    fun `주간 빈도가 없으면 완료하지 않는다`() =
        runTest {
            givenProfile(complete.copy(weeklyFrequency = null))
            givenReminderSaved()

            assertEquals(incomplete("weeklyFrequency"), repository.complete().errorOrNull())
            assertNull(progress().completedAt)
            assertFalse(repository.observeCompleted().first())
        }

    @Test
    fun `경험이나 맞춤 질문 답이 없으면 완료하지 않는다`() =
        runTest {
            givenProfile(complete.copy(experience = null))
            givenReminderSaved()
            assertEquals(incomplete("experience"), repository.complete().errorOrNull())

            givenProfile(complete.copy(continuousRunAnswerMinutes = null))
            assertEquals(incomplete("continuousRunAnswerMinutes"), repository.complete().errorOrNull())
        }

    @Test
    fun `축이 없으면 완료하지 않는다`() =
        runTest {
            givenProfile(complete.copy(axis = null, goal = null))
            givenReminderSaved()

            assertEquals(incomplete("axis"), repository.complete().errorOrNull())
        }

    @Test
    fun `기록 줄이기인데 목표 거리가 없으면 완료하지 않는다`() =
        runTest {
            givenProfile(complete.copy(axis = Axis.RECORD, targetDistanceMeters = null, goal = null))
            givenReminderSaved()

            assertEquals(incomplete("targetDistanceMeters"), repository.complete().errorOrNull())
        }

    @Test
    fun `체중 줄이기는 현재 체중이 있으면 완료한다`() =
        runTest {
            givenProfile(complete.copy(axis = Axis.WEIGHT, goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0), currentWeightKg = 70.0))
            givenReminderSaved()

            assertNull(repository.complete().errorOrNull())
            assertNotNull(progress().completedAt)
        }

    @Test
    fun `체중 줄이기인데 현재 체중이 없으면 완료하지 않는다`() =
        runTest {
            givenProfile(complete.copy(axis = Axis.WEIGHT, goal = null, currentWeightKg = null))
            givenReminderSaved()

            assertEquals(incomplete("currentWeightKg"), repository.complete().errorOrNull())
            assertNull(progress().completedAt)
        }

    @Test
    fun `완료 조건 검사는 프로필을 바꾸지 않는다`() =
        runTest {
            givenProfile(complete.copy(weeklyFrequency = null))
            givenReminderSaved()
            val before =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()

            repository.complete()

            assertEquals(
                before,
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain(),
            )
        }

    private object NotStartedApi : OnboardingApi {
        override suspend fun getOnboarding(): Response<OnboardingProgressDto> = Response.error(404, "{}".toResponseBody())

        override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> =
            throw UnsupportedOperationException("T092 전에는 보내지 않는다")
    }
}
