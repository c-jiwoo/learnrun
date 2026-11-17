package com.learnrun.core.data.sync

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoalChangeDto
import com.learnrun.core.data.network.dto.GoalDto
import com.learnrun.core.data.network.dto.LadderHistoryDto
import com.learnrun.core.data.network.dto.LadderReservationDto
import com.learnrun.core.data.network.dto.MeasurementResultDto
import com.learnrun.core.data.network.dto.PaceRangeDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.remote.StageApi
import com.learnrun.core.data.stage.remote.StageSyncHandler
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

/**
 * T238. 앱을 업데이트하기 전에 outbox에 쌓인 1.6.0 전 변경(새 run start의 스테이지 축 RECORD, EASIER·KEEP 예약)은
 * 1.6.0 서버가 422 INVALID_TRANSITION으로 거절한다. 서버·앱을 같이 배포하므로 변환하거나 다시 보내지 않고
 * 기존 REJECTED 처리대로 그 행만 멈추고 다음 행을 보낸다(data-model 10절).
 * flavor와 상관없이 돌도록 1.6.0 서버 거절 규칙만 흉내 내는 [LegacyRejectingServer]를 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegacyStageOutboxRejectionTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(238)
    private val legacyRunId = RepositoryFixtures.WATCH_RUN_ID
    private val validRunId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000238"))
    private lateinit var account: TestAccount
    private lateinit var server: LegacyRejectingServer
    private lateinit var runs: RunRepositoryImpl
    private lateinit var outbox: OutboxWriter
    private lateinit var coordinator: SyncCoordinatorImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        server = LegacyRejectingServer(clock::now)
        outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        coordinator = coordinator(stageSync = null)
    }

    private fun coordinator(stageSync: StageSyncHandler?) =
        SyncCoordinatorImpl(
            databases = account.databases,
            api = server,
            sessionRefresher = { false },
            scheduler = NoopSyncScheduler,
            clock = clock,
            scope = CoroutineScope(SupervisorJob()),
            backoff = SyncBackoff(random = Random(1)),
            outbox = outbox,
            stageSync = stageSync,
        )

    @After
    fun tearDown() = account.close()

    @Test
    fun `1점6점0 전 EASIER·KEEP 예약 행은 REJECTED로 멈추고 다시 보내지 않으며 뒤의 기반 상태 행은 보낸다`() =
        runTest {
            val easier = insertFoundation(reservation(choice = "EASIER", status = "RESERVED", boundary = "NEXT_STAGE_RUN"))
            val keep = insertFoundation(reservation(choice = "KEEP", status = "KEPT", boundary = "NEXT_STAGE_RUN"))
            val valid = insertFoundation()

            coordinator.syncNow()

            assertEquals(listOf(easier, keep, valid), server.foundationMutations)
            assertRejected(easier, keep)
            // 뒤의 행은 서버에 반영되고 outbox에서 빠진다.
            assertEquals(1, server.foundation.revision)
            assertTrue(server.foundation.ladderReservations.isEmpty())

            coordinator.syncNow()

            // 거절된 행은 고쳐서 다시 보내지 않고 그대로 남는다.
            assertEquals(listOf(easier, keep, valid), server.foundationMutations)
            assertRejected(easier, keep)
        }

    @Test
    fun `1점6점0 전 RECORD 축 run start는 REJECTED로 멈추고 다시 보내지 않으며 같은 batch의 다른 run은 보낸다`() =
        runTest {
            val (legacy, valid) = queueLegacyAndValidStarts()

            coordinator.syncNow()

            assertEquals(listOf(legacy, valid), server.runMutations.map { it.mutationId.toString() })
            assertRejected(legacy)
            assertEquals(
                SyncState.CONFLICT,
                account.db
                    .runDao()
                    .getRun(legacyRunId.toString())
                    ?.syncState,
            )
            assertEquals(
                SyncState.SYNCED,
                account.db
                    .runDao()
                    .getRun(validRunId.toString())
                    ?.syncState,
            )
            assertEquals(setOf(validRunId.value), server.createdRuns)

            coordinator.syncNow()

            assertEquals(2, server.runMutations.size)
            assertRejected(legacy)
        }

    @Test
    fun `앱 구성처럼 stageSync를 붙여도 RECORD 축 run start만 REJECTED로 멈추고 다른 run은 보낸다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val (legacy, valid) = queueLegacyAndValidStarts()

            coordinator.syncNow()
            coordinator.syncNow()

            assertEquals(listOf(legacy, valid), server.runMutations.map { it.mutationId.toString() })
            assertRejected(legacy)
            assertEquals(setOf(validRunId.value), server.createdRuns)
        }

    @Test
    fun `앱 구성처럼 stageSync를 붙여도 EASIER 예약 행만 REJECTED로 멈추고 뒤의 기반 상태 행과 run은 보낸다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val easier = insertFoundation(reservation(choice = "EASIER", status = "RESERVED", boundary = "NEXT_STAGE_RUN"))
            val valid = insertFoundation()
            runs.start(RepositoryFixtures.maintenanceStart(runId = validRunId))

            coordinator.syncNow()
            coordinator.syncNow()

            assertEquals(listOf(easier, valid), server.foundationMutations)
            assertRejected(easier)
            assertEquals(setOf(validRunId.value), server.createdRuns)
        }

    @Test
    fun `stageSync에서 거절된 RECORD 축 run을 선행으로 둔 기반 상태 행은 기다리지 않고 보낸다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val (legacy, _) = queueLegacyAndValidStarts()
            val measured =
                insertFoundation(measurementRunId = legacyRunId.value)

            coordinator.syncNow()
            coordinator.syncNow()
            // 선행 run start는 다시 오지 않으므로 기반 상태 행을 보내 서버 판단에 맡기고, 뒤의 run도 보낸다.
            assertEquals(listOf(measured), server.foundationMutations)
            assertRejected(legacy)
            assertEquals(setOf(validRunId.value), server.createdRuns)
        }

    @Test
    fun `stageSync에서 start가 거절된 run의 tracking이 409로 남아도 그 run을 선행으로 둔 기반 상태 행과 뒤의 run은 보낸다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val (legacy, _) = queueLegacyAndValidStarts()
            runs.finish(legacyRunId, RepositoryFixtures.finished())
            val tracking =
                account.outbox().single { it.entityId == legacyRunId.toString() && it.section == OutboxSections.TRACKING }
            val measured = insertFoundation(measurementRunId = legacyRunId.value)

            coordinator.syncNow()
            coordinator.syncNow()

            // start는 422로, 서버에 run이 없어 tracking은 409로 멈춘다. 둘 다 다시 오지 않으므로 기반 상태 행과 다른 run을 보낸다.
            assertEquals(listOf(measured), server.foundationMutations)
            assertEquals(setOf(validRunId.value), server.createdRuns)
            val left = account.outbox().associateBy { it.mutationId }
            assertEquals(setOf(legacy, tracking.mutationId), left.keys)
            assertEquals("REJECTED:INVALID_TRANSITION", left.getValue(legacy).lastError)
            assertEquals(SyncState.CONFLICT, left.getValue(tracking.mutationId).state)
            assertEquals("CONFLICT:REVISION_CONFLICT", left.getValue(tracking.mutationId).lastError)
        }

    @Test
    fun `stageSync에서 다시 보낼 기반 상태 행이 5xx로 실패하면 뒤의 기반 상태 행과 run은 기다린다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val first = insertFoundation()
            val second = insertFoundation()
            runs.start(RepositoryFixtures.maintenanceStart(runId = validRunId))
            server.failNextFoundation = 503

            coordinator.syncNow()

            assertEquals(listOf(first), server.foundationMutations)
            assertEquals(
                SyncState.RETRY,
                account.db
                    .outboxDao()
                    .get(first)
                    ?.state,
            )
            assertEquals(
                SyncState.PENDING,
                account.db
                    .outboxDao()
                    .get(second)
                    ?.state,
            )
            assertTrue(server.createdRuns.isEmpty())

            clock.advance(Duration.ofHours(1))
            coordinator.syncNow()
            // 다시 보낸 뒤에야 순서대로 이어 보낸다.
            assertEquals(listOf(first, first, second), server.foundationMutations)
            assertTrue(account.outbox().isEmpty())
            assertEquals(setOf(validRunId.value), server.createdRuns)
        }

    @Test
    fun `stageSync에서 409로 병합을 기다리는 기반 상태 행은 거절 확정이 아니라 뒤의 행과 run을 계속 기다린다`() =
        runTest {
            coordinator = coordinator(StageSyncHandler(unsupportedStageApi(), account.databases))
            val waiting =
                insertFoundation(
                    state = SyncState.CONFLICT,
                    lastError = "CONFLICT:REVISION_CONFLICT",
                )
            val next = insertFoundation()
            runs.start(RepositoryFixtures.maintenanceStart(runId = validRunId))

            coordinator.syncNow()
            coordinator.syncNow()

            assertTrue(server.foundationMutations.isEmpty())
            assertEquals(
                SyncState.CONFLICT,
                account.db
                    .outboxDao()
                    .get(waiting)
                    ?.state,
            )
            assertEquals(
                SyncState.PENDING,
                account.db
                    .outboxDao()
                    .get(next)
                    ?.state,
            )
            assertTrue(server.createdRuns.isEmpty())
        }

    @Test
    fun `stageSync에서 준비 행이 거절 확정돼도 기반 상태 행과 뒤의 run은 보낸다`() =
        runTest {
            // 기기에서 본 상태: 목표 변경 사다리(revision 0)를 가리키는 기반 상태 행 두 개, 첫 행의 준비 행은 422로 거절 확정.
            val ladder = insertPendingLadder()
            val first = insertFoundation(goalChange = true, ladderId = ladder)
            val second = insertFoundation(goalChange = true, ladderId = ladder)
            insertRejectedPreparation(first)
            val stageApi = RejectingLadderApi()
            coordinator = coordinator(StageSyncHandler(stageApi.proxy, account.databases))
            runs.start(RepositoryFixtures.maintenanceStart(runId = validRunId))

            coordinator.syncNow()
            coordinator.syncNow()

            // 거절된 준비 행을 기다리지 않고 사다리·기반 상태 행을 보내 서버 판단에 맡기고, run도 올라간다.
            assertTrue(stageApi.ladderCalls > 0)
            assertTrue(first in server.foundationMutations)
            assertTrue(second in server.foundationMutations)
            assertEquals(setOf(validRunId.value), server.createdRuns)
            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
        }

    /** 두 run을 시작하고 첫 run의 start 행을 1.6.0 전 앱이 남긴 RECORD 축 본문으로 바꾼다. start 행 mutationId를 순서대로 준다. */
    private suspend fun queueLegacyAndValidStarts(): Pair<String, String> {
        runs.start(RepositoryFixtures.maintenanceStart(runId = legacyRunId))
        runs.start(RepositoryFixtures.maintenanceStart(runId = validRunId))
        val legacy = account.outbox().single { it.entityId == legacyRunId.toString() && it.section == OutboxSections.START }
        val valid = account.outbox().single { it.entityId == validRunId.toString() && it.section == OutboxSections.START }
        // 1.6.0 전 앱은 기록 축 스테이지 run을 만들 수 있었다. 지금 도메인은 만들지 않으므로 본문만 바꿔 넣는다.
        val payload = NetworkJson.json.parseToJsonElement(legacy.payload).jsonObject
        account.db.outboxDao().update(legacy.copy(payload = JsonObject(payload + ("axis" to JsonPrimitive("RECORD"))).toString()))
        return legacy.mutationId to valid.mutationId
    }

    private suspend fun assertRejected(vararg mutationIds: String) {
        val rows = account.outbox()
        assertEquals(mutationIds.toList(), rows.map { it.mutationId })
        rows.forEach { row ->
            assertEquals(SyncState.CONFLICT, row.state)
            assertEquals("REJECTED:INVALID_TRANSITION", row.lastError)
            assertEquals(1, row.attempts)
        }
    }

    /** 기반 상태 행을 outbox에 그대로 넣는다. [reservation]은 1.6.0 전 앱이 남긴 예약이다. 지금 도메인은 이런 예약을 만들지 않는다. */
    private suspend fun insertFoundation(
        reservation: LadderReservationDto? = null,
        measurementRunId: UUID? = null,
        state: SyncState = SyncState.PENDING,
        lastError: String? = null,
        goalChange: Boolean = false,
        ladderId: UUID? = null,
    ): String {
        val mutationId = ids.newId()
        val body =
            FoundationMutationDto(
                mutationId = mutationId.value,
                baseRevision = 0,
                stage = null,
                goalChanges = if (goalChange) listOf(goalChange()) else emptyList(),
                measurements = listOfNotNull(measurementRunId?.let(::measurement)),
                ladderReservations = listOfNotNull(reservation),
                ladderHistory = listOfNotNull(ladderId?.let(::ladderHistory)),
            )
        account.db.outboxDao().insert(
            OutboxEntity(
                mutationId = mutationId.toString(),
                userId = account.userId.toString(),
                entityId = account.userId.toString(),
                kind = OutboxKind.FOUNDATION,
                section = OutboxSections.FOUNDATION_SYNC,
                baseRevision = 0,
                localRevision = 0,
                payload = NetworkJson.json.encodeToString(FoundationMutationDto.serializer(), body),
                state = state,
                attempts = if (state == SyncState.PENDING) 0 else 1,
                nextAttemptAt = null,
                lastError = lastError,
            ),
        )
        return mutationId.toString()
    }

    /** 아직 서버에 없는(revision 0) 목표 변경 사다리를 넣는다. 기준 run은 outbox에 없는 run이다. */
    private suspend fun insertPendingLadder(): UUID {
        val ladder =
            LadderCalculator().create(
                LadderSource.GOAL_CHANGE,
                Axis.DURATION,
                null,
                Goal(Axis.DURATION, durationMs = 1_200_000),
                PaceRange(345.0, 375.0),
                1,
                LadderBasis(account.userId, basisRunId = Id(UUID.randomUUID()), profileChangeId = Id(UUID.randomUUID())),
                clock,
            )
        account.db.stageLadderDao().insert(ladder.toEntity())
        return ladder.id.value
    }

    /** [foundationId] 기반 상태 행의 준비 행을 422로 거절이 확정된 상태로 넣는다. StageSyncHandler와 같은 id를 쓴다. */
    private suspend fun insertRejectedPreparation(foundationId: String) {
        val id = UUID.nameUUIDFromBytes("stage-preparation:$foundationId".toByteArray(Charsets.UTF_8))
        val source = account.db.outboxDao().get(foundationId)!!
        account.db.outboxDao().insert(
            source.copy(
                mutationId = id.toString(),
                section = StageSyncHandler.PREPARATION,
                state = SyncState.CONFLICT,
                attempts = 1,
                lastError = "REJECTED:INVALID_TRANSITION",
            ),
        )
    }

    private fun goalChange() =
        GoalChangeDto(
            id = ids.newId().value,
            field = "GOAL",
            previousValue = JsonPrimitive("A"),
            newValue = JsonPrimitive("B"),
            changedAt = clock.now(),
            effectiveOn = LocalDate.of(2026, 11, 16),
            zoneId = "Asia/Seoul",
            status = "APPLIED",
            appliedAt = clock.now(),
            cancelledAt = null,
        )

    private fun ladderHistory(ladderId: UUID) =
        LadderHistoryDto(
            id = ids.newId().value,
            previousLadderId = ids.newId().value,
            newLadderId = ladderId,
            reason = "GOAL_CHANGE",
            referenceRunId = null,
            goalChangeReservationId = null,
            selectedAt = clock.now(),
            appliedAt = clock.now(),
            appliedWeek = LocalDate.of(2026, 11, 16),
            previousLastStageNumber = 1,
            newStartStageNumber = 1,
            newAxis = "DURATION",
            newGoal = GoalDto("DURATION", durationMs = 1_200_000),
        )

    private fun measurement(runId: UUID) =
        MeasurementResultDto(
            id = ids.newId().value,
            runId = runId,
            type = "ASSESSMENT",
            configuration = "DURATION",
            sustainedMs = 1_800_000,
            distanceMeters = 5_000.0,
            comfortablePaceSecPerKm = 380.0,
            endReason = "COMPLETED",
            perceivedExertion = 3,
            valid = true,
            invalidReason = null,
            measuredAt = clock.now(),
            axis = "DURATION",
            goal = GoalDto("DURATION", durationMs = 1_800_000),
        )

    private fun reservation(
        choice: String,
        status: String,
        boundary: String,
    ): LadderReservationDto {
        val goal = GoalDto("DURATION", durationMs = 1_800_000)
        return LadderReservationDto(
            id = ids.newId().value,
            measurementId = ids.newId().value,
            axis = "DURATION",
            goal = goal,
            recommendedFirstGoal = goal,
            reason = "ASSESSMENT",
            recommendedPace = PaceRangeDto(360.0, 420.0),
            choice = choice,
            selectedFirstGoal = goal,
            selectedAt = clock.now(),
            boundary = boundary,
            status = status,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )
    }
}

