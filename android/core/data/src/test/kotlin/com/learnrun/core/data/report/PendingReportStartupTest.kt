package com.learnrun.core.data.report

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// MR !102 리뷰: 종료 처리가 끊긴 기록(report 없는 종료 run)을 앱 시작 때 마무리하고, GAP만 쓰고 멈춘 기록의 고도 출처를 읽는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PendingReportStartupTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(102)
    private val unfinished = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000102"))
    private val finalized = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000102"))
    private val inProgress = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000102"))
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

    private suspend fun finish(id: RunId) {
        runs.start(RepositoryFixtures.maintenanceStart(runId = id))
        assertEquals(DomainResult.Success(Unit), runs.finish(id, RepositoryFixtures.finished()))
    }

    @Test
    fun `계정 DB가 열리면 report가 없는 종료 run만 한 번 마무리한다`() =
        runBlocking {
            finish(unfinished)
            finish(finalized)
            runs.supplementReport(finalized, RepositoryFixtures.report())
            runs.start(RepositoryFixtures.maintenanceStart(runId = inProgress))
            val called = Channel<RunId>(Channel.UNLIMITED)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val startup = PendingReportStartup(account.databases, PendingReportFinalizer { called.send(it) }, scope)
            try {
                startup.install()
                // Room은 자기 executor에서 읽으므로 실제 시간으로 기다린다.
                assertEquals(unfinished, withTimeout(5_000) { called.receive() })
                assertNull(withTimeoutOrNull(300) { called.receive() })
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `GAP 묶음의 고도 출처는 report가 없어도 읽는다`() =
        runTest {
            finish(unfinished)
            val gapSource = StoredGapSourceImpl(account.databases)
            assertEquals(DomainResult.Success(null), gapSource.read(unfinished))

            runs.supplementTracking(unfinished, TrackingSupplement.Gap(listOf(Split(0, 1_000.0, 360_000, 360.0)), GapSource.DEM))

            assertEquals(DomainResult.Success(GapSource.DEM), gapSource.read(unfinished))
        }
}
