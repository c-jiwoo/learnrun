package com.learnrun.core.data.stage.remote

import androidx.room.withTransaction
import com.learnrun.core.data.assessment.saveFoundationRows
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.XpAwardStore
import com.learnrun.core.data.engagement.XpAwardWriter
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.assessment.ReservationPolicy
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.JourneyLadderInput
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.ReportTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.util.UUID

/** 같은 repository·Room·coordinator 시나리오를 fake와 실제 controller 양쪽으로 보낸다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageSyncContractTest {
    @Test
    fun `journey ladder upload carries stage-api 2_0_0 journey fields and its paired Journey`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                val sent = mutableListOf<StageLadderBatchDto>()
                val delegate = fixture.stageApi
                val capture =
                    object : StageApi by delegate {
                        override suspend fun syncLadders(body: StageLadderBatchDto): Response<BatchResultDto> {
                            sent += body
                            return delegate.syncLadders(body)
                        }
                    }
                fixture.coordinator(stageTransport = capture).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(1, 0)
                // StageLadderCreate는 여정 키를 모두 required로 둔다. null이어도 빠뜨리지 않고 보낸다.
                val wire =
                    NetworkJson.json
                        .encodeToJsonElement(StageLadderBatchDto.serializer(), sent.single())
                        .jsonObject
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertTrue(wire.keys.toString(), wire.keys.containsAll(LADDER_CREATE_REQUIRED))
                assertEquals(JsonNull, wire["fixedDurationMs"])
                assertEquals(JsonNull, wire["previousLadderId"])
                assertEquals(JsonPrimitive(false), wire["intermediateGoal"])
                val userId = fixture.account.userId
                val local =
                    fixture.account.db
                        .stageLadderDao()
                        .list(userId.toString())
                        .single()
                        .toDomain()
                val remote =
                    fixture.stageApi
                        .listLadders()
                        .body()!!
                        .items
                        .single()
                assertEquals(local.toCreateDto(), remote.toCreateDto())
                assertEquals(StageRuleConfig.DEFAULT.ruleVersion, remote.ruleVersion)
                assertEquals(local.journeyId?.value, remote.journeyId)
                assertEquals(1, remote.journeyIndex)
                assertEquals(1, remote.firstStageNumber)
                assertEquals("REDUCE", remote.kind)
                assertEquals("DISTANCE", remote.axis)
                assertEquals(10_000.0, remote.targetDistanceMeters)
                assertEquals(null, remote.fixedDurationMs)
                assertEquals(false, remote.intermediateGoal)
                assertTrue(remote.startVdot!! > 0.0 && remote.firstGap!! > 0.0)
                assertEquals(10_000.0, remote.journeyGoal!!.distanceMeters)
                val restored = remote.toDomain(userId).getOrNull()!!
                assertEquals(local.copy(revision = restored.revision, updatedAt = restored.updatedAt), restored)
                // 여정 머리(001 Journey)는 foundation으로 같이 올라가 사다리와 1:1로 묶인다.
                val foundation = fixture.api.getFoundation().body()!!
                val journey = foundation.journeys.single()
                assertEquals(remote.journeyId, journey.id)
                assertEquals(remote.id, journey.ladderId)
                assertEquals(remote.kind, journey.kind)
                assertEquals(remote.maxStageNumber, journey.stageCount)
                assertEquals(remote.journeyId, foundation.stage!!.journeyId)
                assertEquals(remote.journeyId, foundation.ladderReservations.single().appliedJourneyId)
            } finally {
                fixture.account.close()
            }
        }

    @Test
    fun `journey then foundation then judgement then guides are uploaded in dependency order`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                val promoted = fixture.promote()
                val log = mutableListOf<String>()
                val foundation =
                    object : FoundationApi by fixture.api {
                        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
                            val response = fixture.api.syncFoundation(body)
                            if (response.isSuccessful) {
                                log += "foundation:journeys=${body.journeys.size}:stage=${body.stage?.currentStageNumber}"
                            }
                            return response
                        }

                        override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> {
                            val response = fixture.api.syncRuns(body)
                            if (body.items.any { it.section == RunSection.JUDGEMENT && it.runId == promoted.value }) log += "judgement"
                            return response
                        }
                    }
                val stage =
                    object : StageApi by fixture.stageApi {
                        override suspend fun syncLadders(body: StageLadderBatchDto): Response<BatchResultDto> =
                            fixture.stageApi.syncLadders(body).also { log += "ladder:${body.items.single().journeyIndex}" }

                        override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto): Response<BatchResultDto> =
                            fixture.stageApi.syncWeeklyGuides(body).also { log += "guide" }
                    }
                fixture.coordinator(transport = foundation, stageTransport = stage).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(2, 1)
                val ladder = log.indexOf("ladder:1")
                val journey = log.indexOfFirst { it.startsWith("foundation:journeys=1") }
                val judgement = log.indexOf("judgement")
                val promotion = log.indexOfFirst { it.endsWith(":stage=2") }
                assertTrue(log.toString(), ladder in 0 until journey)
                assertTrue(log.toString(), journey < judgement && judgement < promotion)
                assertTrue(log.toString(), log.withIndex().filter { it.value == "guide" }.all { it.index > promotion })
            } finally {
                fixture.account.close()
            }
        }

    @Test
    fun `canonical journey conflict carries the server journey into the local Journey and queued foundation`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                val userId = fixture.account.userId
                val delegate = fixture.stageApi
                var canonical: StageLadderCreateDto? = null
                val otherDevice =
                    object : StageApi by delegate {
                        override suspend fun syncLadders(body: StageLadderBatchDto): Response<BatchResultDto> {
                            if (canonical == null) {
                                // 다른 기기가 같은 근거로 최종 목표 기록(70분)이 있는 여정을 먼저 올렸다.
                                val local = body.items.single()
                                val first = local.withMetadata(userId, 0, local.appliedAt).toDomain(userId).getOrNull()!!
                                val target = Goal(Axis.DISTANCE, distanceMeters = local.targetDistanceMeters, targetTimeMs = 4_200_000)
                                val plan =
                                    LadderCalculator().create(
                                        JourneyLadderInput(
                                            JourneyKind.REDUCE,
                                            Axis.DISTANCE,
                                            null,
                                            local.targetDistanceMeters,
                                            first.firstStageGoal,
                                            target,
                                            first.firstPaceRange,
                                        ),
                                    )
                                assertTrue(plan.maxStageNumber != local.maxStageNumber)
                                val server =
                                    local.copy(
                                        finalTargetRecordMs = target.targetTimeMs,
                                        journeyGoal = plan.journeyGoal.toDto(),
                                        maxStageNumber = plan.maxStageNumber,
                                        firstGap = plan.firstGap,
                                        appliedAt = local.appliedAt.plusSeconds(1),
                                    )
                                val seeded = delegate.syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(server)))
                                assertEquals(
                                    "APPLIED",
                                    seeded
                                        .body()!!
                                        .results
                                        .single()
                                        .status,
                                )
                                canonical = server
                            }
                            return delegate.syncLadders(body)
                        }
                    }
                fixture.coordinator(stageTransport = otherDevice).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(1, 0)
                val server = requireNotNull(canonical)
                val local =
                    fixture.account.db
                        .stageLadderDao()
                        .get(server.id.toString())!!
                        .toDomain()
                assertEquals(server, local.toCreateDto())
                val journey =
                    fixture.account.db
                        .journeyDao()
                        .getJourney(server.journeyId.toString())!!
                        .toDomain()
                assertEquals(server.maxStageNumber, journey.stageCount)
                assertEquals(local.journeyGoal, journey.finalGoal)
                val remote = fixture.api.getFoundation().body()!!
                val remoteJourney = remote.journeys.single()
                assertEquals(server.maxStageNumber, remoteJourney.stageCount)
                assertEquals(server.journeyGoal, remoteJourney.finalGoal)
                assertEquals(
                    LadderCalculator().stepAt(local, 1)!!.challengeGoal?.toDto(),
                    remote.stage!!.challengeGoal,
                )
            } finally {
                fixture.account.close()
            }
        }

    @Test
    fun `restore keeps the server Journey with its ladder while local foundation changes are queued`() =
        runTest {
            val first = Fixture(this)
            var second: Fixture? = null
            try {
                first.bootstrap()
                first.coordinator().syncNow(SyncReason.MANUAL)
                val userId = first.account.userId
                val other = Fixture(this, first)
                second = other
                // 로그인 전에 남은 기반 상태 변경이 있으면 foundation 복원은 로컬 값을 지키고 건너뛴다(KEEP_LOCAL).
                val queued = UUID.randomUUID()
                other.account.db.outboxDao().insert(
                    com.learnrun.core.data.db.entity.OutboxEntity(
                        queued.toString(),
                        userId.toString(),
                        queued.toString(),
                        com.learnrun.core.data.db.entity.OutboxKind.FOUNDATION,
                        com.learnrun.core.data.sync.OutboxSections.FOUNDATION_SYNC,
                        0,
                        0,
                        NetworkJson.json.encodeToString(
                            FoundationMutationDto.serializer(),
                            FoundationMutationDto(queued, 0, null, emptyList(), emptyList(), emptyList(), emptyList()),
                        ),
                        com.learnrun.core.domain.model.run.SyncState.PENDING,
                        0,
                        null,
                        null,
                    ),
                )
                assertTrue(other.restore(other.account).restore(userId, null) is DomainResult.Success)
                val ladder =
                    other.account.db
                        .stageLadderDao()
                        .list(userId.toString())
                        .single()
                        .toDomain()
                val journey =
                    other.account.db
                        .journeyDao()
                        .getJourney(ladder.journeyId.toString())
                assertEquals(
                    first.api
                        .getFoundation()
                        .body()!!
                        .journeys
                        .single()
                        .id,
                    ladder.journeyId?.value,
                )
                assertEquals(ladder.id.toString(), journey?.ladderId)
                assertEquals(ladder.maxStageNumber, journey?.stageCount)
                assertEquals(
                    null,
                    other.account.db
                        .stageDao()
                        .getStage(userId.toString()),
                )
            } finally {
                second?.account?.close()
                first.account.close()
            }
        }

    @Test
    fun `stage-1_x ladder restores with null journey fields beside the journey ladder`() =
        runTest {
            val first = Fixture(this)
            var second: Fixture? = null
            try {
                first.bootstrap()
                first.coordinator().syncNow(SyncReason.MANUAL)
                first.assertSynchronized(1, 0)
                val userId = first.account.userId
                val appliedAt = first.clock.now().minus(Duration.ofDays(400))
                // 서버는 stage-1.x 사다리도 2.0.0 형식으로 준다. 여정 키는 null이고 intermediateGoal은 false다.
                val legacyJson =
                    """
                    {"id":"${UUID.randomUUID()}","journeyId":null,"journeyIndex":null,"axis":"DURATION","kind":null,
                    "fixedDurationMs":null,"targetDistanceMeters":null,"finalTargetDistanceMeters":null,"finalTargetRecordMs":null,
                    "journeyGoal":null,"intermediateGoal":false,"source":"FIRST_ASSESSMENT","previousLadderId":null,
                    "ladderReservationId":"${UUID.randomUUID()}","goalChangeReservationId":null,"basisRunId":null,
                    "basisMeasurementId":"${UUID.randomUUID()}","firstStageNumber":1,
                    "firstStageGoal":{"axis":"DURATION","durationMs":1200000},
                    "startVdot":null,"firstGap":null,"firstPaceRange":{"fastSecPerKm":360.0,"slowSecPerKm":390.0},
                    "maxStageNumber":30,"ruleVersion":"stage-1.0.0","createdAt":"$appliedAt","appliedAt":"$appliedAt",
                    "userId":"$userId","revision":1,"updatedAt":"$appliedAt"}
                    """.trimIndent()
                val legacy = NetworkJson.json.decodeFromString(StageLadderDto.serializer(), legacyJson)
                val encoded = NetworkJson.json.encodeToJsonElement(StageLadderDto.serializer(), legacy).jsonObject
                assertTrue(encoded.keys.containsAll(LADDER_CREATE_REQUIRED))
                for (key in listOf("journeyId", "journeyIndex", "kind", "fixedDurationMs", "journeyGoal", "startVdot", "firstGap")) {
                    assertEquals(key, JsonNull, encoded[key])
                }
                assertEquals(JsonPrimitive(false), encoded["intermediateGoal"])
                val delegate = first.stageApi
                val withLegacy =
                    object : StageApi by delegate {
                        override suspend fun listLadders(): Response<StageLadderPageDto> =
                            Response.success(StageLadderPageDto(listOf(legacy) + delegate.listLadders().body()!!.items))
                    }
                val other = Fixture(this, first)
                second = other
                val restore = other.restore(other.account, withLegacy)
                repeat(2) { assertTrue(restore.restore(userId, null) is DomainResult.Success) }
                val ladders =
                    other.account.db
                        .stageLadderDao()
                        .list(userId.toString())
                        .map { it.toDomain() }
                val old = ladders.single { it.id.value == legacy.id }
                assertFalse(old.isJourney)
                assertEquals(legacy.toDomain(userId).getOrNull()!!, old)
                assertEquals(null, old.journeyId)
                assertEquals(null, old.journeyIndex)
                assertEquals(null, old.kind)
                assertEquals(null, old.journeyGoal)
                assertEquals(null, old.intermediateGoal)
                assertEquals(null, old.firstGap)
                assertEquals(legacy.toCreateDto(), old.toCreateDto())
                val journeyLadder = ladders.single { it.isJourney }
                assertEquals(
                    delegate
                        .listLadders()
                        .body()!!
                        .items
                        .single()
                        .toCreateDto(),
                    journeyLadder.toCreateDto(),
                )
                val journey =
                    other.account.db
                        .journeyDao()
                        .getJourney(journeyLadder.journeyId.toString())!!
                assertEquals(journeyLadder.id.toString(), journey.ladderId)
                assertEquals(journeyLadder.maxStageNumber, journey.stageCount)
                assertEquals(
                    journeyLadder.id.toString(),
                    other.account.db
                        .stageDao()
                        .getStage(userId.toString())!!
                        .ladderId,
                )
            } finally {
                second?.account?.close()
                first.account.close()
            }
        }

    @Test
    fun `offline bootstrap and two promotions preserve intermediate foundation states`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                fixture.promote()
                assertEquals(3, fixture.stateNumber())
                val snapshots =
                    fixture.account
                        .outbox()
                        .filter { it.kind.name == "FOUNDATION" }
                        .map { it.payload }
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(3, 2)
                assertTrue(snapshots.size >= 4)
                val foundation = fixture.api.getFoundation().body()!!
                assertEquals("APPLIED", foundation.ladderReservations.single().status)
                assertEquals(
                    1,
                    fixture.stageApi
                        .listLadders()
                        .body()!!
                        .items.size,
                )
            } finally {
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `replacement and weekly metadata survive duplicate login restore`() =
        runTest {
            val fixture = Fixture(this)
            var restored: TestAccount? = null
            try {
                fixture.bootstrap()
                fixture.promote()
                val delayed = fixture.promote(finalize = false)
                fixture.replace()
                fixture.finalize(delayed)
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(4, 2)
                assertFalse(
                    fixture.account.db
                        .runDao()
                        .getRun(delayed.toString())!!
                        .judgement.promotionApplied,
                )
                assertEquals(
                    listOf(1, 3, 4),
                    fixture.stageApi
                        .listLadders()
                        .body()!!
                        .items
                        .map { it.firstStageNumber },
                )
                val ids =
                    fixture.api
                        .listRuns(null, 100)
                        .body()!!
                        .items
                        .map { it.id }
                        .toSet()
                val userId = fixture.account.userId
                fixture.account.close()
                val restoredAccount = TestAccount.open(userId)
                restored = restoredAccount
                val restore = fixture.restore(restoredAccount)
                repeat(2) {
                    val result = restore.restore(userId, null)
                    assertTrue(result.toString(), result is DomainResult.Success)
                    assertFalse(restore.needsRestore(userId))
                    assertEquals(
                        4,
                        restoredAccount.db
                            .stageDao()
                            .getStage(userId.toString())!!
                            .currentStageNumber,
                    )
                    val guides = restoredAccount.db.weeklyRunGuideDao().weeks(userId.toString())
                    assertTrue(guides.isNotEmpty())
                    assertEquals(
                        2,
                        guides.sumOf {
                            restoredAccount.db
                                .weeklyRunGuideDao()
                                .get(userId.toString(), it)!!
                                .completedRuns
                        },
                    )
                }
                val actual =
                    restoredAccount.db
                        .runDao()
                        .loadPage(
                            RunKind.entries,
                            null,
                            null,
                            null,
                            100,
                        ).map { UUID.fromString(it.run.id) }
                        .toSet()
                assertEquals(ids, actual)
            } finally {
                restored?.close()
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `restored reserved reassessment applies without projecting the server back to awaiting selection`() =
        runTest {
            val fixture = Fixture(this)
            var restored: TestAccount? = null
            try {
                fixture.bootstrap()
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.reserveReassessment()
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                assertTrue(fixture.account.outbox().isEmpty())
                val user = fixture.account.userId
                fixture.account.close()
                val owner = TestAccount.open(user)
                restored = owner
                assertTrue(fixture.restore(owner).restore(user, null) is DomainResult.Success)
                fixture.prepareMaintenance(owner)
                val sent = mutableListOf<FoundationMutationDto>()
                val transport =
                    object : FoundationApi by fixture.api {
                        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
                            sent += body
                            return fixture.api.syncFoundation(body)
                        }
                    }
                fixture.coordinator(transport = transport, owner = owner).syncNow(SyncReason.MANUAL)
                assertTrue(owner.outbox().toString(), owner.outbox().isEmpty())
                assertFalse(sent.flatMap { it.ladderReservations }.any { it.status == "AWAITING_SELECTION" })
                assertEquals(
                    2,
                    fixture.api
                        .getFoundation()
                        .body()!!
                        .stage!!
                        .currentStageNumber,
                )
                assertEquals(
                    2,
                    owner.db
                        .stageDao()
                        .getStage(user.toString())!!
                        .currentStageNumber,
                )
            } finally {
                restored?.close()
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] 프로필 목표 변경이 목표 변경 여정(004 T131·T132)과 002 T170 ProfileStageTarget 표를 거쳐야 함. 그 뒤 DISTANCE 여정 전환으로 다시 씀")
    fun `consecutive offline profile goals are uploaded with their own replacement ladders`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                fixture.changeGoal(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5000.0))
                fixture.changeGoal(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * 60_000L))
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(4, 1)
                assertEquals(
                    listOf("RECORD", "DISTANCE", "DURATION"),
                    fixture.stageApi
                        .listLadders()
                        .body()!!
                        .items
                        .map { it.axis },
                )
            } finally {
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] 같은 예약으로 다른 1단계를 고르는 EASIER 선택이 없어짐(001 T222). 같은 근거의 다른 여정 충돌은 목표 변경·다음 여정(004 T131·T156) 뒤 그 경로로 다시 씀")
    fun `canonical selection preserves historical promotion without advancing or blocking canonical progress`() = canonicalSelection(false)

    @Test
    @Ignore("[1.6.0-보류] EASIER 선택 제거(001 T222)와 재측정 RESERVED 경로 제거(001 T222). 004 T133·T159·003 T113 뒤 1.6.0 재측정 여정으로 다시 씀")
    fun `canonical successor preserves historical results and allows its own next challenge`() = canonicalSelection(true)

    @Test
    @Ignore("[1.6.0-보류] 같은 예약으로 다른 1단계를 고르는 EASIER 선택이 없어짐(001 T222). 같은 근거의 다른 여정 충돌은 목표 변경·다음 여정(004 T131·T156) 뒤 그 경로로 다시 씀")
    fun `canonical retry survives repeated reservation races and lost leaf acknowledgement`() = canonicalSelection(false, retryRace = true)

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `unsent local reassessment after historical promotion starts after canonical progress`() = canonicalSelection(false, true)

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `started local reassessment preserves its run while converging to canonical progress`() =
        canonicalSelection(false, localDescendant = true, startedDescendant = true)

    @Test
    @Ignore("[1.6.0-보류] 프로필 목표 변경이 목표 변경 여정(004 T131·T132)과 002 T170 ProfileStageTarget 표를 거쳐야 함. 그 뒤 DISTANCE 여정 전환으로 다시 씀")
    fun `started local goal change preserves its run while converging to canonical progress`() =
        canonicalSelection(false, localDescendant = true, localGoalChange = true, startedDescendant = true)

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `completed local descendant promotion preserves its result without advancing canonical progress`() =
        canonicalSelection(false, localDescendant = true, startedDescendant = true, descendantPromotion = true)

    @Test
    @Ignore("[1.6.0-보류] 프로필 목표 변경이 목표 변경 여정(004 T131·T132)과 002 T170 ProfileStageTarget 표를 거쳐야 함. 그 뒤 DISTANCE 여정 전환으로 다시 씀")
    fun `unsent local goal change after historical promotion starts after canonical progress`() =
        canonicalSelection(false, localDescendant = true, localGoalChange = true)

    @Test
    fun `two offline devices preserve same target results and union recognized runs`() =
        runTest {
            val first = Fixture(this)
            var second: Fixture? = null
            try {
                first.bootstrap()
                first.coordinator().syncNow(SyncReason.MANUAL)
                val other = Fixture(this, first)
                second = other
                assertTrue(other.restore(other.account).restore(other.account.userId, null) is DomainResult.Success)
                val firstId = first.promote()
                val secondId = other.promote()
                val original =
                    other.account.db
                        .runDao()
                        .getAggregate(secondId.toString())!!
                        .toDomain()
                val xp =
                    other.account.db
                        .xpAwardDao()
                        .byRun(other.account.userId.toString(), secondId.toString())!!
                first.coordinator().syncNow(SyncReason.MANUAL)
                first.assertSynchronized(2, 1)
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(2, 2)
                val preserved =
                    other.account.db
                        .runDao()
                        .getAggregate(secondId.toString())!!
                        .toDomain()
                assertEquals(original.start, preserved.start)
                assertEquals(original.goalSnapshot, preserved.goalSnapshot)
                assertEquals(original.report, preserved.report)
                assertEquals(original.judgement, preserved.judgement)
                assertEquals(
                    xp,
                    other.account.db
                        .xpAwardDao()
                        .byRun(other.account.userId.toString(), secondId.toString()),
                )
                val remote =
                    first.api
                        .listRuns(null, 100)
                        .body()!!
                        .items
                assertTrue(remote.single { it.id == firstId.value }.judgement!!.promotionApplied)
                assertTrue(remote.single { it.id == secondId.value }.judgement!!.promotionApplied)
                other.promote()
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(3, 3)
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(3, 3)
            } finally {
                second?.account?.close()
                first.account.close()
            }
        }

    @Test
    fun `canonical retry stays before the next queued offline promotion`() =
        runTest {
            val first = Fixture(this)
            var second: Fixture? = null
            try {
                first.bootstrap()
                first.coordinator().syncNow(SyncReason.MANUAL)
                val other = Fixture(this, first)
                second = other
                assertTrue(other.restore(other.account).restore(other.account.userId, null) is DomainResult.Success)
                first.promote()
                other.promote()
                other.promote()
                first.coordinator().syncNow(SyncReason.MANUAL)
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(3, 3)
            } finally {
                second?.account?.close()
                first.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `finalized canonical challenge survives a remote reassessment before upload`() = historicalCanonicalResult(false)

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222)와 RECORD 축 전제(001 T220). 004 T133·003 T113·004 T108 뒤 1.6.0 재측정으로 다시 씀")
    fun `canonical challenge finalized after remote reassessment preserves its result`() = historicalCanonicalResult(true)

    private fun historicalCanonicalResult(finalizeAfterReplacement: Boolean) =
        runTest {
            val first = Fixture(this)
            var second: Fixture? = null
            try {
                first.bootstrap()
                first.coordinator().syncNow(SyncReason.MANUAL)
                val other = Fixture(this, first)
                second = other
                assertTrue(other.restore(other.account).restore(other.account.userId, null) is DomainResult.Success)
                val oldId = other.promote(finalize = !finalizeAfterReplacement)
                first.clock.advance(Duration.between(first.clock.now(), other.clock.now()))
                val firstId = first.promote()
                first.reserveReassessment()
                first.prepareMaintenance()
                first.coordinator().syncNow(SyncReason.MANUAL)
                first.assertSynchronized(3, 1)
                val canonical =
                    first.api
                        .getFoundation()
                        .body()!!
                        .stage!!
                if (finalizeAfterReplacement) {
                    other.clock.advance(Duration.between(other.clock.now(), first.clock.now()).plusMinutes(1))
                    other.finalize(oldId)
                }
                val original =
                    other.account.db
                        .runDao()
                        .getAggregate(oldId.toString())!!
                        .toDomain()
                if (finalizeAfterReplacement) {
                    assertTrue(original.judgement.finalizedAt!!.isAfter(canonical.reachedAt))
                    assertTrue(!original.startedAt.isAfter(canonical.reachedAt))
                }
                val xp =
                    other.account.db
                        .xpAwardDao()
                        .byRun(other.account.userId.toString(), oldId.toString())!!
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(3, 2)
                assertEquals(
                    canonical.ladderId,
                    other.api
                        .getFoundation()
                        .body()!!
                        .stage!!
                        .ladderId,
                )
                val preserved =
                    other.account.db
                        .runDao()
                        .getAggregate(oldId.toString())!!
                        .toDomain()
                assertEquals(original.start, preserved.start)
                assertEquals(original.goalSnapshot, preserved.goalSnapshot)
                assertEquals(original.report, preserved.report)
                assertEquals(original.judgement, preserved.judgement)
                assertEquals(
                    xp,
                    other.account.db
                        .xpAwardDao()
                        .byRun(other.account.userId.toString(), oldId.toString()),
                )
                val remote =
                    first.api
                        .listRuns(null, 100)
                        .body()!!
                        .items
                assertTrue(remote.single { it.id == oldId.value }.judgement!!.promotionApplied)
                assertTrue(remote.single { it.id == firstId.value }.judgement!!.promotionApplied)
                val week = canonical.belongingWeek
                assertEquals(
                    setOf(oldId.value, firstId.value),
                    first.stageApi
                        .listWeeklyGuides(week, week)
                        .body()!!
                        .items
                        .single()
                        .recognizedRunIds
                        .toSet(),
                )
                other.clock.advance(Duration.between(other.clock.now(), first.clock.now()).plusMinutes(1))
                other.promote()
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(4, 3)
                other.coordinator().syncNow(SyncReason.MANUAL)
                other.assertSynchronized(4, 3)
            } finally {
                second?.account?.close()
                first.account.close()
            }
        }

    private fun canonicalSelection(
        successor: Boolean,
        localDescendant: Boolean = false,
        localGoalChange: Boolean = false,
        startedDescendant: Boolean = false,
        descendantPromotion: Boolean = false,
        retryRace: Boolean = false,
    ) = runTest {
        val fixture = Fixture(this)
        try {
            fixture.bootstrap()
            val historical = fixture.promote()
            val earnedXp =
                fixture.account.db
                    .xpAwardDao()
                    .byRun(fixture.account.userId.toString(), historical.toString())!!
            assertTrue(earnedXp.amount > 0)
            if (localDescendant) {
                if (localGoalChange) {
                    fixture.changeGoal(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5000.0))
                } else {
                    fixture.reserveReassessment()
                    fixture.prepareMaintenance()
                }
                assertEquals(3, fixture.stateNumber())
                if (startedDescendant) fixture.promote(kind = if (descendantPromotion) RunKind.CHALLENGE else RunKind.MAINTENANCE)
            }
            val descendantSource =
                if (localDescendant) {
                    fixture.account.outbox().single { row ->
                        row.kind.name == "FOUNDATION" &&
                            com.learnrun.core.data.network.NetworkJson.json
                                .decodeFromString(FoundationMutationDto.serializer(), row.payload)
                                .ladderHistory
                                .isNotEmpty()
                    }
                } else {
                    null
                }
            val before =
                fixture.account.db
                    .runDao()
                    .loadPage(RunKind.entries, null, null, null, 100)
                    .map { it.run }
            val awards =
                before.associate { run ->
                    run.id to
                        fixture.account.db
                            .xpAwardDao()
                            .byRun(fixture.account.userId.toString(), run.id)
                }
            val delegate = fixture.stageApi
            val otherDevice =
                object : StageApi by delegate {
                    private var seeded = false

                    override suspend fun syncLadders(
                        body: StageLadderBatchDto,
                    ): Response<com.learnrun.core.data.network.dto.BatchResultDto> {
                        if (!seeded) {
                            val value = body.items.single()
                            val easier = value.firstStageGoal.copy(targetTimeMs = value.firstStageGoal.targetTimeMs!! + 60_000)
                            val rules = DefaultLadderRules()
                            val goal = Goal(Axis.RECORD, distanceMeters = easier.distanceMeters, targetTimeMs = easier.targetTimeMs)
                            val count =
                                generateSequence(goal) { rules.nextStageGoal(Axis.RECORD, it, value.targetDistanceMeters) }
                                    .take(StageRuleConfig.DEFAULT.maxStagesPerLadder)
                                    .count()
                            val canonical =
                                value.copy(
                                    firstStageGoal = easier,
                                    appliedAt = value.appliedAt.plusSeconds(1),
                                    maxStageNumber = value.firstStageNumber + count - 1,
                                )
                            val response = delegate.syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(canonical)))
                            assertEquals(
                                "APPLIED",
                                response
                                    .body()!!
                                    .results
                                    .single()
                                    .status,
                            )
                            val known = fixture.api.getFoundation().body()!!
                            val source =
                                fixture.account
                                    .outbox()
                                    .filter { it.kind.name == "FOUNDATION" }
                                    .map {
                                        com.learnrun.core.data.network.NetworkJson.json.decodeFromString(
                                            FoundationMutationDto.serializer(),
                                            it.payload,
                                        )
                                    }.first { it.stage?.ladderId == value.id }
                            val step =
                                LadderCalculator().stepAt(
                                    canonical
                                        .withMetadata(fixture.account.userId, 1, canonical.appliedAt)
                                        .toDomain(fixture.account.userId)
                                        .getOrNull()!!,
                                    canonical.firstStageNumber,
                                )!!
                            val applied =
                                source.ladderReservations.single().copy(
                                    choice = "EASIER",
                                    selectedFirstGoal = canonical.firstStageGoal,
                                    appliedAt = canonical.appliedAt,
                                )
                            val canonicalState =
                                source.stage!!.copy(
                                    maintenanceGoal = canonical.firstStageGoal,
                                    firstStageGoal = canonical.firstStageGoal,
                                    challengeGoal = step.challengeGoal?.toDto(),
                                    targetPace = step.paceRange.toDto(),
                                    reachedAt = canonical.appliedAt,
                                )
                            val appliedReply =
                                fixture.api.syncFoundation(
                                    FoundationMutationDto(
                                        UUID.randomUUID(),
                                        known.revision,
                                        canonicalState,
                                        goalChanges = emptyList(),
                                        measurements = emptyList(),
                                        ladderHistory = emptyList(),
                                        ladderReservations = listOf(applied),
                                    ),
                                )
                            assertTrue(appliedReply.toString(), appliedReply.isSuccessful)
                            if (successor) {
                                val other = Fixture(this@runTest, fixture)
                                try {
                                    assertTrue(other.restore(other.account).restore(other.account.userId, null) is DomainResult.Success)
                                    other.clock.advance(Duration.ofSeconds(2))
                                    other.reserveReassessment()
                                    other.prepareMaintenance()
                                    other.coordinator().syncNow(SyncReason.MANUAL)
                                    other.assertSynchronized(2, 0)
                                } finally {
                                    other.account.close()
                                }
                            }
                            seeded = true
                        }
                        return delegate.syncLadders(body)
                    }
                }
            val sentBodies = mutableMapOf<UUID, FoundationMutationDto>()
            val requestCounts = mutableMapOf<UUID, Int>()
            val conflicted = mutableSetOf<UUID>()
            var recoveryPending = false
            var initialRace = false
            var races = 0
            var lostAck = false
            var leaf: UUID? = null
            val racingTransport =
                object : FoundationApi by fixture.api {
                    private suspend fun reserveOnOtherDevice() {
                        val other = Fixture(this@runTest, fixture)
                        try {
                            assertTrue(other.restore(other.account).restore(other.account.userId, null) is DomainResult.Success)
                            other.recordReassessment()
                            other.coordinator().syncNow(SyncReason.MANUAL)
                            assertTrue(other.account.outbox().isEmpty())
                            assertEquals(1, other.stateNumber())
                            assertEquals(
                                1,
                                fixture.api
                                    .getFoundation()
                                    .body()!!
                                    .stage!!
                                    .currentStageNumber,
                            )
                        } finally {
                            other.account.close()
                        }
                    }

                    override suspend fun getFoundation(): Response<FoundationStateDto> {
                        val response = fixture.api.getFoundation()
                        if (recoveryPending && races < 2) {
                            recoveryPending = false
                            reserveOnOtherDevice()
                            races++
                        }
                        return response
                    }

                    override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
                        sentBodies.putIfAbsent(body.mutationId, body)?.let { assertEquals(it, body) }
                        requestCounts[body.mutationId] = (requestCounts[body.mutationId] ?: 0) + 1
                        if (!initialRace && body.stage != null && body.ladderReservations.isEmpty() &&
                            body.ladderHistory.isEmpty() && body.measurements.isEmpty() && body.goalChanges.isEmpty()
                        ) {
                            initialRace = true
                            reserveOnOtherDevice()
                        }
                        val response = fixture.api.syncFoundation(body)
                        if (response.code() == 409) {
                            conflicted += body.mutationId
                            recoveryPending = true
                        }
                        if (response.isSuccessful && races == 2 && body.stage != null && !lostAck) {
                            lostAck = true
                            leaf = body.mutationId
                            throw IOException("leaf acknowledgement lost")
                        }
                        return response
                    }
                }
            val coordinator =
                fixture.coordinator(transport = if (retryRace) racingTransport else fixture.api, stageTransport = otherDevice)
            coordinator.syncNow(SyncReason.MANUAL)
            if (retryRace) {
                assertEquals(2, races)
                assertTrue(lostAck)
                assertTrue(conflicted.size >= 2)
                val parents = fixture.account.outbox().filter { it.section == StageSyncHandler.CANONICAL_SOURCE }
                assertTrue(parents.size >= 2)
                val preserved =
                    fixture.account.db
                        .runDao()
                        .getRun(historical.toString())!!
                val original = before.single { it.id == historical.toString() }
                assertEquals(original.start, preserved.start)
                assertEquals(original.goalSnapshot, preserved.goalSnapshot)
                assertEquals(original.tracking, preserved.tracking)
                assertEquals(original.report, preserved.report)
                assertEquals(original.judgement, preserved.judgement)
                assertEquals(
                    earnedXp,
                    fixture.account.db
                        .xpAwardDao()
                        .byRun(fixture.account.userId.toString(), historical.toString()),
                )
                for (parent in parents) {
                    val sent = sentBodies.getValue(UUID.fromString(parent.mutationId))
                    val stored =
                        com.learnrun.core.data.network.NetworkJson.json
                            .decodeFromString(FoundationMutationDto.serializer(), parent.payload)
                            .copy(baseRevision = parent.baseRevision)
                    assertEquals(sent, stored)
                }
                assertEquals(
                    1,
                    fixture.api
                        .getFoundation()
                        .body()!!
                        .stage!!
                        .currentStageNumber,
                )
                coordinator.syncNow(SyncReason.MANUAL)
                assertEquals(2, requestCounts[leaf])
                assertFalse(fixture.account.outbox().any { it.mutationId == leaf.toString() })
                for (parent in parents) {
                    assertFalse(fixture.account.outbox().any { it.mutationId == parent.mutationId })
                    assertEquals(
                        null,
                        fixture.account.db.syncCursorDao().get(
                            fixture.account.userId.toString(),
                            "stage-canonical-parent:${StageSyncHandler.canonicalRetryId(parent.mutationId)}",
                        ),
                    )
                }
            }
            fixture.assertSynchronized(if (successor || localDescendant) 2 else 1, if (startedDescendant) 2 else 1)
            descendantSource?.let { source ->
                assertEquals(
                    source.payload,
                    fixture.account.db
                        .syncCursorDao()
                        .get(fixture.account.userId.toString(), "stage-canonical-source:${source.mutationId}")!!
                        .cursor,
                )
                val corrected = fixture.api.getFoundation().body()!!
                assertEquals(2, corrected.ladderHistory.single().newStartStageNumber)
                assertEquals(1, corrected.ladderHistory.single().previousLastStageNumber)
            }
            val remote =
                fixture.stageApi
                    .listLadders()
                    .body()!!
                    .items
                    .first()
            val reservation =
                fixture.api
                    .getFoundation()
                    .body()!!
                    .ladderReservations
                    .first { it.appliedLadderId == remote.id }
            assertEquals("EASIER", reservation.choice)
            assertEquals(remote.firstStageGoal, reservation.selectedFirstGoal)
            assertEquals(remote.appliedAt, reservation.appliedAt)
            val after =
                fixture.account.db
                    .runDao()
                    .loadPage(RunKind.entries, null, null, null, 100)
                    .map { it.run }
                    .filter { run -> before.any { it.id == run.id } }
            assertEquals(before.map { it.id }.toSet(), after.map { it.id }.toSet())
            assertEquals(before.map { it.start }, after.map { it.start })
            assertEquals(before.map { it.goalSnapshot }, after.map { it.goalSnapshot })
            assertEquals(before.map { it.tracking }, after.map { it.tracking })
            assertEquals(before.map { it.report }, after.map { it.report })
            assertEquals(before.map { it.judgement }, after.map { it.judgement })
            assertEquals(
                awards,
                before.associate { run ->
                    run.id to
                        fixture.account.db
                            .xpAwardDao()
                            .byRun(fixture.account.userId.toString(), run.id)
                },
            )
            assertEquals(
                earnedXp,
                fixture.account.db
                    .xpAwardDao()
                    .byRun(fixture.account.userId.toString(), historical.toString()),
            )
            val historicalRemote =
                fixture.api
                    .listRuns(null, 100)
                    .body()!!
                    .items
                    .single { it.id == historical.value }
            assertTrue(historicalRemote.judgement!!.promotionApplied)
            fixture.clock.advance(Duration.ofSeconds(2))
            fixture.promote()
            fixture.coordinator().syncNow(SyncReason.MANUAL)
            fixture.assertSynchronized(if (successor || localDescendant) 3 else 2, if (startedDescendant) 3 else 2)
            fixture.coordinator().syncNow(SyncReason.MANUAL)
            fixture.assertSynchronized(if (successor || localDescendant) 3 else 2, if (startedDescendant) 3 else 2)
        } finally {
            fixture.account.close()
        }
    }

    @Test
    fun `committed foundation ACK loss retries stable body after coordinator recreation`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                val lost = LostAck(fixture.api)
                fixture.coordinator(lost).syncNow(SyncReason.MANUAL)
                assertTrue(lost.committed)
                assertTrue(fixture.account.outbox().isNotEmpty())
                fixture.coordinator(lost).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(2, 1)
                assertEquals(lost.requests[0], lost.requests[1])
            } finally {
                fixture.account.close()
            }
        }

    private class LostAck(
        private val delegate: FoundationApi,
    ) : FoundationApi by delegate {
        var committed = false
        val requests = mutableListOf<FoundationMutationDto>()

        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
            requests += body
            val response = delegate.syncFoundation(body)
            if (!committed && response.isSuccessful) {
                committed = true
                throw IOException("response lost after remote commit")
            }
            return response
        }
    }

    /** 실제 서버 MutationLedger처럼 성공한 foundation 요청은 revision 검사 전에 재생한다. */
    private class FoundationReceipts(
        private val delegate: FoundationApi,
    ) : FoundationApi by delegate {
        private val receipts = mutableMapOf<UUID, Pair<FoundationMutationDto, FoundationStateDto>>()

        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
            receipts[body.mutationId]?.let { (sent, ack) ->
                return if (sent == body) {
                    Response.success(ack)
                } else {
                    Response.error(409, """{"error":{"code":"MUTATION_CONFLICT","message":"Changed mutation body"}}""".toResponseBody())
                }
            }
            val response = delegate.syncFoundation(body)
            if (response.isSuccessful) receipts[body.mutationId] = body to requireNotNull(response.body())
            return response
        }
    }

    @Test
    fun `late ladder ACK cannot enter the newly opened account`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                val otherUser = Id(UUID.randomUUID())
                val delegate = fixture.stageApi
                val switchDuringRequest =
                    object : StageApi by delegate {
                        override suspend fun syncLadders(
                            body: StageLadderBatchDto,
                        ): Response<com.learnrun.core.data.network.dto.BatchResultDto> {
                            val reply = delegate.syncLadders(body)
                            assertTrue(reply.isSuccessful)
                            fixture.account.databases.open(otherUser)
                            return reply
                        }
                    }
                supervisorScope {
                    val request = async { fixture.coordinator(stageTransport = switchDuringRequest).syncNow(SyncReason.MANUAL) }
                    try {
                        request.await()
                    } catch (_: kotlinx.coroutines.CancellationException) {
                        assertTrue(request.isCancelled)
                    }
                }
                val active = fixture.account.databases.current.value!!
                assertEquals(otherUser, active.userId)
                assertTrue(
                    active.database
                        .stageLadderDao()
                        .list(otherUser.toString())
                        .isEmpty(),
                )
                assertTrue(
                    active.database
                        .outboxDao()
                        .listAll()
                        .isEmpty(),
                )
                assertEquals(null, active.database.stageDao().getStage(otherUser.toString()))
            } finally {
                fixture.account.close()
            }
        }

    @Test
    fun `canonical ladder conflict keeps the selected goal and source run snapshots`() =
        runTest {
            val fixture = Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                val snapshots =
                    fixture.account.db
                        .runDao()
                        .loadPage(RunKind.entries, null, null, null, 100)
                        .associate { it.run.id to it.run.start }
                val delegate = fixture.stageApi
                val otherDevice =
                    object : StageApi by delegate {
                        private var seeded = false

                        override suspend fun syncLadders(
                            body: StageLadderBatchDto,
                        ): Response<com.learnrun.core.data.network.dto.BatchResultDto> {
                            if (!seeded) {
                                val canonical =
                                    body.copy(
                                        mutationId = UUID.randomUUID(),
                                        items =
                                            body.items.map {
                                                it.copy(createdAt = it.createdAt.minusSeconds(1))
                                            },
                                    )
                                assertTrue(delegate.syncLadders(canonical).isSuccessful)
                                seeded = true
                            }
                            return delegate.syncLadders(body)
                        }
                    }
                fixture.coordinator(stageTransport = otherDevice).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(2, 1)
                val after =
                    fixture.account.db
                        .runDao()
                        .loadPage(RunKind.entries, null, null, null, 100)
                        .associate { it.run.id to it.run.start }
                assertEquals(snapshots, after)
                val remote =
                    fixture.stageApi
                        .listLadders()
                        .body()!!
                        .items
                        .single()
                assertEquals(
                    remote.createdAt,
                    fixture.account.db
                        .stageLadderDao()
                        .get(remote.id.toString())!!
                        .createdAt,
                )
            } finally {
                fixture.account.close()
            }
        }

    internal class Fixture(
        private val scope: CoroutineScope,
        remote: Fixture? = null,
    ) {
        val account: TestAccount = TestAccount.open(remote?.account?.userId ?: Id(UUID.randomUUID()))
        val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
        private val ids = SeededIdGenerator(UUID.randomUUID().leastSignificantBits)
        private val outbox = OutboxWriter(ids)
        private val engine = StageRuleEngineImpl()

        // stage-2.0.0 첫 여정. 4km/26분 측정·10km 고정 → 줄이기 1단계 75:59(목표 기록이 있는 거리 고정 여정).
        private val sample = SampleRunGenerator.generate(SampleScenario.STAGE_FIRST_JOURNEY_REDUCE, 84, clock, account.userId)
        val api: FoundationApi
        val stageApi: StageApi
        private val runs = repositories(account)
        private val stages = stageRepository(account)

        private fun stageRepository(owner: TestAccount) =
            StageRepositoryImpl(
                owner.databases,
                outbox,
                clock,
                engine,
                ids,
                finalizedHooks = setOf(XpAwardWriter(XpAwardStore(), ids, clock)),
                stageOutbox = StageOutbox(outbox),
            )

        init {
            val url = System.getProperty("learnrun.stage.liveBaseUrl")
            println("StageSyncContractTest transport=" + if (url == null) "fake" else "live controllers")
            if (remote != null) {
                api = remote.api
                stageApi = remote.stageApi
            } else if (url == null) {
                api = FoundationReceipts(FakeFoundationApi(clock, userId = account.userId.value))
                stageApi = FakeStageApi({ account.userId }, { api }, clock)
            } else {
                val client =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            chain.proceed(
                                chain
                                    .request()
                                    .newBuilder()
                                    .header("X-Stage-Test-User", account.userId.toString())
                                    .build(),
                            )
                        }.build()
                api = FoundationApi.create(url, client)
                stageApi = StageApi.create(url, client)
            }
        }

        fun coordinator(
            transport: FoundationApi = api,
            stageTransport: StageApi = stageApi,
            owner: TestAccount = account,
        ) = SyncCoordinatorImpl(
            owner.databases,
            transport,
            SessionRefresher { false },
            Scheduler,
            clock,
            scope,
            outbox = outbox,
            stageSync = StageSyncHandler(stageTransport, owner.databases),
        )

        private fun repositories(owner: TestAccount) =
            RunRepositoryImpl(
                owner.databases,
                outbox,
                clock,
                ids,
                RunCompletionNotifier(),
                owner.consents(outbox, clock, ids),
            )

        fun restore(
            owner: TestAccount,
            stageTransport: StageApi = stageApi,
        ) = InitialRestore(
            api,
            owner.databases,
            repositories(owner),
            clock,
            StageRestore(stageTransport, owner.databases, clock),
        )

        suspend fun bootstrap() {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            success(
                ProfileRepositoryImpl(account.databases, outbox, clock, ids).patch(
                    ProfilePatch(
                        experience = Patch.Set(sample.profile.experience),
                        axis = Patch.Set(sample.profile.axis),
                        targetDistanceMeters = Patch.Set(sample.profile.targetDistanceMeters),
                        goal = Patch.Set(sample.profile.goal),
                        weeklyFrequency = Patch.Set(sample.profile.weeklyFrequency),
                    ),
                ),
            )
            val reservation = assessment(reassessment = false)
            success(stages.selectLadder(reservation, LadderChoice.DEFAULT))
            // 003 AssessmentRepositoryImpl처럼 늘리기·줄이기 첫 여정의 목표를 프로필 최종 목표로 저장한다(목표 하나로 합치기).
            val stage = requireNotNull(account.db.stageDao().getStage(account.userId.toString())).toDomain()
            val applied =
                requireNotNull(
                    account.db
                        .stageLadderDao()
                        .get(stage.ladderId.toString()),
                ).toDomain().appliedProfileGoal
            if (applied?.goal != null && applied.goal != sample.profile.goal) {
                success(
                    ProfileRepositoryImpl(account.databases, outbox, clock, ids).patch(
                        ProfilePatch(
                            axis = Patch.Set(applied.axis),
                            targetDistanceMeters = Patch.Set(null),
                            goal = Patch.Set(applied.goal),
                        ),
                    ),
                )
            }
        }

        private suspend fun assessment(reassessment: Boolean): Id {
            val runId = if (reassessment) ids.newId() else sample.runs.single().id
            val assessment =
                sample.runs.single().copy(
                    report = null,
                    id = runId,
                    start =
                        sample.runs
                            .single()
                            .start
                            .copy(runId = runId, aiConsentId = null, trainingConsentId = null),
                )
            val request =
                StartRequest(
                    assessment.id,
                    assessment.kind,
                    assessment.goalSnapshot,
                    assessment.mode,
                    assessment.phonePosition,
                    null,
                    startedAt = assessment.startedAt,
                    startSnapshot = assessment.start,
                )
            success(runs.start(request))
            success(runs.finish(assessment.id, TrackingResult(assessment.tracking)))
            val measurement =
                sample.measurements.single().copy(
                    id = ids.newId(),
                    runId = runId,
                    type = if (reassessment) MeasurementType.REASSESSMENT else MeasurementType.FIRST,
                )
            success(stages.saveAssessment(measurement))
            val reservation =
                sample.ladderReservations.single().copy(
                    status = LadderReservationStatus.AWAITING_SELECTION,
                    id = ids.newId(),
                    measurementId = measurement.id,
                    boundary = if (reassessment) ReservationBoundary.NEXT_STAGE_RUN else ReservationBoundary.INITIAL_SELECTION,
                    choice = null,
                    selectedFirstGoal = null,
                    selectedAt = null,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                )
            account.db.withTransaction {
                val existing =
                    account.db
                        .stageDao()
                        .listReservations(account.userId.toString())
                        .map { it.toDomain() }
                saveFoundationRows(
                    account.db,
                    outbox,
                    account.userId,
                    reservation.id,
                    ReservationPolicy.onNewProposal(existing, reservation),
                )
            }
            return reservation.id
        }

        suspend fun replace() {
            success(stages.selectLadder(assessment(reassessment = true), LadderChoice.DEFAULT))
            prepareMaintenance()
            assertEquals(3, stateNumber())
            changeGoal(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5000.0))
            assertEquals(4, stateNumber())
        }

        suspend fun reserveReassessment() {
            success(stages.selectLadder(assessment(reassessment = true), LadderChoice.DEFAULT))
        }

        suspend fun recordReassessment() {
            assessment(reassessment = true)
        }

        suspend fun changeGoal(
            axis: Axis,
            goal: Goal,
        ) {
            clock.advance(Duration.ofMinutes(1))
            val profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
            success(
                profiles.patch(
                    ProfilePatch(
                        axis = Patch.Set(axis),
                        targetDistanceMeters = Patch.Set(null),
                        goal = Patch.Set(goal),
                    ),
                ),
            )
            prepareMaintenance()
        }

        suspend fun prepareMaintenance(owner: TestAccount = account) {
            val state =
                owner.db
                    .stageDao()
                    .getStage(owner.userId.toString())!!
                    .toDomain()
            val id = ids.newId()
            val base = RunFixtures.freshAssessmentRun(id, clock.now())
            val goal = GoalSnapshot(GoalSnapshotKind.STAGE, state.maintenanceGoal, state.ladderId, state.currentStageNumber, null, null)
            success(
                stageRepository(owner).prepareStart(
                    StartRequest(
                        id,
                        RunKind.MAINTENANCE,
                        goal,
                        base.mode,
                        null,
                        null,
                        startedAt = clock.now(),
                        startSnapshot = base.start,
                    ),
                ),
            )
        }

        suspend fun promote(
            finalize: Boolean = true,
            kind: RunKind = RunKind.CHALLENGE,
        ): Id {
            val state =
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            val challenge = kind == RunKind.CHALLENGE
            val target = LadderCalculator().stepAt(ladder, state.currentStageNumber + if (challenge) 1 else 0)!!
            val id = ids.newId()
            val base = RunFixtures.freshAssessmentRun(id, clock.now())
            val goal = GoalSnapshot(GoalSnapshotKind.STAGE, target.maintenanceGoal, ladder.id, target.stageNumber, null, null)
            val snapshot =
                base.start.copy(
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = state.currentStageNumber,
                    selectedStageNumber = state.currentStageNumber,
                    challengeStageNumber = target.stageNumber.takeIf { challenge },
                    challengeGoal = target.maintenanceGoal.takeIf { challenge },
                    targetPace = target.paceRange,
                )
            val request =
                StartRequest(
                    id,
                    kind,
                    goal,
                    base.mode,
                    null,
                    null,
                    startedAt = clock.now(),
                    startSnapshot = snapshot,
                )
            val prepared = stages.prepareStart(request)
            success(prepared)
            success(runs.start(request.copy(startSnapshot = prepared.getOrNull()!!)))
            val pace = (target.paceRange.fastSecPerKm + target.paceRange.slowSecPerKm) / 2
            val goalMs =
                target.maintenanceGoal.targetTimeMs
                    ?: target.maintenanceGoal.durationMs
                    ?: (target.maintenanceGoal.distanceMeters!! * pace).toLong()
            val minutes = (goalMs / 60_000 + 2).toInt()
            val route = ReportTracks.route(clock.now(), List(minutes) { ReportTracks.Leg(60, pace) }, 100.0)
            val measured = ReportTracks.tracking(route)
            val tracking =
                measured.copy(
                    averagePaceSecPerKm = measured.movingMs.toDouble() / measured.distanceMeters,
                    completed = true,
                    trackingEndReason = com.learnrun.core.domain.model.run.TrackingEndReason.GOAL,
                )
            clock.advance(Duration.ofMinutes(minutes.toLong()))
            success(runs.finish(id, TrackingResult(tracking)))
            val run =
                account.db
                    .runDao()
                    .getAggregate(id.toString())!!
                    .toDomain()
            val report = ReportJudgementEngine(clock, ReportRules.from(ReportRuleSet.Default)).evaluate(run, null, null)
            val port: ReportResult = ReportRecordMapper.toPortResult(report)
            success(runs.supplementReport(id, port))
            val completed =
                account.db
                    .runDao()
                    .getAggregate(id.toString())!!
                    .toDomain()
            assertEquals(true, completed.report!!.passed)
            if (!finalize) {
                clock.advance(Duration.ofMinutes(1))
                return id
            }
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), completed.start.belongingWeek)!!
                    .toDomain()
            val decision = engine.applyJudgement(state, completed, JudgementContext(ladder, guide, clock.now()))
            success(stages.finalizeJudgement(id, decision))
            assertEquals(
                challenge,
                account.db
                    .runDao()
                    .getRun(id.toString())!!
                    .judgement.promotionApplied,
            )
            clock.advance(Duration.ofMinutes(1))
            return id
        }

        suspend fun finalize(id: Id) {
            val state =
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            val run =
                account.db
                    .runDao()
                    .getAggregate(id.toString())!!
                    .toDomain()
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), run.start.belongingWeek)!!
                    .toDomain()
            success(stages.finalizeJudgement(id, engine.applyJudgement(state, run, JudgementContext(ladder, guide, clock.now()))))
        }

        suspend fun stateNumber() =
            account.db
                .stageDao()
                .getStage(account.userId.toString())!!
                .currentStageNumber

        suspend fun assertSynchronized(
            number: Int,
            completed: Int,
        ) {
            assertTrue("Remaining rows: ${account.outbox().map { it.section to it.lastError }}", account.outbox().isEmpty())
            assertEquals(
                number,
                api
                    .getFoundation()
                    .body()!!
                    .stage!!
                    .currentStageNumber,
            )
            assertEquals(number, stateNumber())
            val week =
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .belongingWeek
            assertEquals(
                completed,
                stageApi
                    .listWeeklyGuides(week, week)
                    .body()!!
                    .items
                    .single()
                    .completedRuns,
            )
        }

        private fun success(result: DomainResult<*>) {
            assertTrue(result.toString(), result is DomainResult.Success)
        }
    }

    private companion object {
        // stage-api.yaml 2.0.0 StageLadderCreate.required
        val LADDER_CREATE_REQUIRED =
            setOf(
                "id",
                "journeyId",
                "journeyIndex",
                "axis",
                "kind",
                "fixedDurationMs",
                "targetDistanceMeters",
                "finalTargetDistanceMeters",
                "finalTargetRecordMs",
                "journeyGoal",
                "intermediateGoal",
                "source",
                "previousLadderId",
                "ladderReservationId",
                "goalChangeReservationId",
                "basisRunId",
                "basisMeasurementId",
                "firstStageNumber",
                "firstStageGoal",
                "startVdot",
                "firstGap",
                "firstPaceRange",
                "maxStageNumber",
                "ruleVersion",
                "createdAt",
                "appliedAt",
            )
    }

    private object Scheduler : SyncScheduler {
        override fun enqueue(
            userId: Id,
            delay: Duration,
        ) = Unit

        override fun cancel(userId: Id) = Unit
    }
}