/** 1.6.0 서버의 전이 제한(새 RECORD 축 run start, EASIER·KEEP 선택, RESERVED·KEPT 상태, NEXT_STAGE_RUN 경계 예약 거절)만 흉내 낸다. */
private class LegacyRejectingServer(
    private val now: () -> Instant,
) : FoundationApi by unsupportedApi() {
    val foundationMutations = mutableListOf<String>()
    val runMutations = mutableListOf<RunMutationDto>()
    val createdRuns = mutableSetOf<UUID>()
    var foundation = FoundationStateDto(0, Instant.EPOCH, null)
        private set

    /** 다음 기반 상태 요청 한 번을 이 HTTP 상태로 실패시킨다. */
    var failNextFoundation: Int? = null

    override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
        foundationMutations += body.mutationId.toString()
        failNextFoundation?.let { status ->
            failNextFoundation = null
            return error(status, "SERVICE_UNAVAILABLE")
        }
        if (body.baseRevision != foundation.revision) return error(409, "REVISION_CONFLICT")
        val legacy =
            body.ladderReservations.any {
                it.axis == "RECORD" || it.choice in setOf("EASIER", "KEEP") ||
                    it.status in setOf("RESERVED", "KEPT") || it.boundary == "NEXT_STAGE_RUN"
            }
        if (legacy) return error(422, "INVALID_TRANSITION")
        foundation =
            foundation.copy(
                revision = foundation.revision + 1,
                updatedAt = now(),
                ladderReservations = foundation.ladderReservations + body.ladderReservations,
            )
        return Response.success(foundation)
    }

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> =
        Response.success(
            BatchResultDto(
                body.items.map { item ->
                    runMutations += item
                    val axis =
                        item.payload.jsonObject["axis"]
                            ?.jsonPrimitive
                            ?.content
                    if (item.section == RunSection.START && axis == "RECORD") {
                        // 항목 거절은 HTTP 상태를 error.details.status에 담는다.
                        val details = JsonObject(mapOf("status" to JsonPrimitive(422)))
                        BatchItemResultDto(
                            item.mutationId,
                            item.runId,
                            "REJECTED",
                            null,
                            null,
                            now(),
                            errorDto("INVALID_TRANSITION", details),
                        )
                    } else if (item.section != RunSection.START && item.runId !in createdRuns) {
                        // 서버처럼 start가 저장되지 않은 run의 다른 영역은 409 REVISION_CONFLICT다.
                        BatchItemResultDto(
                            item.mutationId,
                            item.runId,
                            "CONFLICT",
                            null,
                            null,
                            now(),
                            errorDto("REVISION_CONFLICT"),
                        )
                    } else {
                        createdRuns += item.runId
                        BatchItemResultDto(item.mutationId, item.runId, "APPLIED", 1, 1, now(), null)
                    }
                },
            ),
        )

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> = Response.success(RunPageDto(emptyList(), cursor ?: "0", hasMore = false))

    private fun <T> error(
        status: Int,
        code: String,
    ): Response<T> {
        val body = NetworkJson.json.encodeToString(ErrorDto.serializer(), errorDto(code))
        return Response.error(status, body.toResponseBody("application/json".toMediaType()))
    }

    private fun errorDto(
        code: String,
        details: JsonObject = JsonObject(emptyMap()),
    ) = ErrorDto(ErrorBodyDto(code, code, "stub", details))
}

