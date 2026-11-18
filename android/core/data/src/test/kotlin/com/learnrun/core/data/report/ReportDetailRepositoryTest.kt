package com.learnrun.core.data.report

import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.ReportDetail
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.time.Instant
import java.util.UUID

// T013: 009 기기 보조값 run_report_details. 서버 동기화가 없어 outbox를 만들지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportDetailRepositoryTest {
    private lateinit var account: TestAccount
    private lateinit var repository: ReportDetailRepositoryImpl
    private val runId = RUN_ID
    private val finalizedAt = Instant.parse("2026-10-20T06:30:05Z")

    private val detail =
        ReportDetail(
            runId = runId,
            judgementSkippedReason = null,
            inRangeMs = 1_320_000,
            judgedMs = 1_500_000,
            fastOutMs = 60_000,
            slowOutMs = 120_000,
            durationGoalAchieved = true,
            finalizedAt = finalizedAt,
            recommendationClosedAt = null,
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = ReportDetailRepositoryImpl(account.databases)
        insertRun(runId)
    }

    @After
    fun tearDown() = account.close()

    // run_report_details는 runs FK라 run 행이 먼저 있어야 한다. 이 표만 보는 테스트라 run 행은 최소 열만 넣는다.
    private fun insertRun(id: Id) {
        account.db.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, ended_at, elapsed_ms, moving_ms,
                distance_meters, heart_rate_collected, completed, judgement_status, promotion_applied,
                contract_version, start_local_revision, tracking_local_revision, report_local_revision, judgement_local_revision)
            VALUES ('$id', '${account.userId}', 'MAINTENANCE', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'ladder', 5, 'DURATION', 1200000, 'DURATION', 'ladder', 5, 5, 'Asia/Seoul',
                '2026-10-20', '2026-10-19', 65, 'DEFAULT', 1792369200000, 1200000, 1200000,
                3200, 0, 1, 'NOT_APPLICABLE', 0, '1.1.0', 1, 2, 0, 1)
            """.trimIndent(),
        )
    }

    @Test
    fun `수준 안내 근거 종류와 값을 Room version 24 기존 열로 왕복한다`() =
        runTest {
            for (kind in com.learnrun.core.domain.report.LevelBasisKind.entries) {
                val row =
                    detail.copy(
                        levelBasis =
                            com.learnrun.core.domain.report
                                .LevelBasis(kind, 4700.0),
                    )
                assertEquals(DomainResult.Success(Unit), repository.save(row))
                assertEquals(DomainResult.Success(row), repository.get(runId))
            }
        }

    @Test
    fun `저장한 보조값을 그대로 읽고 관찰한다`() =
        runTest {
            assertEquals(DomainResult.Success(Unit), repository.save(detail))

            assertEquals(DomainResult.Success(detail), repository.get(runId))
            assertEquals(detail, repository.observe(runId).first())
        }

    @Test
    fun `같은 run을 다시 저장하면 한 행을 바꾼다`() =
        runTest {
            repository.save(detail)
            val skipped =
                detail.copy(
                    judgementSkippedReason = JudgementSkippedReason.TOO_SHORT,
                    inRangeMs = null,
                    judgedMs = null,
                    fastOutMs = null,
                    slowOutMs = null,
                    durationGoalAchieved = null,
                )

            repository.save(skipped)

            assertEquals(DomainResult.Success(skipped), repository.get(runId))
        }

    @Test
    fun `행이 없으면 null이다`() =
        runTest {
            assertEquals(DomainResult.Success(null), repository.get(OTHER_RUN_ID))
            assertNull(repository.observe(OTHER_RUN_ID).first())
        }

    @Test
    fun `run 행이 없으면 저장하지 않는다`() =
        runTest {
            val result = repository.save(detail.copy(runId = OTHER_RUN_ID))

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "runId")), result)
        }

    @Test
    fun `추천 확정 시각은 처음 값만 남긴다`() =
        runTest {
            repository.save(detail)
            val first = finalizedAt.plusSeconds(60)

            assertEquals(DomainResult.Success(Unit), repository.closeRecommendation(runId, first))
            assertEquals(DomainResult.Success(Unit), repository.closeRecommendation(runId, first.plusSeconds(60)))

            val stored = (repository.get(runId) as DomainResult.Success).value!!
            assertEquals(first, stored.recommendationClosedAt)
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "runId")),
                repository.closeRecommendation(OTHER_RUN_ID, first),
            )
        }

    @Test
    fun `run을 지우면 보조값도 지워지고 outbox는 만들지 않는다`() =
        runTest {
            repository.save(detail)
            assertTrue(account.outbox().isEmpty())

            runBlocking {
                account.db.openHelper.writableDatabase
                    .execSQL("DELETE FROM runs WHERE id = '$runId'")
            }

            assertEquals(DomainResult.Success(null), repository.get(runId))
        }

    @Test
    fun `계정 DB가 잠겨 있으면 Unauthenticated다`() =
        runTest {
            account.close()

            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.get(runId))
        }

    private companion object {
        val RUN_ID = RepositoryFixtures.WATCH_RUN_ID
        val OTHER_RUN_ID = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000009"))
    }
}
