package com.learnrun.core.data.watch

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.util.UUID

/** 앱 배선(WatchModule)과 같게 [UserDatabaseProvider]를 넘긴 importer가 계정 DB 기준으로 워치 기록을 받는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchRecordAccountTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000406"))
    private val other = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000407"))
    private val startedAt = WatchScenarios.STARTED_AT
    private val clock = FixedClock(startedAt.plusSeconds(3_600), ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(owner, clock, SeededIdGenerator(406))

    // 구버전 기록은 기기에 남은 계정 DB 파일 수로 판단하므로 파일 DB를 쓴다.
    private val databases =
        UserDatabaseProvider(context) { ctx, name ->
            Room.databaseBuilder(ctx, LearnRunDatabase::class.java, name).allowMainThreadQueries().build()
        }

    @After
    fun tearDown() =
        runTest {
            databases.lock()
            listOf(owner, other).forEach { context.deleteDatabase(UserDatabaseProvider.fileName(it)) }
        }

    private fun importer(repository: RunRepository = runs) =
        WatchRecordImporter(repository, accountId = databases::currentUserId, databases = databases)

    private fun record(ownerId: Id?): WatchRunRecord {
        val prep = WatchScenarios.watchPrep()
        val tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(600),
                elapsedMs = 600_000,
                movingMs = 600_000,
                distanceMeters = 2_000.0,
                trackingEndReason = TrackingEndReason.USER,
                trackingRuleVersion = "tracking-1",
            )
        return WatchRunRecord(
            WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30), ownerId = ownerId),
            startedAt,
            tracking,
        )
    }

    private fun saved() = DomainResult.Success(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED))

    @Test
    fun `열린 계정과 같은 소유자의 기록은 저장한다`() =
        runTest {
            databases.open(owner)

            assertEquals(saved(), importer().import(record(owner)))
            assertTrue(runs.observe(WatchScenarios.RUN_ID).first() != null)
        }

    @Test
    fun `계정 DB가 닫혀 있거나 다른 계정이 열려 있으면 저장하지 않는다`() =
        runTest {
            val importer = importer()
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), importer.import(record(owner)))

            databases.open(other)
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), importer.import(record(owner)))
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), importer.import(record(null)))
            assertNull(runs.observe(WatchScenarios.RUN_ID).first())
        }

    @Test
    fun `기기 계정이 하나뿐이면 소유자 없는 구버전 기록을 그 계정에 저장한다`() =
        runTest {
            databases.openNow(owner)

            assertEquals(setOf(owner), databases.storedAccounts())
            assertEquals(saved(), importer().import(record(null)))
            assertTrue(runs.observe(WatchScenarios.RUN_ID).first() != null)
        }

    @Test
    fun `기기 계정이 여럿이면 소유자 없는 구버전 기록을 저장하지 않는다`() =
        runTest {
            databases.openNow(other)
            databases.openNow(owner)

            assertEquals(setOf(owner, other), databases.storedAccounts())
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), importer().import(record(null)))
            assertNull(runs.observe(WatchScenarios.RUN_ID).first())
            // 소유자가 적힌 기록은 계정이 여럿이어도 그대로 받는다.
            assertEquals(saved(), importer().import(record(owner)))
        }

    @Test
    fun `저장하는 동안에는 계정 DB를 바꾸지 못한다`() =
        runTest {
            databases.open(owner)
            val gate = CompletableDeferred<Unit>()
            val slow =
                object : RunRepository by runs {
                    override suspend fun start(request: StartRequest): DomainResult<RunId> {
                        gate.await()
                        return runs.start(request)
                    }
                }
            val importing = async { importer(slow).import(record(owner)) }
            runCurrent()

            val switching = async { databases.open(other) }
            runCurrent()
            assertFalse(switching.isCompleted)
            assertEquals(owner, databases.currentUserId())

            gate.complete(Unit)
            assertEquals(saved(), importing.await())
            switching.await()
            assertEquals(other, databases.currentUserId())
        }

    @Test
    fun `저장하지 못한 기록에는 ACK를 보내지 않는다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 8)
            val sent = mutableListOf<WatchMessage>()
            importer().install(
                inbox =
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = inbox
                    },
                outbox = { message ->
                    sent += message
                    DomainResult.Success(Unit)
                },
                scope = backgroundScope,
            )
            runCurrent()

            // 닫힘 → 다른 계정 → 소유자 없음 순서로 받아도 ACK가 나가지 않아 워치가 원본을 지우지 않는다.
            inbox.tryEmit(record(owner))
            runCurrent()
            databases.open(other)
            inbox.tryEmit(record(owner))
            inbox.tryEmit(record(null))
            runCurrent()
            assertTrue(sent.isEmpty())

            // DB가 다시 열린 뒤 워치가 재전송하면 저장하고 ACK한다.
            databases.open(owner)
            inbox.tryEmit(record(owner))
            runCurrent()
            assertEquals(listOf<WatchMessage>(saved().value), sent)
        }
}
