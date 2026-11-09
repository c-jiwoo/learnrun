package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageRestoreTest {
    private val clock = FixedClock(StageRemoteFixtures.now, ZoneId.of("Asia/Seoul"))

    @Test
    fun `initial restore pages historical guides and duplicate restore preserves local recognized IDs`() =
        runTest {
            val account = TestAccount.open(StageRemoteFixtures.user)
            try {
                val stage = ReadOnlyStageApi()
                val first = StageRemoteFixtures.week.minusWeeks(110)
                val appliedAt =
                    first
                        .atStartOfDay(clock.zoneId())
                        .toInstant()
                stage.ladder =
                    StageRemoteFixtures
                        .ladder()
                        .copy(createdAt = appliedAt, appliedAt = appliedAt)
                        .withMetadata(account.userId, 1, clock.now())
                val remoteRun = UUID.randomUUID()
                val localRun = UUID.randomUUID()
                stage.guide =
                    StageRemoteFixtures
                        .guide(listOf(remoteRun))
                        .copy(weekStart = first)
                        .withMetadata(clock.now(), 2, clock.now())
                val local =
                    stage.guide!!
                        .copy(
                            weeklyFrequency = 4,
                            slotKinds = listOf("MAINTENANCE", "MAINTENANCE", "MAINTENANCE", "CHALLENGE"),
                            recognizedRunIds = listOf(localRun),
                            completedRuns = 1,
                            revision = 0,
                        ).toDomain(account.userId)
                        .getOrNull()!!
                account.db.weeklyRunGuideDao().merge(local.toEntity())
                val restore = restore(account, stage)
                assertTrue(restore.needsRestore(account.userId))
                repeat(2) {
                    assertTrue(restore.restore(account.userId, null) is DomainResult.Success)
                    assertFalse(restore.needsRestore(account.userId))
                    val saved =
                        account.db
                            .weeklyRunGuideDao()
                            .get(account.userId.toString(), first)!!
                            .toDomain()
                    assertEquals(3, saved.weeklyFrequency)
                    assertEquals(setOf(remoteRun, localRun), saved.recognizedRunIds.map { it.value }.toSet())
                }
                assertTrue(stage.ranges.size >= 6)
                assertTrue(stage.ranges.all { ChronoUnit.WEEKS.between(it.first, it.second) <= 52 })
                assertEquals(
                    1,
                    account.db
                        .stageLadderDao()
                        .list(account.userId.toString())
                        .size,
                )
            } finally {
                account.close()
            }
        }

    @Test
    fun `guide failure keeps initial restore incomplete after runs were restored`() =
        runTest {
            val account = TestAccount.open(StageRemoteFixtures.user)
            try {
                val stage = ReadOnlyStageApi()
                stage.ladder = StageRemoteFixtures.ladder().withMetadata(account.userId, 1, clock.now())
                stage.failGuides = true
                val restore = restore(account, stage)
                assertTrue(restore.restore(account.userId, null) is DomainResult.Failure)
                assertTrue(restore.needsRestore(account.userId))
                stage.failGuides = false
                assertTrue(restore.restore(account.userId, null) is DomainResult.Success)
                assertFalse(restore.needsRestore(account.userId))
            } finally {
                account.close()
            }
        }

    @Test
    fun `사다리 짝이 없는 서버 Journey는 건너뛰고 짝이 맞는 Journey만 넣어 복원을 끝낸다`() =
        runTest {
            val account = TestAccount.open(StageRemoteFixtures.user)
            try {
                val sample = SampleRunGenerator.generate(SampleScenario.STAGE_FIRST_JOURNEY_EXTEND, 84, clock, account.userId)
                val ladder = sample.stageLadders.single()
                val paired = sample.journeys.single()
                // 이 계정 사다리가 없는 끝난 여정. 다시 복원해도 사다리가 생기지 않는다.
                val orphan =
                    paired.copy(
                        id = Id(UUID.randomUUID()),
                        ladderId = Id(UUID.randomUUID()),
                        endedAt = paired.startedAt.plusSeconds(60),
                        endReason = JourneyEndReason.GOAL_CHANGE,
                    )
                account.db.stageLadderDao().insert(ladder.toEntity())
                val snapshot = FoundationStateDto(1, clock.now(), null, journeys = listOf(orphan.toDto(), paired.toDto()))
                account.db.syncCursorDao().upsert(
                    SyncCursorEntity(
                        account.userId.toString(),
                        StageSyncHandler.FOUNDATION_STATE,
                        NetworkJson.json.encodeToString(FoundationStateDto.serializer(), snapshot),
                        1,
                    ),
                )

                val result = StageRestore(ReadOnlyStageApi(), account.databases, clock).guides(account.db, account.userId)

                assertEquals(DomainResult.Success(Unit), result)
                assertEquals(
                    listOf(paired.id.toString()),
                    account.db
                        .journeyDao()
                        .listJourneys(account.userId.toString())
                        .map { it.id },
                )
                assertNotNull(account.db.syncCursorDao().get(account.userId.toString(), StageRestore.STREAM_RESTORED))
            } finally {
                account.close()
            }
        }

    @Test
    fun `지금 stage가 가리키는 여정이 사다리 짝이 없으면 복원을 끝내지 않고 다음에 다시 한다`() =
        runTest {
            val account = TestAccount.open(StageRemoteFixtures.user)
            try {
                val sample = SampleRunGenerator.generate(SampleScenario.STAGE_FIRST_JOURNEY_EXTEND, 84, clock, account.userId)
                val journey = sample.journeys.single()
                // 로컬 사다리는 같은 id지만 다른 journeyId를 가리킨다(짝 없음). stage는 서버 Journey를 가리킨다.
                val ladder = sample.stageLadders.single().copy(journeyId = Id(UUID.randomUUID()))
                account.db.stageLadderDao().insert(ladder.toEntity())
                account.db.stageDao().upsertStage(requireNotNull(sample.stageState).toEntity())
                val snapshot = FoundationStateDto(1, clock.now(), null, journeys = listOf(journey.toDto()))
                account.db.syncCursorDao().upsert(
                    SyncCursorEntity(
                        account.userId.toString(),
                        StageSyncHandler.FOUNDATION_STATE,
                        NetworkJson.json.encodeToString(FoundationStateDto.serializer(), snapshot),
                        1,
                    ),
                )

                val result = StageRestore(ReadOnlyStageApi(), account.databases, clock).guides(account.db, account.userId)

                assertTrue("$result", result is DomainResult.Failure)
                assertTrue(
                    account.db
                        .journeyDao()
                        .listJourneys(account.userId.toString())
                        .isEmpty(),
                )
                assertNull(account.db.syncCursorDao().get(account.userId.toString(), StageRestore.STREAM_RESTORED))
            } finally {
                account.close()
            }
        }

    private fun restore(
        account: TestAccount,
        stage: StageApi,
    ): InitialRestore {
        val api = FakeFoundationApi(clock, userId = account.userId.value)
        val ids = SeededIdGenerator(84)
        val outbox = OutboxWriter(ids)
        val runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        return InitialRestore(api, account.databases, runs, clock, StageRestore(stage, account.databases, clock))
    }

    /** 복원 응답만 제공한다. 업로드가 불가능한 순서를 fake로 수락하지 않는다. */
    private class ReadOnlyStageApi : StageApi {
        var ladder: StageLadderDto? = null
        var guide: WeeklyRunGuideDto? = null
        var failGuides = false
        val ranges = mutableListOf<Pair<LocalDate, LocalDate>>()

        override suspend fun listLadders() = Response.success(StageLadderPageDto(listOfNotNull(ladder)))

        override suspend fun listWeeklyGuides(
            from: LocalDate?,
            to: LocalDate?,
        ): Response<WeeklyRunGuidePageDto> {
            val start = requireNotNull(from)
            val end = requireNotNull(to)
            ranges += start to end
            if (failGuides) return Response.error(503, "{}".toResponseBody())
            return Response.success(WeeklyRunGuidePageDto(listOfNotNull(guide).filter { it.weekStart in start..end }))
        }

        override suspend fun syncLadders(body: StageLadderBatchDto): Response<BatchResultDto> = error("restore must not upload")

        override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto): Response<BatchResultDto> = error("restore must not upload")
    }
}
