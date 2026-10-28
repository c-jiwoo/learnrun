package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
