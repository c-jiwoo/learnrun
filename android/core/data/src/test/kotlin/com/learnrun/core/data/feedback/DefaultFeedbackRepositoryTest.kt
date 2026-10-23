package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T022: Room 결과를 FeedbackView로 바꾸고, 재열람은 요청을 만들지 않으며, 증분 조회 cursor를 저장한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DefaultFeedbackRepositoryTest {
    private lateinit var account: TestAccount
    private val api = StubFeedbackApi()
    private val sync = StubSyncCoordinator()
    private val clock = FixedClock(Instant.parse("2026-10-22T06:30:00Z"), ZoneId.of("Asia/Seoul"))
    private val runId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private lateinit var repository: DefaultFeedbackRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        insertRun(runId.toString())
        repository =
            DefaultFeedbackRepository(
                databases = account.databases,
                api = api,
                syncCoordinator = sync,
                clock = clock,
                scope = CoroutineScope(UnconfinedTestDispatcher()),
            )
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `행이 없으면 Waiting이고 관찰만으로는 요청을 만들지 않는다`() =
        runTest {
            assertEquals(FeedbackView.Waiting, repository.observe(runId).first())
            assertEquals(0, api.ensureCalls)
            assertEquals(0, api.getCalls)
        }

    @Test
    fun `보강 요청으로 받은 GENERATED는 Ready로 보인다`() =
        runTest {
            api.ensureResponse = view("GENERATED", listOf("오늘 목표 페이스 안에서 82% 달렸어요."))

            assertTrue(repository.request(runId) is DomainResult.Success)

            val ready = repository.observe(runId).first() as FeedbackView.Ready
            assertEquals(listOf("오늘 목표 페이스 안에서 82% 달렸어요."), ready.sentences)
            assertEquals(false, ready.helpful)
            assertEquals(null, ready.shownOnResultAt)
            assertEquals(1, api.ensureCalls)
        }

    @Test
    fun `서버 상태를 화면 상태로 바꾼다`() =
        runTest {
            val store = account.db.feedbackDao()
            store.upsertResult(entity(FeedbackStatusCode.NO_CONSENT))
            assertEquals(FeedbackView.ConsentOff, repository.observe(runId).first())
            store.upsertResult(entity(FeedbackStatusCode.TIMED_OUT))
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.TIMED_OUT), repository.observe(runId).first())
            store.upsertResult(entity(FeedbackStatusCode.REQUESTING))
            assertEquals(FeedbackView.Waiting, repository.observe(runId).first())
        }

    @Test
    fun `결과 화면 진입 시각은 처음 값을 돌려주고 문장 노출과 도움이 됐어요가 Ready에 반영된다`() =
        runTest {
            account.db.feedbackDao().upsertResult(entity(FeedbackStatusCode.GENERATED, listOf("잘 달렸어요.")))
            val first = clock.now()

            assertEquals(first, repository.markResultOpened(runId, first))
            assertEquals(first, repository.markResultOpened(runId, first.plusSeconds(30)))
            repository.markShownOnResult(runId, first.plusSeconds(2))
            repository.markHelpful(runId, first.plusSeconds(5))

            val ready = repository.observe(runId).first() as FeedbackView.Ready
            assertEquals(first.plusSeconds(2), ready.shownOnResultAt)
            assertEquals(true, ready.helpful)
        }

    @Test
    fun `증분 조회는 받은 결과를 저장하고 다음에는 저장한 cursor로 이어 받는다`() =
        runTest {
            api.pages.add(FeedbackPageDto(items = listOf(view("GENERATED", listOf("잘 달렸어요."))), nextCursor = "c-1", hasMore = false))
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-1", hasMore = false))

            assertTrue(repository.syncChanges() is DomainResult.Success)
            assertTrue(repository.syncChanges() is DomainResult.Success)

            assertEquals(listOf(null, "c-1"), api.cursors)
            assertTrue(repository.observe(runId).first() is FeedbackView.Ready)
        }

    @Test
    fun `run 행이 없어 저장하지 못한 결과가 있으면 cursor를 올리지 않고 run이 생긴 뒤 다시 받아 저장한다`() =
        runTest {
            val laterRun = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000099"))
            val orphan = view("GENERATED", listOf("다른 기기 run")).copy(runId = UUID.fromString(laterRun.toString()))
            api.pages.add(
                FeedbackPageDto(items = listOf(view("GENERATED", listOf("잘 달렸어요.")), orphan), nextCursor = "c-1", hasMore = true),
            )
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-2", hasMore = false))

            assertTrue(repository.syncChanges() is DomainResult.Success)
            // 뒤 페이지는 계속 받지만 cursor는 건너뛴 결과가 있던 페이지에 머문다.
            assertEquals(listOf(null, "c-1"), api.cursors)
            assertTrue(repository.observe(runId).first() is FeedbackView.Ready)
            assertEquals(FeedbackView.Waiting, repository.observe(laterRun).first())

            insertRun(laterRun.toString())
            api.pages.add(FeedbackPageDto(items = listOf(orphan), nextCursor = "c-2", hasMore = false))
            assertTrue(repository.syncChanges() is DomainResult.Success)

            assertEquals(listOf(null, "c-1", null), api.cursors)
            assertEquals(listOf("다른 기기 run"), (repository.observe(laterRun).first() as FeedbackView.Ready).sentences)
        }

    @Test
    fun `run의 보낼 영역이 모두 서버에 반영돼야 polling 조건이 참이 된다`() =
        runTest {
            val dao = account.db.feedbackDao()
            assertEquals(false, dao.observeRunSynced(runId.toString()).first())

            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET sync_state = 'SYNCED' WHERE id = '$runId'")

            assertEquals(true, dao.observeRunSynced(runId.toString()).first())
        }

    @Test
    fun `동기화가 새로 성공하면 증분 조회를 이어서 부른다`() =
        runTest {
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-1", hasMore = false))

            sync.status.value = sync.status.value.copy(phase = SyncPhase.IDLE, lastSucceededAt = clock.now())

            // 증분 조회는 Room 작업을 거쳐 다른 스레드에서 끝난다.
            withContext(Dispatchers.Default) { withTimeout(2_000) { while (api.cursors.isEmpty()) delay(10) } }
            assertEquals(listOf<String?>(null), api.cursors)
        }

    private fun view(
        status: String,
        sentences: List<String> = emptyList(),
    ) = FeedbackViewDto(
        runId = UUID.fromString(runId.toString()),
        status = status,
        sentences = sentences,
        displayOnResult = status == "GENERATED",
        requestedAt = clock.now(),
        generatedAt = if (status == "GENERATED") clock.now().plusSeconds(2) else null,
        revision = 1,
        updatedAt = clock.now().plusSeconds(2),
    )

    private fun entity(
        status: FeedbackStatusCode,
        sentences: List<String> = emptyList(),
    ) = FeedbackEntity(
        runId = runId.toString(),
        status = status,
        sentences = sentences,
        displayOnResult = false,
        requestedAt = clock.now(),
        generatedAt = if (status == FeedbackStatusCode.GENERATED) clock.now() else null,
        revision = 1,
        updatedAt = clock.now(),
    )

    // feedback 표는 runs FK라 run 행이 먼저 있어야 한다(FeedbackDaoTest와 같은 최소 열).
    private fun insertRun(id: String) {
        account.db.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, ended_at, elapsed_ms, moving_ms,
                distance_meters, heart_rate_collected, intervals_present, completed, judgement_status, promotion_applied,
                contract_version, start_local_revision, tracking_local_revision, report_local_revision, judgement_local_revision)
            VALUES ('$id', '${account.userId}', 'MAINTENANCE', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'ladder', 5, 'DURATION', 1200000, 'DURATION', 'ladder', 5, 5, 'Asia/Seoul',
                '2026-10-20', '2026-10-19', 65, 'DEFAULT', 1792369200000, 1200000, 1200000,
                3000, 0, 0, 1, 'PENDING', 0, '1.1.0', 1, 1, 0, 0)
            """.trimIndent(),
        )
    }

    private class StubFeedbackApi : FeedbackApi {
        var ensureCalls = 0
        var getCalls = 0
        var ensureResponse: FeedbackViewDto? = null
        val pages = ArrayDeque<FeedbackPageDto>()
        val cursors = mutableListOf<String?>()

        override suspend fun getRunFeedback(runId: UUID): Response<FeedbackViewDto> {
            getCalls++
            return Response.error(404, "{}".toResponseBody())
        }

        override suspend fun ensureRunFeedback(runId: UUID): Response<FeedbackViewDto> {
            ensureCalls++
            return ensureResponse?.let { Response.success(202, it) } ?: Response.error(409, "{}".toResponseBody())
        }

        override suspend fun putFeedbackReaction(
            runId: UUID,
            body: FeedbackReactionPutDto,
        ): Response<FeedbackReactionDto> = Response.error(409, "{}".toResponseBody())

        override suspend fun listFeedbackChanges(
            cursor: String?,
            limit: Int,
        ): Response<FeedbackPageDto> {
            cursors += cursor
            return Response.success(pages.removeFirst())
        }
    }

    private class StubSyncCoordinator : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }
}
