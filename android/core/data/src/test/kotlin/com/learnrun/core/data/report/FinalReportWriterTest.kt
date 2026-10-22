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
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T041 저장 단계: report 영역·outbox와 run_report_details를 같은 계정 DB 한 트랜잭션에 쓴다(contracts/result-values.md 5단계).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FinalReportWriterTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(41)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl
    private lateinit var details: ReportDetailRepositoryImpl

    private fun detail(id: Id = runId) =
        ReportDetail(
            runId = id,
            judgementSkippedReason = JudgementSkippedReason.NO_VALID_TIME,
            inRangeMs = 1_000,
            judgedMs = 2_000,
            fastOutMs = 500,
            slowOutMs = 500,
            durationGoalAchieved = null,
            finalizedAt = Instant.parse("2026-10-20T06:30:05Z"),
            recommendationClosedAt = null,
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        details = ReportDetailRepositoryImpl(account.databases)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun finishedRun() {
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        assertEquals(DomainResult.Success(Unit), runs.finish(runId, RepositoryFixtures.finished()))
    }

    private suspend fun reportOutboxCount(): Int = account.outbox().count { it.section == OutboxSections.REPORT }

    @Test
    fun `report 영역·outbox와 보조값을 같이 쓴다`() =
        runTest {
            finishedRun()
            val writer = FinalReportWriterImpl(account.databases, runs, details)

            assertEquals(DomainResult.Success(Unit), writer.write(runId, RepositoryFixtures.report(), detail()))

            val stored = runs.observe(runId).first()!!
            assertEquals(0.8, stored.report!!.inRangeTimeRatio)
            assertEquals(DomainResult.Success(detail()), details.get(runId))
            assertEquals(1, reportOutboxCount())
        }

    @Test
    fun `보조값 저장이 실패하면 report 영역과 outbox도 되돌린다`() =
        runTest {
            finishedRun()
            val failing =
                object : ReportDetailRepository by details {
                    override suspend fun save(detail: ReportDetail): DomainResult<Unit> {
                        // 실제 저장소로 쓴 뒤 실패를 돌려줘 이미 쓴 행도 함께 되돌리는지 본다.
                        details.save(detail)
                        return DomainResult.Failure(DomainError.Unavailable())
                    }
                }
            val writer = FinalReportWriterImpl(account.databases, runs, failing)

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), writer.write(runId, RepositoryFixtures.report(), detail()))

            assertNull(runs.observe(runId).first()!!.report)
            assertEquals(DomainResult.Success(null), details.get(runId))
            assertEquals(0, reportOutboxCount())
        }

    @Test
    fun `report 저장이 거절되면 보조값도 쓰지 않는다`() =
        runTest {
            // 진행 중 run은 report를 쓸 수 없다.
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            val writer = FinalReportWriterImpl(account.databases, runs, details)

            val result = writer.write(runId, RepositoryFixtures.report(), detail())

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")), result)
            assertEquals(DomainResult.Success(null), details.get(runId))
        }

    @Test
    fun `다른 run의 보조값은 받지 않는다`() =
        runTest {
            finishedRun()
            val writer = FinalReportWriterImpl(account.databases, runs, details)
            val other = Id(java.util.UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000041"))

            val result = writer.write(runId, RepositoryFixtures.report(), detail(other))

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.MISMATCH, "detail.runId")), result)
            val stored = runs.observe(runId).first()
            assertNotNull(stored)
            assertNull(stored!!.report)
            assertTrue(account.outbox().none { it.section == OutboxSections.REPORT })
        }
}
