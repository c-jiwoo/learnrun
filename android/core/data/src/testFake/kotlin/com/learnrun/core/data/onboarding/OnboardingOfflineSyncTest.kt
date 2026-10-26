package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.onboarding.remote.FakeOnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.onboarding.remote.toFieldsDto
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingOfflineSyncTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private lateinit var account: TestAccount
    private lateinit var foundation: FakeFoundationApi
    private lateinit var remote: FakeOnboardingApi
    private lateinit var repository: OnboardingRepositoryImpl
    private val calls = mutableListOf<String>()
    private var completionField: String? = null
    private var failProfile = false
    private var failGet = false
    private var loseAck = false
    private val sent = mutableListOf<OnboardingProgressMutationDto>()
    private lateinit var api: OnboardingApi
    private lateinit var profiles: FoundationApi

    @Before fun setUp() {
        account = TestAccount.open()
        foundation = FakeFoundationApi(clock, userId = account.userId.value)
        remote = FakeOnboardingApi(clock, account.userId.value)
        api =
            object : OnboardingApi by remote {
                override suspend fun getOnboarding(): Response<OnboardingProgressDto> =
                    if (failGet) Response.error(503, "{}".toResponseBody()) else remote.getOnboarding()

                override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                    calls += "onboarding"
                    sent += body
                    if (body.progress.completedAt != null && completionField != null) {
                        return Response.error(
                            422,
                            """{"error":{"code":"ONBOARDING_INCOMPLETE","message":"missing","traceId":"test","details":{"field":"$completionField"}}}"""
                                .toResponseBody(),
                        )
                    }
                    val response = remote.putOnboarding(body)
                    if (loseAck) {
                        loseAck = false
                        throw java.net.SocketTimeoutException("lost ack")
                    }
                    return response
                }
            }
        profiles =
            object : FoundationApi by foundation {
                override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> {
                    calls += "profile"
                    if (failProfile) return Response.error(422, "{}".toResponseBody())
                    return foundation.patchProfile(body)
                }
            }
        repository = OnboardingRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(92)), api, clock)
    }

    @After fun tearDown() = account.close()

    private fun coordinator(scope: kotlinx.coroutines.CoroutineScope) =
        SyncCoordinatorImpl(
            account.databases,
            profiles,
            SessionRefresher { false },
            object : SyncScheduler {
                override fun enqueue(
                    userId: Id,
                    delay: java.time.Duration,
                ) = Unit

                override fun cancel(userId: Id) = Unit
            },
            clock,
            scope,
            registered = setOf(OnboardingMutation(api)),
        )

    private suspend fun completeOffline() {
        assertNotNull(repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW)).getOrNull())
        repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10))
        repository.saveStep(
            OnboardingStepInput.GoalAnswer(
                Axis.DURATION,
                ProfilePatch(axis = Patch.Set(Axis.DURATION), goal = Patch.Set(Goal(Axis.DURATION, durationMs = 1_800_000))),
                null,
                Axis.DURATION,
            ),
        )
        repository.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(2, 2))
        repository.saveStep(OnboardingStepInput.ReminderAnswer(ReminderOutcome.SKIPPED))
        assertEquals(Unit, repository.complete().getOrNull())
    }

    @Test fun `오프라인 완료 후 profile 다음 진행 상태를 보내고 재설치하면 완료를 복원한다`() =
        runTest {
            completeOffline()
            assertNull(remote.storedProgress())
            assertTrue(repository.observeCompleted().first())
            coordinator(backgroundScope).syncNow()
            assertEquals(List(4) { "profile" } + List(6) { "onboarding" }, calls)
            assertTrue(account.outbox().isEmpty())
            val local = account.db.onboardingProgressDao().get(account.userId.toString())!!
            assertEquals(remote.storedProgress()!!.toDomain(), local.toDomain())
            assertEquals(remote.storedProgress()!!.revision, local.revision)
            assertEquals(remote.storedProgress()!!.updatedAt, local.updatedAt)
            assertEquals(
                2,
                foundation
                    .getProfile()
                    .body()!!
                    .profile.fields.weeklyFrequency,
            )
            // 재설치처럼 빈 계정 DB를 열되 서버 상태는 유지한다.
            account.close()
            account = TestAccount.open()
            val restored = OnboardingRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(93)), api, clock)
            assertTrue(restored.observe().first().isCompleted)
            assertTrue(restored.observeCompleted().first())
            assertNull(restored.observe().first().resumeStep())
        }

    @Test fun `복원 GET 실패 뒤 로컬 저장의 첫 PUT이 충돌하면 서버 상태를 우선하고 오래된 snapshot을 정리한다`() =
        runTest {
            val server =
                OnboardingProgress
                    .start(
                        account.userId,
                        clock.now(),
                    ).copy(lastSavedStep = OnboardingStep.GOAL, runAnswerChoice = RunAnswerChoice.OVER_30)
            remote.putOnboarding(OnboardingProgressMutationDto(java.util.UUID.randomUUID(), 0, server.toFieldsDto()))
            failGet = true
            repository.observe().first()
            completeOffline()
            failGet = false
            coordinator(backgroundScope).syncNow()
            assertEquals(server, repository.observe().first())
            assertEquals(1, calls.count { it == "onboarding" })
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `앞선 profile PATCH 거절로 완료 PUT이 422면 완료를 되돌리고 누락 필드 단계로 보낸다`() =
        runTest {
            completeOffline()
            failProfile = true
            completionField = "weeklyFrequency"
            coordinator(backgroundScope).syncNow()
            assertFalse(repository.observeCompleted().first())
            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, repository.observe().first().resumeStep())
            assertTrue(account.outbox().any { it.kind == OutboxKind.REGISTERED && it.lastError != null })
        }

    @Test fun `서버 저장 뒤 응답을 잃어도 같은 mutation 본문으로 재전송한다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            loseAck = true
            val sync = coordinator(backgroundScope)
            sync.syncNow()
            clock.advance(java.time.Duration.ofMinutes(5))
            sync.syncNow()
            assertEquals(2, sent.size)
            assertEquals(sent[0], sent[1])
            assertEquals(1L, remote.storedProgress()!!.revision)
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `늦은 ack는 전송 중 저장한 다음 단계 값을 덮어쓰지 않는다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            val row = account.outbox().single { it.kind == OutboxKind.REGISTERED }
            val mutation = OnboardingMutation(api)
            val request = mutation.prepare(account.db, account.userId, row)
            val ack = request().body()!!
            repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.OVER_30))
            account.db.outboxDao().delete(row.mutationId)
            mutation.ack(account.db, account.userId, row, ack.copy(progress = ack.progress.copy(changeSeq = 42)))
            assertEquals(RunAnswerChoice.OVER_30, repository.observe().first().runAnswerChoice)
            assertEquals(
                42L,
                account.db
                    .onboardingProgressDao()
                    .get(account.userId.toString())!!
                    .changeSeq,
            )
            assertEquals(
                1L,
                account.db
                    .onboardingProgressDao()
                    .get(account.userId.toString())!!
                    .revision,
            )
        }

    @Test fun `PUT 성공 응답의 body가 비면 행을 격리하고 run을 보낸다`() = invalidResponseDoesNotStopRun(restore = false) { null }

    @Test fun `PUT 성공 응답의 userId가 다르면 행을 격리하고 run을 보낸다`() =
        invalidResponseDoesNotStopRun(restore = false) { it.copy(userId = java.util.UUID.randomUUID()) }

    @Test fun `PUT 성공 응답의 단계가 잘못되면 행을 격리하고 run을 보낸다`() =
        invalidResponseDoesNotStopRun(
            restore = false,
        ) { it.copy(lastSavedStep = "UNKNOWN") }

    @Test fun `충돌 복원 성공 응답의 body가 비면 행을 격리하고 run을 보낸다`() = invalidResponseDoesNotStopRun(restore = true) { null }

    @Test fun `충돌 복원 성공 응답의 userId가 다르면 행을 격리하고 run을 보낸다`() =
        invalidResponseDoesNotStopRun(restore = true) { it.copy(userId = java.util.UUID.randomUUID()) }

    @Test fun `충돌 복원 성공 응답의 단계가 잘못되면 행을 격리하고 run을 보낸다`() =
        invalidResponseDoesNotStopRun(
            restore = true,
        ) { it.copy(lastSavedStep = "UNKNOWN") }

    private fun invalidResponseDoesNotStopRun(
        restore: Boolean,
        invalid: (OnboardingProgressDto) -> OnboardingProgressDto?,
    ) = runTest {
        repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
        val local = account.db.onboardingProgressDao().get(account.userId.toString())!!
        val original = api
        api =
            object : OnboardingApi by original {
                override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                    calls += "invalid-onboarding"
                    val progress = original.putOnboarding(body).body()!!
                    return if (restore) {
                        Response.error(
                            409,
                            """{"error":{"code":"REVISION_CONFLICT","message":"conflict","traceId":"test"}}""".toResponseBody(),
                        )
                    } else {
                        Response.success(invalid(progress))
                    }
                }

                override suspend fun getOnboarding(): Response<OnboardingProgressDto> =
                    Response.success(invalid(original.getOnboarding().body()!!))
            }
        val ids = SeededIdGenerator(94)
        val outbox = OutboxWriter(ids)
        val runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        val runId = RepositoryFixtures.WATCH_RUN_ID
        assertNotNull(runs.start(RepositoryFixtures.maintenanceStart(runId = runId)).getOrNull())
        assertNotNull(runs.finish(runId, RepositoryFixtures.finished()).getOrNull())

        val sync = coordinator(backgroundScope)
        sync.syncNow()

        val remaining = account.outbox()
        assertEquals("Remaining outbox: $remaining; calls: $calls", 1, remaining.size)
        val rejected = remaining.single()
        assertEquals(OutboxKind.REGISTERED, rejected.kind)
        assertEquals(SyncState.CONFLICT, rejected.state)
        assertEquals("REJECTED:INVALID_ONBOARDING_RESPONSE", rejected.lastError)
        assertEquals(local, account.db.onboardingProgressDao().get(account.userId.toString()))
        assertEquals(SyncState.SYNCED, runs.observe(runId).first()!!.syncState)
        assertNotNull(foundation.storedRun(runId.value))
        sync.syncNow()
        assertEquals(1, calls.count { it == "invalid-onboarding" })
        assertEquals(rejected, account.outbox().single())
    }
}
