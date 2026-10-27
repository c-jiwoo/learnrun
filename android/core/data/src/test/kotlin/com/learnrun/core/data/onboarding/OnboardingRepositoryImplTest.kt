package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeWeightRecordRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Duration

// T015. 001 TestAccount의 in-memory 계정 DB를 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingRepositoryImplTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(2)
    private val api = StubOnboardingApi()
    private lateinit var account: TestAccount
    private lateinit var repository: OnboardingRepositoryImpl

    private val thirtyMinutes = Duration.ofMinutes(30).toMillis()

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = newRepository()
    }

    @After
    fun tearDown() = account.close()

    private fun newRepository() = OnboardingRepositoryImpl(account.databases, OutboxWriter(ids), api, clock, FakeWeightRecordRepository())

    private fun goalPatch(goal: Goal) =
        ProfilePatch(axis = Patch.Set(goal.axis), targetDistanceMeters = Patch.Set(null), goal = Patch.Set(goal))

    private suspend fun profile() = account.db.userProfileDao().get(account.userId.toString())

    private suspend fun progress() = account.db.onboardingProgressDao().get(account.userId.toString())

    private suspend fun profileOutbox() = account.outbox().filter { it.kind == OutboxKind.PROFILE }

    private suspend fun saveThroughGoal(experience: Experience = Experience.NEW) {
        repository.saveStep(OnboardingStepInput.ExperienceAnswer(experience))
        repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10))
        repository.saveStep(
            OnboardingStepInput.GoalAnswer(
                axis = Axis.DURATION,
                goal = goalPatch(Goal(Axis.DURATION, durationMs = thirtyMinutes)),
                currentWeightKg = null,
                recommendedAxis = Axis.DURATION,
            ),
        )
    }

    // 완료 조건(경험·맞춤 질문·달리기 축·주간 빈도)을 모두 채운다.
    private suspend fun saveAllSteps() {
        saveThroughGoal()
        repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(count = 2, recommended = 2))
        repository.saveStep(OnboardingStepInput.ReminderAnswer(ReminderOutcome.SKIPPED))
    }

    @Test
    fun `첫 화면에 들어오면 시작 시각을 남긴다`() =
        runTest {
            val observed = repository.observe().first()

            assertNull(observed.lastSavedStep)
            assertEquals(RunFixtures.START, observed.startedAt)
            assertEquals(RunFixtures.START, progress()!!.startedAt)
        }

    @Test
    fun `경험을 저장하면 프로필·profile outbox·진행 상태를 함께 쓴다`() =
        runTest {
            repository.observe().first()
            clock.advance(Duration.ofSeconds(20))

            val saved = repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.PAST)).getOrNull()!!

            assertEquals(Experience.PAST, profile()!!.experience)
            assertEquals(1, profileOutbox().size)
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.REGISTERED })
            assertEquals(OnboardingStep.EXPERIENCE, saved.lastSavedStep)
            assertEquals(RunFixtures.START, saved.startedAt)
            assertEquals(RunFixtures.START.plusSeconds(20), progress()!!.lastSavedAt)
        }

    @Test
    fun `진행 상태를 못 쓰면 프로필과 outbox도 남기지 않는다`() =
        runTest {
            repository.observe().first()
            account.failOn("onboarding_progress", "UPDATE")

            val result = repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))

            assertEquals(DomainError.Unavailable(), result.errorOrNull())
            assertNull(profile()?.experience)
            assertEquals(0, profileOutbox().size)
            assertNull(progress()!!.lastSavedStep)
        }

    @Test
    fun `맞춤 질문 답이 경험과 맞지 않으면 아무것도 저장하지 않는다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.PAST))

            val result = repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.UNKNOWN))

            assertEquals(DomainError.Validation(RunAnswerChoice.RUN_ANSWER_INVALID, "runAnswerChoice"), result.errorOrNull())
            assertNull(profile()!!.continuousRunAnswerMinutes)
            assertEquals(OnboardingStep.EXPERIENCE, progress()!!.lastSavedStep)
            assertEquals(1, profileOutbox().size)
        }

    @Test
    fun `경험을 바꿔 기존 맞춤 질문 답이 허용되지 않으면 답과 프로필 분을 비우고 맞춤 질문부터 이어 간다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.UNKNOWN))

            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.PAST))

            assertEquals(Experience.PAST, profile()!!.experience)
            assertNull(profile()!!.continuousRunAnswerMinutes)
            assertNull(progress()!!.runAnswerChoice)
            assertEquals(OnboardingStep.RUN_ANSWER, progress()!!.lastSavedStep)
            assertEquals(OnboardingStep.RUN_ANSWER, newRepository().observe().first().resumeStep())
        }

    @Test
    fun `경험을 바꿔도 허용되는 맞춤 질문 답은 그대로 둔다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10))

            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.CURRENT))

            assertEquals(5, profile()!!.continuousRunAnswerMinutes)
            assertEquals(RunAnswerChoice.FROM_5_TO_10, progress()!!.runAnswerChoice)
            assertEquals(OnboardingStep.GOAL, newRepository().observe().first().resumeStep())
        }

    @Test
    fun `경험을 먼저 저장하지 않으면 맞춤 질문 답을 받지 않는다`() =
        runTest {
            val result = repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.UNDER_5))

            assertEquals(DomainError.Validation(ValidationCodes.REQUIRED, "experience"), result.errorOrNull())
            assertEquals(0, profileOutbox().size)
        }

    @Test
    fun `맞춤 질문 답은 분으로 프로필에, 선택지 원문은 진행 상태에 남긴다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.UNKNOWN))

            assertEquals(0, profile()!!.continuousRunAnswerMinutes)
            assertEquals(RunAnswerChoice.UNKNOWN, progress()!!.runAnswerChoice)
        }

    @Test
    fun `목표를 저장하면 축·목표를 프로필에 쓰고 추천 유지 여부를 남긴다`() =
        runTest {
            saveThroughGoal()

            val stored = profile()!!
            assertEquals(Axis.DURATION, stored.axis)
            assertEquals(Goal(Axis.DURATION, durationMs = thirtyMinutes), stored.goal?.toDomain())
            assertEquals(Axis.DURATION, progress()!!.recommendedAxis)
            assertEquals(true, progress()!!.axisKeptDefault)
        }

    @Test
    fun `추천과 다른 축을 고르면 axisKeptDefault는 false다`() =
        runTest {
            repository.saveStep(
                OnboardingStepInput.GoalAnswer(
                    axis = Axis.DISTANCE,
                    goal = goalPatch(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                    currentWeightKg = null,
                    recommendedAxis = Axis.DURATION,
                ),
            )

            assertEquals(false, progress()!!.axisKeptDefault)
        }

    @Test
    fun `주간 빈도를 저장하면 추천값과 유지 여부를 남긴다`() =
        runTest {
            saveThroughGoal()
            repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(count = 3, recommended = 2))

            assertEquals(3, profile()!!.weeklyFrequency)
            assertEquals(2, progress()!!.recommendedWeeklyFrequency)
            assertEquals(false, progress()!!.weeklyFrequencyKeptDefault)
        }

    @Test
    fun `주간 빈도를 저장한 뒤 목표로 돌아가 다시 저장할 수 있고 단계는 줄지 않는다`() =
        runTest {
            saveThroughGoal()
            repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(count = 2, recommended = 2))

            val result =
                repository.saveStep(
                    OnboardingStepInput.GoalAnswer(
                        axis = Axis.DURATION,
                        goal = goalPatch(Goal(Axis.DURATION, durationMs = Duration.ofMinutes(40).toMillis())),
                        currentWeightKg = null,
                        recommendedAxis = Axis.DURATION,
                    ),
                )

            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, result.getOrNull()!!.lastSavedStep)
            assertEquals(Duration.ofMinutes(40).toMillis(), profile()!!.goal?.durationMs)
        }

    @Test
    fun `알림 단계는 결과만 남기고 프로필은 바꾸지 않는다`() =
        runTest {
            saveThroughGoal()
            repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(count = 2, recommended = 2))
            val before = profileOutbox().size

            repository.saveStep(OnboardingStepInput.ReminderAnswer(ReminderOutcome.SKIPPED))

            assertEquals(ReminderOutcome.SKIPPED, progress()!!.reminderOutcome)
            assertEquals(before, profileOutbox().size)
        }

    @Test
    fun `앱을 다시 켜면 마지막 저장 단계의 다음 단계부터 이어 간다`() =
        runTest {
            saveThroughGoal()

            val restarted = newRepository().observe().first()

            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, restarted.resumeStep())
            assertFalse(newRepository().observeCompleted().first())
        }

    @Test
    fun `로컬에 진행 상태가 없으면 서버 값으로 복원한다`() =
        runTest {
            api.stored = serverProgress(OnboardingStep.GOAL)

            val restored = repository.observe().first()

            assertEquals(OnboardingStep.GOAL, restored.lastSavedStep)
            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, restored.resumeStep())
            assertEquals(3L, progress()!!.revision)
        }

    @Test
    fun `서버가 시작 전이라고 답하면 지금 시각으로 시작 행을 만든다`() =
        runTest {
            val observed = repository.observe().first()

            assertNull(observed.lastSavedStep)
            assertEquals(RunFixtures.START, progress()!!.startedAt)
        }

    @Test
    fun `복원 GET이 실패하면 행을 만들지 않고 시작 상태만 보여 준다`() =
        runTest {
            api.fail = true

            val observed = repository.observe().first()

            assertNull(observed.lastSavedStep)
            assertEquals(RunFixtures.START, observed.startedAt)
            assertNull(progress())
        }

    @Test
    fun `복원에 실패했으면 다음에 관찰할 때 다시 복원한다`() =
        runTest {
            api.fail = true
            repository.observe().first()

            api.fail = false
            api.stored = serverProgress(OnboardingStep.GOAL)
            val restored = newRepository().observe().first()

            assertEquals(OnboardingStep.GOAL, restored.lastSavedStep)
            assertEquals(3L, progress()!!.revision)
        }

    @Test
    fun `복원 응답이 늦으면 오래 기다리지 않는다`() =
        runTest {
            api.delayMs = 60_000

            val observed = repository.observe().first()

            assertNull(observed.lastSavedStep)
            assertNull(progress())
            assertTrue(testScheduler.currentTime < 60_000)
        }

    @Test
    fun `복원에 실패한 뒤 첫 저장은 첫 화면 진입 시각을 시작 시각으로 남긴다`() =
        runTest {
            api.fail = true
            repository.observe().first()
            clock.advance(Duration.ofSeconds(30))

            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))

            assertEquals(RunFixtures.START, progress()!!.startedAt)
            assertEquals(RunFixtures.START.plusSeconds(30), progress()!!.lastSavedAt)
        }

    @Test
    fun `완료하면 COMPLETED와 완료 시각을 남기고 observeCompleted가 true가 된다`() =
        runTest {
            saveAllSteps()
            clock.advance(Duration.ofSeconds(40))

            val result = repository.complete()

            assertEquals(Unit, result.getOrNull())
            assertEquals(OnboardingStep.COMPLETED, progress()!!.lastSavedStep)
            assertEquals(RunFixtures.START.plusSeconds(40), progress()!!.completedAt)
            assertTrue(repository.observeCompleted().first())
        }

    @Test
    fun `완료 뒤 단계 저장은 실패하고 프로필과 outbox를 바꾸지 않는다`() =
        runTest {
            saveAllSteps()
            repository.complete()
            val profileBefore = profile()
            val outboxBefore = account.outbox()

            val result = repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(count = 4, recommended = 2))

            assertEquals(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "lastSavedStep"), result.errorOrNull())
            assertEquals(profileBefore, profile())
            assertEquals(outboxBefore, account.outbox())
            assertEquals(OnboardingStep.COMPLETED, progress()!!.lastSavedStep)
        }

    private fun serverProgress(step: OnboardingStep) =
        OnboardingProgressDto(
            userId = account.userId.value,
            revision = 3,
            updatedAt = RunFixtures.START.minusSeconds(3600),
            lastSavedStep = step.name,
            startedAt = RunFixtures.START.minusSeconds(7200),
            lastSavedAt = RunFixtures.START.minusSeconds(3600),
            completedAt = null,
            runAnswerChoice = RunAnswerChoice.FROM_5_TO_10.name,
            recommendedAxis = Axis.DURATION.name,
            axisKeptDefault = true,
            recommendedWeeklyFrequency = null,
            weeklyFrequencyKeptDefault = null,
            reminderOutcome = null,
        )

    /** GET만 쓰는 스텁. [stored]가 null이면 시작 전 계정(revision 0)으로 답한다. */
    private inner class StubOnboardingApi : OnboardingApi {
        var stored: OnboardingProgressDto? = null
        var fail = false
        var delayMs = 0L

        override suspend fun getOnboarding(): Response<OnboardingProgressDto> =
            when {
                delayMs > 0 -> {
                    delay(delayMs)
                    Response.success(stored)
                }

                fail -> {
                    Response.error(503, "{}".toResponseBody())
                }

                else -> {
                    Response.success(stored ?: serverProgress(OnboardingStep.EXPERIENCE).copy(revision = 0, lastSavedStep = null))
                }
            }

        override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> =
            throw UnsupportedOperationException("T092 전에는 보내지 않는다")
    }
}
