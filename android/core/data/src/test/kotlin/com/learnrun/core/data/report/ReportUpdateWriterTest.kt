package com.learnrun.core.data.report

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxSections
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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

// MR !116 리뷰: report 일부 변경은 같은 계정 DB 한 트랜잭션에서 최신 run을 읽어 change에 넘기고 돌려받은 report를 쓴다.
// 다른 경로가 먼저 바꾼 report 값을 옛 스냅샷으로 되돌리지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportUpdateWriterTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(59)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl
    private lateinit var details: ReportDetailRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        details = ReportDetailRepositoryImpl(account.databases)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun finishedRunWithReport() {
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        assertEquals(DomainResult.Success(Unit), runs.finish(runId, RepositoryFixtures.finished()))
        assertEquals(DomainResult.Success(Unit), runs.supplementReport(runId, RepositoryFixtures.report()))
    }

    private suspend fun stored(): RunRecord = runs.observe(runId).first()!!

    private suspend fun reportOutboxCount(): Int = account.outbox().count { it.section == OutboxSections.REPORT }

    private fun countingWrites(counter: IntArray): RunRepository =
        object : RunRepository by runs {
            override suspend fun supplementReport(
                id: RunId,
                result: ReportResult,
            ): DomainResult<Unit> {
                counter[0]++
                return runs.supplementReport(id, result)
            }
        }

    @Test
    fun `옛 스냅샷이 아니라 트랜잭션 안에서 읽은 최신 run을 넘기고 다른 필드는 그대로 둔다`() =
        runTest {
            finishedRunWithReport()
            val stale = stored()
            // 다른 경로(예: 011 체감 강도 저장)가 report를 먼저 바꿨다.
            val latest = stale.report!!.copy(perceivedExertion = 5, inRangeTimeRatio = 0.55)
            assertEquals(DomainResult.Success(Unit), runs.supplementReport(runId, ReportResult(latest)))
            // 관찰 Flow가 아직 옛 스냅샷을 내보내도 change는 트랜잭션 안에서 읽은 최신 run을 받는다.
            val staleRuns =
                object : RunRepository by runs {
                    override fun observe(id: RunId): Flow<RunRecord?> = flowOf(stale)
                }
            val writer = ReportUpdateWriterImpl(account.databases, staleRuns)
            var received: RunRecord? = null
            var inTransaction = false

            val result =
                writer.update(runId) { run ->
                    received = run
                    inTransaction = account.db.inTransaction()
                    run.report!!.copy(ruleVersion = "009-2")
                }

            assertEquals(DomainResult.Success(Unit), result)
            assertEquals(latest, received!!.report)
            assertTrue(inTransaction)
            assertEquals(latest.copy(ruleVersion = "009-2"), stored().report)
            assertEquals(1, reportOutboxCount())
        }

    @Test
    fun `change가 null을 돌려주면 쓰지 않는다`() =
        runTest {
            finishedRunWithReport()
            val before = stored().report
            val outboxBefore = reportOutboxCount()
            val writes = IntArray(1)
            val writer = ReportUpdateWriterImpl(account.databases, countingWrites(writes))
            var called = false

            val result =
                writer.update(runId) {
                    called = true
                    null
                }

            assertEquals(DomainResult.Success(Unit), result)
            assertTrue(called)
            assertEquals(0, writes[0])
            assertEquals(before, stored().report)
            assertEquals(outboxBefore, reportOutboxCount())
        }

    @Test
    fun `run이 없으면 change를 부르지 않고 쓰지 않는다`() =
        runTest {
            val writes = IntArray(1)
            val writer = ReportUpdateWriterImpl(account.databases, countingWrites(writes))
            var called = false

            // port 계약(ReportUpdateWriter KDoc)대로 run이 없으면 실패가 아니라 Success로 끝난다.
            val result =
                writer.update(runId) {
                    called = true
                    it.report
                }

            assertEquals(DomainResult.Success(Unit), result)
            assertEquals(false, called)
            assertEquals(0, writes[0])
            assertNull(runs.observe(runId).first())
            assertEquals(0, reportOutboxCount())
        }

    @Test
    fun `change 안에서 ReportDetailRepository get을 불러도 같은 트랜잭션에서 읽고 쓴다`() =
        runTest {
            finishedRunWithReport()
            val detail =
                ReportDetail(
                    runId = runId,
                    judgementSkippedReason = null,
                    inRangeMs = 1_320_000,
                    judgedMs = 1_500_000,
                    fastOutMs = 60_000,
                    slowOutMs = 120_000,
                    durationGoalAchieved = true,
                    finalizedAt = Instant.parse("2026-10-20T06:30:05Z"),
                    recommendationClosedAt = null,
                )
            assertEquals(DomainResult.Success(Unit), details.save(detail))
            val writer = ReportUpdateWriterImpl(account.databases, runs)
            var read: DomainResult<ReportDetail?>? = null

            val result =
                writer.update(runId) { run ->
                    read = details.get(runId)
                    val inRange = (read as DomainResult.Success).value!!.inRangeMs!!
                    run.report!!.copy(inRangeTimeRatio = inRange / 1_500_000.0)
                }

            assertEquals(DomainResult.Success(Unit), result)
            assertEquals(DomainResult.Success(detail), read)
            assertEquals(0.88, stored().report!!.inRangeTimeRatio!!, 1e-9)
            assertEquals(detail, (details.get(runId) as DomainResult.Success).value)
        }
}
