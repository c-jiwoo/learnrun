package com.learnrun.core.data.report

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxSections
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// MR !111 리뷰: 체감 강도 저장은 같은 계정 DB 한 트랜잭션에서 최신 report를 읽고 perceivedExertion만 바꿔 쓴다.
// 다른 경로가 먼저 바꾼 report 값을 옛 스냅샷으로 되돌리지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerceivedExertionWriterTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(52)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
    }

    @After
    fun tearDown() = account.close()

    private suspend fun finishedRun() {
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        assertEquals(DomainResult.Success(Unit), runs.finish(runId, RepositoryFixtures.finished()))
    }

    private suspend fun stored(): RunRecord = runs.observe(runId).first()!!

    private suspend fun reportOutboxCount(): Int = account.outbox().count { it.section == OutboxSections.REPORT }

    @Test
    fun `다른 경로가 바꾼 report 값은 그대로 두고 체감 강도만 바꾼다`() =
        runTest {
            finishedRun()
            // 아직 체감 강도를 고르지 않은 report다.
            val first = RepositoryFixtures.report().report.copy(perceivedExertion = null)
            assertEquals(DomainResult.Success(Unit), runs.supplementReport(runId, ReportResult(first)))
            val stale = stored()
            // 다른 경로(예: U3 추천 재계산)가 report를 먼저 바꿨다.
            val changed = first.copy(inRangeTimeRatio = 0.55, passed = false, ruleVersion = "009-2")
            assertEquals(DomainResult.Success(Unit), runs.supplementReport(runId, ReportResult(changed)))
            // 관찰 Flow가 아직 옛 스냅샷을 내보내도 쓰기는 트랜잭션 안에서 읽은 최신 값을 기준으로 한다.
            val staleRuns =
                object : RunRepository by runs {
                    override fun observe(id: RunId): Flow<RunRecord?> = flowOf(stale)
                }
            val writer = PerceivedExertionWriterImpl(account.databases, staleRuns)

            assertEquals(DomainResult.Success(Unit), writer.update(runId, 5))

            assertEquals(changed.copy(perceivedExertion = 5), stored().report)
            assertEquals(1, reportOutboxCount())
        }

    @Test
    fun `같은 값이면 쓰지 않고 다른 값으로 바꾸려 하면 거절한다`() =
        runTest {
            finishedRun()
            runs.supplementReport(runId, RepositoryFixtures.report())
            var writes = 0
            val counting =
                object : RunRepository by runs {
                    override suspend fun supplementReport(
                        id: RunId,
                        result: ReportResult,
                    ): DomainResult<Unit> {
                        writes++
                        return runs.supplementReport(id, result)
                    }
                }
            val writer = PerceivedExertionWriterImpl(account.databases, counting)

            // fixture report의 체감 강도는 3이다.
            assertEquals(DomainResult.Success(Unit), writer.update(runId, 3))
            assertEquals(0, writes)

            // 한 번 고른 체감 강도는 바꿀 수 없다(009 FR-014, 2026-11-16).
            assertEquals(
                DomainResult.Failure(DomainError.Conflict(PerceivedExertionRule.ALREADY_CHOSEN)),
                writer.update(runId, 4),
            )
            assertEquals(0, writes)
            assertEquals(3, stored().report!!.perceivedExertion)
            assertEquals(1, reportOutboxCount())
        }

    @Test
    fun `종료 처리가 report를 쓰기 전이면 저장하지 않는다`() =
        runTest {
            finishedRun()
            val writer = PerceivedExertionWriterImpl(account.databases, runs)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "report")),
                writer.update(runId, 4),
            )
            assertNull(stored().report)
            assertEquals(0, reportOutboxCount())
        }

    @Test
    fun `기록이 없으면 저장하지 않는다`() =
        runTest {
            val writer = PerceivedExertionWriterImpl(account.databases, runs)

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(PerceivedExertionRule.RUN_NOT_FOUND)),
                writer.update(runId, 4),
            )
        }

    @Test
    fun `범위 밖 값은 저장하지 않는다`() =
        runTest {
            finishedRun()
            runs.supplementReport(runId, RepositoryFixtures.report())
            val writer = PerceivedExertionWriterImpl(account.databases, runs)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "perceivedExertion")),
                writer.update(runId, 6),
            )
            assertEquals(3, stored().report!!.perceivedExertion)
        }
}
