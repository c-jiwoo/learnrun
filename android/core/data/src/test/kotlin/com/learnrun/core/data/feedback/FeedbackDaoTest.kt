package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T015: 010 feedback_results·feedback_reactions. 결과는 서버 값으로 덮어쓰고, 반응 시각은 처음 값만 남는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackDaoTest {
    private lateinit var account: TestAccount
    private lateinit var dao: FeedbackDao
    private val runId = "bbbbbbbb-bbbb-4bbb-8bbb-000000000001"
    private val openedAt = Instant.parse("2026-10-22T06:30:00Z")

    @Before
    fun setUp() {
        account = TestAccount.open()
        dao = account.db.feedbackDao()
        insertRun(runId)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `결과는 서버 값으로 덮어쓰고 문장 목록을 그대로 읽는다`() =
        runTest {
            dao.upsertResult(result(FeedbackStatusCode.PENDING, emptyList()))
            dao.upsertResult(result(FeedbackStatusCode.GENERATED, listOf("오늘 목표 페이스 안에서 92% 달렸어요.", "후반에도 잘 버텼어요.")))

            val stored = dao.observeResult(runId).first()

            assertEquals(FeedbackStatusCode.GENERATED, stored?.status)
            assertEquals(listOf("오늘 목표 페이스 안에서 92% 달렸어요.", "후반에도 잘 버텼어요."), stored?.sentences)
        }

    @Test
    fun `반응 시각은 처음 값만 남고 도움이 됐어요는 문장을 본 뒤에만 남는다`() =
        runTest {
            assertEquals(1L, dao.insertReactionIfAbsent(FeedbackReactionEntity(runId, openedAt, null, null)))
            assertEquals(-1L, dao.insertReactionIfAbsent(FeedbackReactionEntity(runId, openedAt.plusSeconds(30), null, null)))

            assertEquals(0, dao.markHelpful(runId, openedAt.plusSeconds(4)))
            assertEquals(1, dao.markShownOnResult(runId, openedAt.plusSeconds(3)))
            assertEquals(0, dao.markShownOnResult(runId, openedAt.plusSeconds(5)))
            assertEquals(1, dao.markHelpful(runId, openedAt.plusSeconds(6)))
            assertEquals(0, dao.markHelpful(runId, openedAt.plusSeconds(9)))

            val reaction = dao.getReaction(runId)
            assertEquals(openedAt, reaction?.resultOpenedAt)
            assertEquals(openedAt.plusSeconds(3), reaction?.shownOnResultAt)
            assertEquals(openedAt.plusSeconds(6), reaction?.helpfulAt)
        }

    @Test
    fun `run 행을 지우면 결과와 반응도 지워진다`() =
        runTest {
            dao.upsertResult(result(FeedbackStatusCode.GENERATED, listOf("잘 달렸어요.")))
            dao.insertReactionIfAbsent(FeedbackReactionEntity(runId, openedAt, null, null))

            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM runs WHERE id = '$runId'")

            assertNull(dao.getResult(runId))
            assertNull(dao.getReaction(runId))
        }

    private fun result(
        status: FeedbackStatusCode,
        sentences: List<String>,
    ) = FeedbackEntity(
        runId = runId,
        status = status,
        sentences = sentences,
        displayOnResult = status == FeedbackStatusCode.GENERATED,
        requestedAt = openedAt,
        generatedAt = if (status == FeedbackStatusCode.GENERATED) openedAt.plusSeconds(2) else null,
        revision = 1,
        updatedAt = openedAt.plusSeconds(2),
    )

    // feedback 표는 runs FK라 run 행이 먼저 있어야 한다. 이 표만 보는 테스트라 run 행은 최소 열만 넣는다(009 ReportDetailRepositoryTest와 같은 방식).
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
}
