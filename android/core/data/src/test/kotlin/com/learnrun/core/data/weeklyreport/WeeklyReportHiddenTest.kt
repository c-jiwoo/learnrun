package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyPickRole
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 018 T089: 운영자가 감춘 주간 리포트(HIDDEN)를 받으면 Room AI 글을 비우고 상세에서 AI 글만 사라진다. 늦게 도착한 과거 응답이 감춤을 되돌리지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyReportHiddenTest {
    private lateinit var account: TestAccount
    private val api = StubApi()
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    private lateinit var repository: DefaultWeeklyReportRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository =
            DefaultWeeklyReportRepository(
                databases = account.databases,
                api = api,
                syncCoordinator = StubSync(),
                clock = FixedClock(Instant.parse("2026-10-26T00:10:00Z"), ZoneId.of("Asia/Seoul")),
                scope = scope,
                outbox = OutboxWriter(SeededIdGenerator(18089)),
            )
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        account.close()
    }

    @Test
    fun `증분 조회로 HIDDEN을 받으면 AI 글을 비우고 수치와 카드는 남긴다`() =
        runTest {
            api.pages["start"] = page(view(revision = 1, aiStatus = "GENERATED"), next = "c1")
            repository.syncChanges()
            assertTrue(repository.observe(WEEK).first()!!.ai is WeeklyAi.Shown)

            api.pages["c1"] = page(view(revision = 2, aiStatus = "HIDDEN"), next = "c2")
            repository.syncChanges()

            val row = account.db.weeklyReportDao().get(WEEK)!!
            assertEquals(WeeklyAiStatusCode.HIDDEN, row.aiStatus)
            assertNull(row.aiSections)
            val report = repository.observe(WEEK).first()!!
            assertEquals(WeeklyAi.Hidden, report.ai)
            assertEquals(3, report.summary.runCount)
            assertEquals(listOf(WeeklyPickRole.ONLY), report.picks.map { it.role })
        }

    @Test
    fun `감춘 뒤 늦게 온 과거 응답은 감춤을 되돌리지 않는다`() =
        runTest {
            api.pages["start"] = page(view(revision = 2, aiStatus = "HIDDEN"), next = "c1")
            repository.syncChanges()

            api.single[WEEK] = view(revision = 1, aiStatus = "GENERATED")
            repository.refresh(WEEK)

            assertEquals(WeeklyAi.Hidden, repository.observe(WEEK).first()!!.ai)
            assertEquals(
                2L,
                account.db
                    .weeklyReportDao()
                    .get(WEEK)!!
                    .revision,
            )
        }

    @Test
    fun `감춘 리포트는 revision이 더 높은 GENERATED 응답이 와도 AI 글을 다시 보이지 않는다`() =
        runTest {
            api.pages["start"] = page(view(revision = 2, aiStatus = "HIDDEN"), next = "c1")
            repository.syncChanges()

            val readAt = Instant.parse("2026-10-26T01:00:00Z")
            api.single[WEEK] = view(revision = 3, aiStatus = "GENERATED", readAt = readAt)
            repository.refresh(WEEK)

            val row = account.db.weeklyReportDao().get(WEEK)!!
            assertEquals(WeeklyAiStatusCode.HIDDEN, row.aiStatus)
            assertNull(row.aiSections)
            // AI 글 밖의 값은 새 응답을 따른다.
            assertEquals(3L, row.revision)
            assertEquals(readAt, row.readAt)
            assertEquals(WeeklyAi.Hidden, repository.observe(WEEK).first()!!.ai)
        }

    private fun page(
        item: WeeklyReportViewDto,
        next: String,
    ) = WeeklyReportPageDto(listOf(item), next, false)

    private fun view(
        revision: Long,
        aiStatus: String,
        readAt: Instant? = null,
    ) = WeeklyReportViewDto(
        weekStart = WEEK,
        summary = WeeklySummaryDto(3, 12_400.0, 4_680_000, WeeklyGoalDto("NOT_ACHIEVED", 1, 3), null),
        picks =
            listOf(
                WeeklyPickDto(
                    "ONLY",
                    UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"),
                    WEEK.plusDays(2),
                    "MAINTENANCE",
                    4_100.0,
                    "PASSED",
                ),
            ),
        aiStatus = aiStatus,
        aiSections =
            if (aiStatus == "GENERATED") {
                WeeklyAiSectionsDto(
                    listOf("지난주에도 꾸준히 달렸어요."),
                    WeeklyAiPicksDto(listOf("가장 길게 달린 러닝이었어요.")),
                    listOf("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요."),
                    listOf("이번 주도 지금처럼 달려요.", "가볍게 시작해요."),
                )
            } else {
                null
            },
        aggregatedAt = Instant.parse("2026-10-25T18:05:00Z"),
        hasLaterRuns = false,
        readAt = readAt,
        revision = revision,
        updatedAt = Instant.parse("2026-10-25T18:06:00Z"),
    )

    private class StubApi : WeeklyReportApi {
        val pages = mutableMapOf<String, WeeklyReportPageDto>()
        val single = mutableMapOf<LocalDate, WeeklyReportViewDto>()

        override suspend fun listWeeklyReportChanges(
            cursor: String?,
            limit: Int,
        ): Response<WeeklyReportPageDto> = Response.success(pages.getValue(cursor ?: "start"))

        override suspend fun getWeeklyReport(weekStart: LocalDate): Response<WeeklyReportViewDto> =
            Response.success(single.getValue(weekStart))

        override suspend fun putWeeklyReportRead(
            weekStart: LocalDate,
            body: WeeklyReportReadPutDto,
        ): Response<WeeklyReportViewDto> = error("이 테스트는 읽음 표시를 보내지 않는다")
    }

    private class StubSync : SyncCoordinator {
        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))
    }

    private companion object {
        val WEEK: LocalDate = LocalDate.parse("2026-10-19")
    }
}