private fun unsupportedApi(): FoundationApi =
    Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
        throw UnsupportedOperationException(method.name)
    } as FoundationApi

/** 사다리 전송을 422 INVALID_TRANSITION으로 거절하는 StageApi. 나머지 호출은 지원하지 않는다. */
private class RejectingLadderApi {
    var ladderCalls = 0
        private set

    val proxy: StageApi =
        Proxy.newProxyInstance(StageApi::class.java.classLoader, arrayOf(StageApi::class.java)) { _, method, _ ->
            if (method.name != "syncLadders") throw UnsupportedOperationException(method.name)
            ladderCalls++
            val body =
                NetworkJson.json.encodeToString(
                    ErrorDto.serializer(),
                    ErrorDto(ErrorBodyDto("INVALID_TRANSITION", "INVALID_TRANSITION", "stub", JsonObject(emptyMap()))),
                )
            Response.error<BatchResultDto>(422, body.toResponseBody("application/json".toMediaType()))
        } as StageApi
}

private fun unsupportedStageApi(): StageApi =
    Proxy.newProxyInstance(StageApi::class.java.classLoader, arrayOf(StageApi::class.java)) { _, method, _ ->
        throw UnsupportedOperationException(method.name)
    } as StageApi

private object NoopSyncScheduler : SyncScheduler {
    override fun enqueue(
        userId: Id,
        delay: Duration,
    ) = Unit

    override fun cancel(userId: Id) = Unit
}
