package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.toDomain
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
import com.learnrun.core.data.sync.RegisteredMutation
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
        repository =
            OnboardingRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(92)), api, clock, FakeWeightRecordRepository())
    }

    @After fun tearDown() = account.close()

    private fun coordinator(
        scope: kotlinx.coroutines.CoroutineScope,
        refresher: SessionRefresher = SessionRefresher { false },
        registered: Set<RegisteredMutation<*>> = setOf(OnboardingMutation(api)),
    ) = SyncCoordinatorImpl(
        account.databases,
        profiles,
        refresher,
        object : SyncScheduler {
            override fun enqueue(
                userId: Id,
                delay: java.time.Duration,
            ) = Unit

            override fun cancel(userId: Id) = Unit
        },
        clock,
        scope,
        registered = registered,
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
            val profileResponse = requireNotNull(foundation.getProfile().body())
            val serverProfile = requireNotNull(profileResponse.toDomain(accountHint = null).getOrNull())
            val localProfile = requireNotNull(account.db.userProfileDao().get(account.userId.toString()))
            // 경험·답변·축·목표·주간 빈도를 포함한 프로필 전체와 ack 메타데이터를 비교한다.
            assertEquals(serverProfile.profile, localProfile.toDomain())
            assertEquals(serverProfile.revision, localProfile.revision)
            assertEquals(serverProfile.updatedAt, localProfile.updatedAt)
            assertEquals(2, serverProfile.profile.weeklyFrequency)
            // 재설치처럼 빈 계정 DB를 열되 서버 상태는 유지한다.
            account.close()
            account = TestAccount.open()
            val restored =
                OnboardingRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(93)), api, clock, FakeWeightRecordRepository())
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
            assertTrue(account.outbox().none { it.kind == OutboxKind.REGISTERED })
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

    @Test fun `늦은 ack는 코디네이터를 거쳐도 전송 중 저장한 다음 단계 값을 덮어쓰지 않는다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            val original = api
            var saved = false
            api =
                object : OnboardingApi by original {
                    override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                        if (saved) {
                            val local = account.db.onboardingProgressDao().get(account.userId.toString())!!
                            assertEquals(RunAnswerChoice.OVER_30, local.runAnswerChoice)
                            assertEquals(1L, local.revision)
                            assertEquals(42L, local.changeSeq)
                        }
                        val response = original.putOnboarding(body)
                        if (!saved) {
                            saved = true
                            assertNotNull(repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.OVER_30)).getOrNull())
                        }
                        return Response.success(response.body()!!.copy(changeSeq = 42))
                    }
                }
            coordinator(backgroundScope).syncNow()
            assertEquals(RunAnswerChoice.OVER_30, repository.observe().first().runAnswerChoice)
            assertEquals(RunAnswerChoice.OVER_30, remote.storedProgress()!!.toDomain()!!.runAnswerChoice)
            assertEquals(listOf(0L, 1L), sent.map { it.baseRevision })
            assertTrue(account.outbox().isEmpty())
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

    @Test fun `409 PUT 응답 직후 저장한 단계도 서버 우선 복원에 포함한다`() = conflictDuringSave(false)

    @Test fun `409 복원 GET 중 저장한 단계도 서버 우선 복원에 포함한다`() = conflictDuringSave(true)

    @Test fun `409 복원 ack 실패는 복원 중 쌓인 행 삭제도 롤백한다`() = conflictDuringSave(true, failAck = true)

    private fun conflictDuringSave(
        duringGet: Boolean,
        failAck: Boolean = false,
    ) = runTest {
        val server = OnboardingProgress.start(account.userId, clock.now()).copy(lastSavedStep = OnboardingStep.EXPERIENCE)
        remote.putOnboarding(OnboardingProgressMutationDto(java.util.UUID.randomUUID(), 0, server.toFieldsDto()))
        assertNotNull(repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW)).getOrNull())
        val original = api
        var saved = false

        suspend fun saveDuringRestore() {
            if (!saved) {
                saved = true
                assertNotNull(repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.OVER_30)).getOrNull())
            }
        }
        api =
            object : OnboardingApi by original {
                override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                    val response = original.putOnboarding(body)
                    if (!duringGet && response.code() == 409) saveDuringRestore()
                    return response
                }

                override suspend fun getOnboarding(): Response<OnboardingProgressDto> {
                    val response = original.getOnboarding()
                    if (duringGet) saveDuringRestore()
                    return response
                }
            }
        val delegate = OnboardingMutation(api)
        var failOnce = failAck
        val registered =
            object : RegisteredMutation<OnboardingSyncAck>() {
                override val type = delegate.type
                override val after = delegate.after

                override suspend fun prepare(
                    db: LearnRunDatabase,
                    userId: Id,
                    row: OutboxEntity,
                ) = delegate.prepare(db, userId, row)

                override suspend fun ack(
                    db: LearnRunDatabase,
                    userId: Id,
                    row: OutboxEntity,
                    body: OnboardingSyncAck,
                ) {
                    delegate.ack(db, userId, row, body)
                    if (failOnce) {
                        failOnce = false
                        throw IllegalStateException("injected restore ack failure")
                    }
                }
            }
        val sync = coordinator(backgroundScope, registered = setOf(registered))
        sync.syncNow()
        if (failAck) {
            assertEquals(2, account.outbox().count { it.kind == OutboxKind.REGISTERED })
            assertEquals(RunAnswerChoice.OVER_30, repository.observe().first().runAnswerChoice)
            clock.advance(java.time.Duration.ofHours(2))
            sync.syncNow()
        }
        assertTrue(saved)
        assertTrue(account.outbox().isEmpty())
        assertEquals("Server-first restore was replaced by a concurrent local save", server, repository.observe().first())
        assertEquals(server, remote.storedProgress()!!.toDomain())
        // 복원 ack가 끝난 뒤 저장한 단계는 복원한 revision을 기준으로 정상 전송한다.
        assertNotNull(repository.saveStep(OnboardingStepInput.RunAnswer(RunAnswerChoice.OVER_30)).getOrNull())
        sync.syncNow()
        assertEquals(RunAnswerChoice.OVER_30, remote.storedProgress()!!.toDomain()!!.runAnswerChoice)
        assertEquals(1L, sent.last().baseRevision)
        assertTrue(account.outbox().isEmpty())
    }

    @Test fun `422 axis는 GOAL로 돌아간다`() = assertCompletionRejection("axis", OnboardingStep.GOAL)

    @Test fun `422 targetDistanceMeters는 GOAL로 돌아간다`() = assertCompletionRejection("targetDistanceMeters", OnboardingStep.GOAL)

    @Test fun `422 경험 누락은 EXPERIENCE로 돌아간다`() = assertCompletionRejection("experience", OnboardingStep.EXPERIENCE)

    @Test fun `422 답변 누락은 RUN_ANSWER로 돌아간다`() = assertCompletionRejection("continuousRunAnswerMinutes", OnboardingStep.RUN_ANSWER)

    @Test fun `422 주간 빈도 누락은 WEEKLY_FREQUENCY로 돌아간다`() = assertCompletionRejection("weeklyFrequency", OnboardingStep.WEEKLY_FREQUENCY)

    @Test fun `422 알 수 없는 field는 경험 단계부터 다시 확인한다`() = assertCompletionRejection("futureField", OnboardingStep.EXPERIENCE)

    @Test fun `422 field가 없으면 경험 단계부터 다시 확인한다`() = assertCompletionRejection(null, OnboardingStep.EXPERIENCE)

    @Test fun `422 지원하지 않는 축도 완료를 되돌리고 행을 삭제한다`() = assertCompletionRejection("axis", OnboardingStep.GOAL, "GOAL_AXIS_UNAVAILABLE")

    private fun assertCompletionRejection(
        field: String?,
        expected: OnboardingStep,
        code: String = "ONBOARDING_INCOMPLETE",
    ) = runTest {
        completeOffline()
        val original = api
        api =
            object : OnboardingApi by original {
                override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> =
                    if (body.progress.completedAt != null) completionError(field, code) else original.putOnboarding(body)
            }
        coordinator(backgroundScope).syncNow()
        assertFalse(repository.observeCompleted().first())
        assertEquals(expected, repository.observe().first().resumeStep())
        assertTrue(account.outbox().isEmpty())
    }

    private fun completionError(
        field: String?,
        code: String = "ONBOARDING_INCOMPLETE",
    ): Response<OnboardingProgressDto> {
        val details = field?.let { "\"field\":\"$it\"" }.orEmpty()
        return Response.error(
            422,
            """{"error":{"code":"$code","message":"missing","traceId":"test","details":{$details}}}""".toResponseBody(),
        )
    }

    @Test fun `완료 PUT을 기다리는 중 재완료는 공개 API가 거절한다`() =
        runTest {
            completeOffline()
            val original = api
            var attempted = false
            api =
                object : OnboardingApi by original {
                    override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                        if (body.progress.completedAt != null) {
                            attempted = true
                            assertTrue(repository.complete() is com.learnrun.core.domain.common.DomainResult.Failure)
                            assertEquals(1, account.outbox().count { it.kind == OutboxKind.REGISTERED && it.payload.contains("COMPLETED") })
                            return Response.error(
                                422,
                                """{"error":{"code":"ONBOARDING_INCOMPLETE","message":"missing","traceId":"test","details":{"field":"weeklyFrequency"}}}"""
                                    .toResponseBody(),
                            )
                        }
                        return original.putOnboarding(body)
                    }
                }
            coordinator(backgroundScope).syncNow()
            assertTrue(attempted)
            assertFalse(repository.observeCompleted().first())
        }

    @Test fun `429 재시도는 같은 mutation과 본문을 보낸다`() = retryWithSamePayload(429)

    @Test fun `503 재시도는 같은 mutation과 본문을 보낸다`() = retryWithSamePayload(503)

    @Test fun `401 갱신 후 같은 mutation과 본문을 다시 보낸다`() = retryWithSamePayload(401)

    private fun retryWithSamePayload(status: Int) =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            val original = api
            val requests = mutableListOf<OnboardingProgressMutationDto>()
            api =
                object : OnboardingApi by original {
                    override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                        requests += body
                        return if (requests.size == 1) Response.error(status, "{}".toResponseBody()) else original.putOnboarding(body)
                    }
                }
            var refreshes = 0
            val sync =
                coordinator(
                    backgroundScope,
                    refresher =
                        SessionRefresher {
                            refreshes++
                            true
                        },
                )
            sync.syncNow()
            if (status != 401) {
                assertEquals(SyncState.RETRY, account.outbox().single().state)
                clock.advance(java.time.Duration.ofHours(2))
                sync.syncNow()
            }
            assertEquals(2, requests.size)
            assertEquals(requests[0], requests[1])
            assertEquals(if (status == 401) 1 else 0, refreshes)
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `ack 중 IllegalStateException이면 삭제와 상태 반영을 롤백하고 재시도한다`() =
        runTest {
            repository.saveStep(OnboardingStepInput.ExperienceAnswer(Experience.NEW))
            val before = account.db.onboardingProgressDao().get(account.userId.toString())!!
            val delegate = OnboardingMutation(api)
            var failAck = true
            val registered =
                object : RegisteredMutation<OnboardingSyncAck>() {
                    override val type = delegate.type
                    override val after = delegate.after

                    override suspend fun prepare(
                        db: LearnRunDatabase,
                        userId: Id,
                        row: OutboxEntity,
                    ) = delegate.prepare(db, userId, row)

                    override suspend fun ack(
                        db: LearnRunDatabase,
                        userId: Id,
                        row: OutboxEntity,
                        body: OnboardingSyncAck,
                    ) {
                        delegate.ack(db, userId, row, body)
                        if (failAck) throw IllegalStateException("injected ack failure")
                    }
                }
            val sync = coordinator(backgroundScope, registered = setOf(registered))
            sync.syncNow()
            assertEquals(before, account.db.onboardingProgressDao().get(account.userId.toString()))
            val pending = account.outbox().single()
            assertEquals(SyncState.RETRY, pending.state)
            assertEquals("RETRY:LOCAL_APPLY_FAILED", pending.lastError)
            failAck = false
            clock.advance(java.time.Duration.ofHours(2))
            sync.syncNow()
            assertTrue(account.outbox().isEmpty())
            assertEquals(1L, remote.storedProgress()!!.revision)
        }

    @Test fun `422 처리 후 재완료하면 이전 버전이 남긴 거절 행도 정리한다`() =
        runTest {
            completeOffline()
            val completedRow = account.outbox().last { it.kind == OutboxKind.REGISTERED }
            completionField = "weeklyFrequency"
            val sync = coordinator(backgroundScope)
            sync.syncNow()
            assertTrue(account.outbox().isEmpty())
            // 이전 버전에서 이미 REJECTED로 남은 완료 행을 재현한다.
            account.db.outboxDao().insert(completedRow.copy(state = SyncState.CONFLICT, lastError = "REJECTED:ONBOARDING_INCOMPLETE"))
            completionField = null
            assertEquals(Unit, repository.complete().getOrNull())
            sync.syncNow()
            assertTrue(repository.observeCompleted().first())
            assertNotNull(remote.storedProgress()!!.completedAt)
            assertTrue(account.outbox().isEmpty())
            assertEquals(com.learnrun.core.domain.port.SyncPhase.IDLE, sync.observeStatus().first().phase)
        }

    @Test fun `오래된 422는 동일 값으로 다시 쌓인 최신 완료 행을 되돌리지 않는다`() =
        runTest {
            completeOffline()
            val original = api
            var newest: String? = null
            var sawCompleted = false
            api =
                object : OnboardingApi by original {
                    override suspend fun putOnboarding(body: OnboardingProgressMutationDto): Response<OnboardingProgressDto> {
                        if (body.progress.completedAt == null) return original.putOnboarding(body)
                        if (newest == null) {
                            // 완료 값과 시각이 같아도 다른 mutation이면 더 최신 저장이다.
                            OutboxWriter(
                                SeededIdGenerator(95),
                            ).registered(account.db, account.userId, account.userId, OnboardingMutation.TYPE) { id ->
                                newest = id.toString()
                                com.learnrun.core.data.network.NetworkJson.json.encodeToString(
                                    OnboardingProgressMutationDto.serializer(),
                                    body.copy(mutationId = id.value, baseRevision = -1),
                                )
                            }
                            return completionError("weeklyFrequency")
                        }
                        sawCompleted = repository.observeCompleted().first()
                        return Response.error(503, "{}".toResponseBody())
                    }
                }
            coordinator(backgroundScope).syncNow()
            assertTrue(sawCompleted)
            assertTrue(repository.observeCompleted().first())
            assertEquals(newest, account.outbox().single().mutationId)
            assertEquals(SyncState.RETRY, account.outbox().single().state)
        }

    @Test fun `422 되돌림 ack 실패는 완료 상태와 전송 행을 함께 롤백한다`() =
        runTest {
            completeOffline()
            completionField = "weeklyFrequency"
            val delegate = OnboardingMutation(api)
            var fail = true
            val registered =
                object : RegisteredMutation<OnboardingSyncAck>() {
                    override val type = delegate.type
                    override val after = delegate.after

                    override suspend fun prepare(
                        db: LearnRunDatabase,
                        userId: Id,
                        row: OutboxEntity,
                    ) = delegate.prepare(db, userId, row)

                    override suspend fun ack(
                        db: LearnRunDatabase,
                        userId: Id,
                        row: OutboxEntity,
                        body: OnboardingSyncAck,
                    ) {
                        delegate.ack(db, userId, row, body)
                        if (fail &&
                            body is OnboardingSyncAck.CompletionRejected
                        ) {
                            throw IllegalStateException("injected completion ack failure")
                        }
                    }
                }
            val sync = coordinator(backgroundScope, registered = setOf(registered))
            sync.syncNow()
            assertTrue(repository.observeCompleted().first())
            assertEquals(SyncState.RETRY, account.outbox().single().state)
            fail = false
            clock.advance(java.time.Duration.ofHours(2))
            sync.syncNow()
            assertFalse(repository.observeCompleted().first())
            assertTrue(account.outbox().isEmpty())
        }
}
