package com.learnrun.core.data.onboarding

import androidx.room.withTransaction
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeWeightRecordRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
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

// T061. 온보딩 WEIGHT 목표 저장(FR-010, research R10): 체중은 011 addManual(input, ONBOARDING)로만 저장하고,
// 목표·진행 상태와 같은 Room 트랜잭션에서 쓴다. 002는 currentWeightKg를 직접 patch하지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightGoalSaveTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val weights = FakeWeightRecordRepository()
    private lateinit var account: TestAccount
    private lateinit var repository: OnboardingRepositoryImpl

    private val weightGoal = Goal(Axis.WEIGHT, targetWeightKg = 65.0, periodWeeks = 8)

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = OnboardingRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(61)), NotStartedApi, clock, weights)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun saveThroughRunAnswer() {
        repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.PAST))
        repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10))
    }

    private fun weightAnswer(currentWeightKg: Double?) =
        OnboardingStepInput.GoalAnswer(
            axis = Axis.WEIGHT,
            goal = ProfilePatch(axis = Patch.Set(Axis.WEIGHT), targetDistanceMeters = Patch.Set(null), goal = Patch.Set(weightGoal)),
            currentWeightKg = currentWeightKg,
            recommendedAxis = Axis.DURATION,
        )

    private suspend fun profile() = account.db.userProfileDao().get(account.userId.toString())!!

    private suspend fun progress() = account.db.onboardingProgressDao().get(account.userId.toString())!!

    private suspend fun profileOutboxPayloads() = account.outbox().filter { it.kind == OutboxKind.PROFILE }.map { it.payload }

    @Test
    fun `WEIGHT 목표를 저장하면 addManual(ONBOARDING)을 트랜잭션 안에서 한 번 부르고 목표와 진행 상태를 함께 쓴다`() =
        runTest {
            saveThroughRunAnswer()
            var inTransaction = false
            weights.onAddManual = { inTransaction = account.db.inTransaction() }

            val saved = repository.saveStep(weightAnswer(currentWeightKg = 70.2)).getOrNull()!!

            assertEquals(
                listOf(
                    FakeWeightRecordRepository.ManualCall(
                        ManualWeightInput(RunFixtures.START, RunFixtures.SEOUL, 70.2),
                        WeightEntryPoint.ONBOARDING,
                    ),
                ),
                weights.manualCalls,
            )
            assertTrue(inTransaction)
            assertEquals(OnboardingStep.GOAL, saved.lastSavedStep)
            assertEquals(OnboardingStep.GOAL, progress().lastSavedStep)
            assertEquals(Axis.WEIGHT, profile().axis)
            assertEquals(weightGoal, profile().toDomain().goal)
        }

    @Test
    fun `002는 프로필 currentWeightKg를 직접 patch하지 않는다`() =
        runTest {
            saveThroughRunAnswer()

            repository.saveStep(weightAnswer(currentWeightKg = 70.2))

            // 현재 체중은 011 addManual이 같은 트랜잭션에서 바꾼다. fake는 프로필을 건드리지 않으므로 비어 있어야 한다.
            assertNull(profile().currentWeightKg)
            assertFalse(profileOutboxPayloads().any { "currentWeightKg" in it })
        }

    @Test
    fun `addManual이 실패하면 목표와 진행 상태도 저장하지 않는다`() =
        runTest {
            saveThroughRunAnswer()
            val outboxBefore = account.outbox().size
            weights.failure = DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "weightKg")

            val result = repository.saveStep(weightAnswer(currentWeightKg = 70.2))

            assertEquals(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "weightKg"), result.errorOrNull())
            assertEquals(OnboardingStep.RUN_ANSWER, progress().lastSavedStep)
            assertNull(profile().axis)
            assertNull(profile().goal)
            assertEquals(outboxBefore, account.outbox().size)
        }

    @Test
    fun `WEIGHT인데 현재 체중이 없으면 저장하지 않는다`() =
        runTest {
            saveThroughRunAnswer()

            val result = repository.saveStep(weightAnswer(currentWeightKg = null))

            assertEquals(DomainError.Validation(ValidationCodes.REQUIRED, "currentWeightKg"), result.errorOrNull())
            assertTrue(weights.manualCalls.isEmpty())
            assertEquals(OnboardingStep.RUN_ANSWER, progress().lastSavedStep)
        }

    @Test
    fun `달리기 축 목표는 체중을 저장하지 않는다`() =
        runTest {
            saveThroughRunAnswer()

            repository.saveStep(
                OnboardingStepInput.GoalAnswer(
                    axis = Axis.DURATION,
                    goal =
                        ProfilePatch(
                            axis = Patch.Set(Axis.DURATION),
                            targetDistanceMeters = Patch.Set(null),
                            goal = Patch.Set(Goal(Axis.DURATION, durationMs = Duration.ofMinutes(30).toMillis())),
                        ),
                    currentWeightKg = null,
                    recommendedAxis = Axis.DURATION,
                ),
            )

            assertTrue(weights.manualCalls.isEmpty())
            assertEquals(OnboardingStep.GOAL, progress().lastSavedStep)
        }

    @Test
    fun `실제 011 저장소로 체중 기록과 현재 체중 목표 진행 상태를 함께 저장한다`() =
        runTest {
            val ids = SeededIdGenerator(6202)
            val outbox = OutboxWriter(ids)
            val realWeights = WeightRecordRepositoryImpl(account.databases, outbox, clock, ids)
            repository = OnboardingRepositoryImpl(account.databases, outbox, NotStartedApi, clock, realWeights)
            saveThroughRunAnswer()

            assertTrue(repository.saveStep(weightAnswer(70.2)).getOrNull() != null)

            assertEquals(1, realWeights.observeAll().first().size)
            assertEquals(
                70.2,
                realWeights
                    .observeAll()
                    .first()
                    .single()
                    .weightKg,
                0.0,
            )
            assertEquals(70.2, profile().currentWeightKg!!, 0.0)
            assertEquals(weightGoal, profile().toDomain().goal)
            assertEquals(OnboardingStep.GOAL, progress().lastSavedStep)
            // 현재 체중 patch는 011이 만든 한 행뿐이다. 002 직접 쓰기 금지는 위 fake 테스트로도 검증한다.
            assertEquals(1, profileOutboxPayloads().count { "currentWeightKg" in it })
        }

    @Test
    fun `GOAL 단계를 같은 체중으로 다시 저장하면 체중 기록을 더 만들지 않고 체중이 바뀌면 만든다`() =
        runTest {
            val ids = SeededIdGenerator(6204)
            val outbox = OutboxWriter(ids)
            val realWeights = WeightRecordRepositoryImpl(account.databases, outbox, clock, ids)
            repository = OnboardingRepositoryImpl(account.databases, outbox, NotStartedApi, clock, realWeights)
            saveThroughRunAnswer()

            assertTrue(repository.saveStep(weightAnswer(70.2)).getOrNull() != null)
            assertTrue(repository.saveStep(weightAnswer(70.2)).getOrNull() != null)
            assertEquals(1, realWeights.observeAll().first().size)

            assertTrue(repository.saveStep(weightAnswer(71.0)).getOrNull() != null)
            assertEquals(2, realWeights.observeAll().first().size)
            assertEquals(71.0, profile().currentWeightKg!!, 0.0)
        }

    @Test
    fun `실제 체중 저장 뒤 진행 상태 쓰기가 실패하면 기존 프로필 진행 원본 outbox를 모두 보존한다`() =
        runTest {
            val ids = SeededIdGenerator(6203)
            val outbox = OutboxWriter(ids)
            val realWeights = WeightRecordRepositoryImpl(account.databases, outbox, clock, ids)
            var weightSaved = false
            val observedWeights =
                object : WeightRecordRepository by realWeights {
                    override suspend fun addManual(
                        input: ManualWeightInput,
                        entryPoint: WeightEntryPoint,
                    ) = realWeights.addManual(input, entryPoint).also { weightSaved = it is DomainResult.Success }
                }
            repository = OnboardingRepositoryImpl(account.databases, outbox, NotStartedApi, clock, observedWeights)
            saveThroughRunAnswer()
            assertTrue(
                realWeights.addManual(
                    ManualWeightInput(clock.now().minusSeconds(86_400), clock.zoneId(), 72.0),
                    WeightEntryPoint.RECORDS,
                ) is DomainResult.Success,
            )
            val profileBefore = profile()
            val progressBefore = progress()
            val weightsBefore = realWeights.observeAll().first()
            val outboxBefore = account.outbox()
            account.failOn("onboarding_progress", "UPDATE")
            try {
                val result = repository.saveStep(weightAnswer(70.2))

                assertTrue(weightSaved)
                assertEquals(DomainError.Unavailable(), result.errorOrNull())
                assertEquals(profileBefore, profile())
                assertEquals(progressBefore, progress())
                assertEquals(weightsBefore, realWeights.observeAll().first())
                assertEquals(outboxBefore, account.outbox())
            } finally {
                account.clearFailures("onboarding_progress", "UPDATE")
            }
        }

    @Test
    fun onboarding_real_weight_save_and_guarded_sync_do_not_deadlock() =
        runTest {
            val ids = SeededIdGenerator(6201)
            val outbox = OutboxWriter(ids)
            val realWeights = WeightRecordRepositoryImpl(account.databases, outbox, clock, ids)
            val reachedWeight = CompletableDeferred<Unit>()
            val continueWeight = CompletableDeferred<Unit>()
            val guardedWriterEntered = CompletableDeferred<Unit>()
            val gatedWeights =
                object : WeightRecordRepository by realWeights {
                    override suspend fun addManual(
                        input: ManualWeightInput,
                        entryPoint: WeightEntryPoint,
                    ) = run {
                        reachedWeight.complete(Unit)
                        continueWeight.await()
                        realWeights.addManual(input, entryPoint)
                    }
                }
            repository = OnboardingRepositoryImpl(account.databases, outbox, NotStartedApi, clock, gatedWeights)
            saveThroughRunAnswer()
            val opened = checkNotNull(account.databases.current.value)
            val save = backgroundScope.async { repository.saveStep(weightAnswer(70.2)) }
            reachedWeight.await()
            // Same provider -> Room transaction order as a WeightRecordsSync response write.
            val writer =
                backgroundScope.async {
                    account.databases.withOpened(opened) {
                        guardedWriterEntered.complete(Unit)
                        account.db.withTransaction { account.db.weightRecordDao().listAll(account.userId.toString()) }
                    }
                }
            try {
                guardedWriterEntered.await()
                continueWeight.complete(Unit)
                val completed =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        kotlinx.coroutines.withTimeoutOrNull(10_000) {
                            save.await()
                            writer.await()
                            true
                        }
                    }
                assertEquals("Real onboarding and guarded sync must both finish without a lock cycle", true, completed)
                assertEquals(
                    1,
                    account.db
                        .weightRecordDao()
                        .listAll(account.userId.toString())
                        .size,
                )
                assertEquals(70.2, checkNotNull(profile().currentWeightKg), 0.0)
                assertEquals(OnboardingStep.GOAL, progress().lastSavedStep)
            } finally {
                writer.cancelAndJoin()
                save.cancelAndJoin()
            }
        }

    private object NotStartedApi : OnboardingApi {
        override suspend fun getOnboarding(): Response<OnboardingProgressDto> = Response.error(404, "{}".toResponseBody())

        override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> =
            throw UnsupportedOperationException("전송은 이 테스트 범위가 아니다")
    }
}
