package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyPickRole
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 018 T038: 증분 조회 cursor 저장과 revision 비교 저장, 목록 순서와 "새 리포트", 읽음 처음 값 유지·outbox 1건, 단건 404 무시.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DefaultWeeklyReportRepositoryTest {
    private lateinit var account: TestAccount
    private val api = StubWeeklyReportApi()
    private val sync = StubSyncCoordinator()
    private val clock = FixedClock(Instant.parse("2026-10-26T00:10:00Z"), ZoneId.of("Asia/Seoul"))
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    private lateinit var repository: DefaultWeeklyReportRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository =
            DefaultWeeklyReportRepository(
                databases = account.databases,
                api = api,
                syncCoordinator = sync,
                clock = clock,
                scope = scope,
                outbox = OutboxWriter(SeededIdGenerator(18038)),
            )
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        account.close()
    }

    @Test
    fun `증분 조회는 페이지를 이어 받아 저장하고 마지막 cursor를 남긴다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1), view(WEEK_2)), next = "c1", hasMore = true)
            api.pages["c1"] = page(listOf(view(WEEK_3)), next = "c2", hasMore = false)

            repository.syncChanges()

            assertEquals(listOf(null, "c1"), api.cursors)
            assertEquals("c2", cursor())
            assertEquals(3, repository.observeList().first().size)

            api.pages["c2"] = page(emptyList(), next = "c2", hasMore = false)
            repository.syncChanges()
            assertEquals("c2", api.cursors.last())
        }

    @Test
    fun `알 수 없는 AI 상태도 버리지 않고 AI 글 없이 저장한다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1, aiStatus = "SOMETHING_NEW")), next = "c1")

            repository.syncChanges()

            val report = repository.observe(WEEK_1).first()!!
            assertEquals(WeeklyAi.Hidden, report.ai)
            assertEquals(3, report.summary.runCount)
            assertEquals("c1", cursor())
        }

    @Test
    fun `저장하지 못한 항목이 있으면 그 페이지 cursor를 올리지 않고 다음에 다시 받는다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1), view(WEEK_2)), next = "c1")
            account.failOn("weekly_reports", condition = "NEW.week_start = '$WEEK_2'")

            repository.syncChanges()

            assertNull(cursor())
            assertNull(repository.observe(WEEK_2).first())

            account.clearFailures("weekly_reports")
            repository.syncChanges()

            assertEquals(listOf(null, null), api.cursors)
            assertEquals("c1", cursor())
            assertEquals(WEEK_2, repository.observe(WEEK_2).first()!!.weekStart)
        }

    @Test
    fun `같거나 낮은 revision은 덮어쓰지 않는다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1, revision = 3, aiStatus = "GENERATED")), next = "c1")
            repository.syncChanges()
            api.pages["c1"] = page(listOf(view(WEEK_1, revision = 2, aiStatus = "HIDDEN")), next = "c2")

            repository.syncChanges()

            val report = repository.observe(WEEK_1).first()!!
            assertTrue(report.ai is WeeklyAi.Shown)
            assertEquals(
                3L,
                account.db
                    .weeklyReportDao()
                    .get(WEEK_1)!!
                    .revision,
            )
        }

    @Test
    fun `목록은 최신 주부터이고 읽지 않은 리포트만 새 리포트다`() =
        runTest {
            api.pages["start"] =
                page(
                    listOf(
                        view(WEEK_2, readAt = Instant.parse("2026-10-20T00:00:00Z")),
                        view(WEEK_3),
                        view(WEEK_1),
                    ),
                    next = "c1",
                )

            repository.syncChanges()

            assertEquals(
                listOf(
                    WeeklyReportListItem(WEEK_3, 3, 12_400.0, isNew = true),
                    WeeklyReportListItem(WEEK_2, 3, 12_400.0, isNew = false),
                    WeeklyReportListItem(WEEK_1, 3, 12_400.0, isNew = true),
                ),
                repository.observeList().first(),
            )
        }

    @Test
    fun `상세는 서버 값을 도메인으로 옮기고 GENERATED가 아니면 AI 글을 숨긴다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1, aiStatus = "REJECTED")), next = "c1")

            repository.syncChanges()

            val report = repository.observe(WEEK_1).first()!!
            assertEquals(WeeklyAi.Hidden, report.ai)
            assertEquals(3, report.summary.runCount)
            assertEquals(1, report.summary.goal.completed)
            assertNull(report.summary.previous)
            assertEquals(listOf(WeeklyPickRole.ONLY), report.picks.map { it.role })
        }

    @Test
    fun `읽음은 처음 값만 남고 outbox에 한 번만 들어간다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1)), next = "c1")
            repository.syncChanges()
            val first = clock.now()

            repository.markRead(WEEK_1)
            clock.advance(Duration.ofMinutes(5))
            repository.markRead(WEEK_1)

            assertEquals(
                first,
                account.db
                    .weeklyReportDao()
                    .get(WEEK_1)!!
                    .readAt,
            )
            assertEquals(
                false,
                repository
                    .observeList()
                    .first()
                    .single()
                    .isNew,
            )
            val rows = account.db.outboxDao().listBySection(WeeklyReportReadMutation.TYPE)
            assertEquals(1, rows.size)
            assertEquals(WeeklyReportReadMutation.entityId(WEEK_1).toString(), rows.single().entityId)
            assertTrue(rows.single().payload.contains(WEEK_1.toString()))
        }

    @Test
    fun `서버가 아직 읽음을 모르는 응답이 와도 로컬 읽음 시각을 지킨다`() =
        runTest {
            api.pages["start"] = page(listOf(view(WEEK_1, revision = 1)), next = "c1")
            repository.syncChanges()
            repository.markRead(WEEK_1)
            api.pages["c1"] = page(listOf(view(WEEK_1, revision = 2)), next = "c2")

            repository.syncChanges()

            assertEquals(
                clock.now(),
                account.db
                    .weeklyReportDao()
                    .get(WEEK_1)!!
                    .readAt,
            )
        }

    @Test
    fun `단건 조회가 404면 아무것도 저장하지 않는다`() =
        runTest {
            assertEquals(WeeklyReportRefresh.MISSING, repository.refresh(WEEK_1))
            assertNull(repository.observe(WEEK_1).first())

            api.single[WEEK_1] = view(WEEK_1)
            assertEquals(WeeklyReportRefresh.FOUND, repository.refresh(WEEK_1))
            assertEquals(WEEK_1, repository.observe(WEEK_1).first()!!.weekStart)
        }

    @Test
    fun `404가 아닌 4xx는 없음이 아니라 다시 시도할 수 있는 실패다`() =
        runTest {
            api.missingStatus = 400
            assertEquals(WeeklyReportRefresh.FAILED, repository.refresh(WEEK_1))
        }

    @Test
    fun `FAILED TIMED_OUT REJECTED는 모두 AI 글을 숨기고 늦은 러닝 여부를 옮긴다`() =
        runTest {
            val statuses = listOf("FAILED", "TIMED_OUT", "REJECTED")
            val weeks = listOf(WEEK_1, WEEK_2, WEEK_3)
            api.pages["start"] =
                page(statuses.mapIndexed { index, status -> view(weeks[index], aiStatus = status, hasLaterRuns = true) }, next = "c1")

            repository.syncChanges()

            weeks.forEach { week ->
                val report = repository.observe(week).first()!!
                assertEquals(WeeklyAi.Hidden, report.ai)
                assertTrue(report.hasLaterRuns)
                assertEquals(Instant.parse("2026-10-25T18:05:00Z"), report.aggregatedAt)
            }
        }

    private suspend fun cursor(): String? =
        account.db
            .syncCursorDao()
            .get(account.userId.toString(), "weekly-reports")
            ?.cursor

    private fun page(
        items: List<WeeklyReportViewDto>,
        next: String,
        hasMore: Boolean = false,
    ) = WeeklyReportPageDto(items, next, hasMore)

    private fun view(
        weekStart: LocalDate,
        revision: Long = 1,
        aiStatus: String = "GENERATED",
        readAt: Instant? = null,
        hasLaterRuns: Boolean = false,
    ) = WeeklyReportViewDto(
        weekStart = weekStart,
        summary = WeeklySummaryDto(3, 12_400.0, 4_680_000, WeeklyGoalDto("NOT_ACHIEVED", 1, 3), null),
        picks =
            listOf(
                WeeklyPickDto(
                    "ONLY",
                    UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"),
                    weekStart.plusDays(2),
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
        hasLaterRuns = hasLaterRuns,
        readAt = readAt,
        revision = revision,
        updatedAt = Instant.parse("2026-10-25T18:06:00Z"),
    )

    private class StubWeeklyReportApi : WeeklyReportApi {
        val pages = mutableMapOf<String, WeeklyReportPageDto>()
        val single = mutableMapOf<LocalDate, WeeklyReportViewDto>()
        val cursors = mutableListOf<String?>()

        /** 없을 때 돌려줄 상태 코드. 기본은 서버의 404 WEEKLY_REPORT_NOT_FOUND다. */
        var missingStatus = 404

        override suspend fun listWeeklyReportChanges(
            cursor: String?,
            limit: Int,
        ): Response<WeeklyReportPageDto> {
            cursors += cursor
            return Response.success(pages.getValue(cursor ?: "start"))
        }

        override suspend fun getWeeklyReport(weekStart: LocalDate): Response<WeeklyReportViewDto> =
            single[weekStart]?.let { Response.success(it) } ?: Response.error(
                missingStatus,
                """{"error":{"code":"${if (missingStatus == 404) "WEEKLY_REPORT_NOT_FOUND" else "BAD_REQUEST"}","message":"없어요","traceId":"t"}}"""
                    .toResponseBody("application/json".toMediaType()),
            )

        override suspend fun putWeeklyReportRead(
            weekStart: LocalDate,
            body: WeeklyReportReadPutDto,
        ): Response<WeeklyReportViewDto> = error("outbox 전송은 이 테스트에서 하지 않는다")
    }

    private class StubSyncCoordinator : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }

    private companion object {
        val WEEK_1: LocalDate = LocalDate.parse("2026-10-05")
        val WEEK_2: LocalDate = LocalDate.parse("2026-10-12")
        val WEEK_3: LocalDate = LocalDate.parse("2026-10-19")
    }
}
