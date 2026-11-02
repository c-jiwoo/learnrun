package com.learnrun.core.data.repository

import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunKey
import com.learnrun.core.domain.port.RunQuery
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

// T043. Robolectric 4.17은 SDK 37을 지원하지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunRepositoryImplTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(43)
    private lateinit var account: TestAccount
    private lateinit var repository: RunRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        // run id만 [ids]로 만들게 mutation id 생성기는 따로 둔다.
        val outbox = OutboxWriter(SeededIdGenerator(1))
        repository = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `start는 새 UUID와 시작 조건을 저장하고 같은 트랜잭션에 start outbox를 만든다`() =
        runTest {
            val expectedId = SeededIdGenerator(43).newId()

            val result = repository.start(RepositoryFixtures.maintenanceStart(runId = null, snapshotRunId = expectedId))

            val runId = result.getOrNull()
            assertEquals(expectedId, runId)
            val stored = repository.observe(runId!!).first()!!
            assertEquals(runId, stored.start.runId)
            assertEquals(RunFixtures.START, stored.startedAt)
            assertEquals(2, stored.checkIn!!.fatigue)
            assertNull(stored.endedAt)
            assertEquals(SyncState.PENDING, stored.syncState)
            val outbox = account.outbox()
            assertEquals(1, outbox.size)
            assertEquals(OutboxKind.RUN, outbox.single().kind)
            assertEquals("start", outbox.single().section)
            assertEquals(runId.toString(), outbox.single().entityId)
            assertEquals(1L, outbox.single().localRevision)
        }

    @Test
    fun `start의 outbox 추가가 실패하면 run도 저장하지 않는다`() =
        runTest {
            account.failOn("outbox")

            val result = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID))

            assertTrue(result is DomainResult.Failure)
            assertNull(repository.observe(RepositoryFixtures.WATCH_RUN_ID).first())
        }

    @Test
    fun `watch가 넘긴 runId는 새로 만들지 않고 그대로 쓴다`() =
        runTest {
            val result = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID))

            assertEquals(RepositoryFixtures.WATCH_RUN_ID, result.getOrNull())
            assertNotNull(repository.observe(RepositoryFixtures.WATCH_RUN_ID).first())
            // id 생성기를 쓰지 않았으므로 첫 id가 그대로 남아 있다.
            assertEquals(SeededIdGenerator(43).newId(), ids.newId())
        }

    @Test
    fun `열쇠 페이지는 기록 페이지와 같은 순서로 id와 시작 시각만 읽고 다음 페이지로 넘어간다`() =
        runTest {
            // 같은 시작 시각 두 건은 id 내림차순으로 이어진다.
            val starts = listOf(RunFixtures.START, RunFixtures.START.plusSeconds(600), RunFixtures.START.plusSeconds(600))
            starts.forEach { startedAt ->
                val runId = ids.newId()
                repository.start(RepositoryFixtures.maintenanceStart(runId = runId, startedAt = startedAt))
            }
            val first = RunQuery(limit = 2)

            val keys = repository.observePageKeys(first).first()

            assertEquals(repository.observePage(first).first().map { RunKey(it.id, it.startedAt) }, keys)
            val next = first.copy(beforeStartedAt = keys.last().startedAt, beforeId = keys.last().id)
            assertEquals(
                repository.observePage(next).first().map { RunKey(it.id, it.startedAt) },
                repository.observePageKeys(next).first(),
            )
            assertEquals(1, repository.observePageKeys(next).first().size)
        }

    @Test
    fun `이미 저장한 시작 snapshot은 다시 저장하지 않는다`() =
        runTest {
            val request = RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)
            repository.start(request)

            val again = repository.start(request.copy(autoPause = false, startedAt = RunFixtures.START.plusSeconds(5)))

            assertEquals(DomainResult.Failure(DomainError.Conflict(RunRepositoryImpl.START_ALREADY_SAVED)), again)
            assertEquals(RunFixtures.START, repository.observe(RepositoryFixtures.WATCH_RUN_ID).first()!!.startedAt)
            assertEquals(1, account.outbox().size)
        }

    @Test
    fun `시작 snapshot이 없으면 REQUIRED로 거절한다`() =
        runTest {
            val result = repository.start(RepositoryFixtures.maintenanceStart(runId = null, withSnapshot = false))

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "startSnapshot")), result)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `종료 snapshot에 피로 신호가 없어도 008이 저장한 신호를 보존한다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!
            val signal = fatigueSignal()
            assertEquals(DomainResult.Success(Unit), repository.appendFatigueSignals(runId, listOf(signal)))
            val result = RepositoryFixtures.finished()
            assertTrue(result.tracking.fatigueSignals.isEmpty())
            assertEquals(DomainResult.Success(Unit), repository.finish(runId, result))
            val saved = repository.observe(runId).first()!!.tracking
            assertEquals(listOf(signal), saved.fatigueSignals)
            assertEquals(result.tracking.distanceMeters, saved.distanceMeters, 0.0)
            assertEquals(result.tracking.movingMs, saved.movingMs)
            assertEquals(result.tracking.endedAt, saved.endedAt)
        }

    @Test
    fun `종료 snapshot의 오래된 동일 id보다 저장된 발화 종료 상태를 보존하고 다른 id도 유지한다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!
            val latest = fatigueSignal().copy(spoken = true, endedAt = RunFixtures.START.plusSeconds(800))
            assertEquals(DomainResult.Success(Unit), repository.appendFatigueSignals(runId, listOf(latest)))
            val additional = latest.copy(id = ids.newId(), startedAt = RunFixtures.START.plusSeconds(900), endedAt = null)
            val result =
                RepositoryFixtures.finished().let {
                    it.copy(tracking = it.tracking.copy(fatigueSignals = listOf(latest.copy(spoken = false, endedAt = null), additional)))
                }
            assertEquals(DomainResult.Success(Unit), repository.finish(runId, result))
            val saved =
                repository
                    .observe(runId)
                    .first()!!
                    .tracking.fatigueSignals
                    .associateBy { it.id }
            assertEquals(2, saved.size)
            assertEquals(latest, saved[latest.id])
            assertEquals(additional, saved[additional.id])
        }

    private fun fatigueSignal() =
        com.learnrun.core.domain.model.run.FatigueSignal(
            id = ids.newId(),
            kind = com.learnrun.core.domain.model.run.FatigueSignalKind.FATIGUE,
            startedAt = RunFixtures.START.plusSeconds(300),
            endedAt = null,
            causes = listOf("CADENCE_DROP"),
            evidence = mapOf("baselineCadenceSpm" to 172.0),
            sensitive = false,
            spoken = false,
            ruleVersion = "fatigue-1.1.0",
        )

    @Test
    fun `finish는 커밋 뒤 LOCAL_FINISH 완료 이벤트를 한 번 낸다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!

            repository.completedEvents.test {
                assertEquals(DomainResult.Success(Unit), repository.finish(runId, RepositoryFixtures.finished()))

                assertEquals(RunCompleted(runId, CompletionOrigin.LOCAL_FINISH), awaitItem())
                // 이벤트를 받은 시점에는 이미 커밋돼 있다.
                assertNotNull(repository.observe(runId).first()!!.endedAt)
                assertEquals(
                    CompletionOrigin.LOCAL_FINISH,
                    account.db
                        .runCompletionOriginDao()
                        .get(runId.toString())
                        ?.origin,
                )
                // 이미 끝난 run은 다시 끝내지 않고 이벤트도 다시 내지 않는다.
                assertTrue(repository.finish(runId, RepositoryFixtures.finished()) is DomainResult.Failure)
                expectNoEvents()
            }
        }

    @Test
    fun `finish는 넘겨받은 WATCH_TRANSFER origin을 그대로 낸다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!

            repository.completedEvents.test {
                repository.finish(runId, RepositoryFixtures.finished(), CompletionOrigin.WATCH_TRANSFER)

                assertEquals(RunCompleted(runId, CompletionOrigin.WATCH_TRANSFER), awaitItem())
                assertEquals(
                    CompletionOrigin.WATCH_TRANSFER,
                    account.db
                        .runCompletionOriginDao()
                        .get(runId.toString())
                        ?.origin,
                )
                expectNoEvents()
            }
        }

    @Test
    fun `완료 저장 커밋이 실패하면 이벤트를 내지 않는다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!
            account.failOn("runs", event = "UPDATE", condition = "NEW.ended_at IS NOT NULL")

            repository.completedEvents.test {
                val result = repository.finish(runId, RepositoryFixtures.finished())

                assertTrue(result is DomainResult.Failure)
                expectNoEvents()
            }
            assertNull(repository.observe(runId).first()!!.endedAt)
            assertNull(account.db.runCompletionOriginDao().get(runId.toString()))
            assertEquals(listOf("start"), account.outbox().map { it.section })
        }

    @Test
    fun `completion origin failure rolls back finish tracking outbox and upload hold`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!
            account.failOn("run_completion_origins")
            repository.completedEvents.test {
                assertTrue(repository.finish(runId, RepositoryFixtures.finished(), holdUpload = true) is DomainResult.Failure)
                expectNoEvents()
            }
            assertNull(repository.observe(runId).first()!!.endedAt)
            assertNull(account.db.runCompletionOriginDao().get(runId.toString()))
            assertEquals(listOf("start"), account.outbox().map { it.section })
            account.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM run_upload_holds").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }

    @Test
    fun `sync가 완료된 run을 처음 저장했다고 알리면 SYNC_RESTORE를 낸다`() =
        runTest {
            repository.completedEvents.test {
                repository.notifyRestoredCompleted(RepositoryFixtures.WATCH_RUN_ID)

                assertEquals(RunCompleted(RepositoryFixtures.WATCH_RUN_ID, CompletionOrigin.SYNC_RESTORE), awaitItem())
            }
        }

    @Test
    fun `진행 중 tracking은 localRevision을 올리고 보내지 않은 tracking outbox 표시 하나만 두며 finish가 채운다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!

            repository.appendTracking(runId, RepositoryFixtures.progressPatch(60))
            repository.appendTracking(runId, RepositoryFixtures.progressPatch(120))

            // 진행 중에는 보내지 않으므로 payload를 저장마다 다시 쓰지 않는다(S15P31E104-296).
            val pending = account.outbox().single { it.section == "tracking" }
            assertEquals(1L, pending.localRevision)
            assertEquals(2L, trackingLocalRevision(runId))
            val stored = repository.observe(runId).first()!!
            assertEquals(120_000L, stored.tracking.elapsedMs)
            assertEquals("006-1", stored.tracking.trackingRuleVersion)
            assertEquals(SyncState.PENDING, stored.syncState)

            repository.finish(runId, RepositoryFixtures.finished())

            val finished = account.outbox().single { it.section == "tracking" }
            assertEquals(pending.mutationId, finished.mutationId)
            assertEquals(3L, finished.localRevision)
            assertTrue(finished.payload.contains("\"endedAt\""))
        }

    @Test
    fun `진행 중 tracking은 새 seq만 더하고 저장된 경로 점은 그대로 둔다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!

            repository.appendTracking(runId, RepositoryFixtures.progressPatch(60).copy(routePoints = points(0..2)))
            repository.appendTracking(runId, RepositoryFixtures.progressPatch(120).copy(routePoints = points(3..5)))
            // 같은 seq를 다시 보내면 그 점만 바뀐다.
            val moved = point(4).copy(latitude = 37.6)
            repository.appendTracking(runId, RepositoryFixtures.progressPatch(130).copy(routePoints = listOf(moved)))

            val stored = repository.observe(runId).first()!!.tracking
            assertEquals((0..5).toList(), stored.routePoints.map { it.seq })
            assertEquals(moved, stored.routePoints[4])
            assertEquals(points(0..3) + moved + point(5), stored.routePoints)
            assertEquals(130_000L, stored.elapsedMs)
            assertNull(stored.heartRateSamples)
        }

    @Test
    fun `진행 중 tracking의 새 점이 저장된 앞 점보다 이르면 ORDER로 거절하고 아무것도 바꾸지 않는다`() =
        runTest {
            val runId = repository.start(RepositoryFixtures.maintenanceStart(runId = RepositoryFixtures.WATCH_RUN_ID)).getOrNull()!!
            repository.appendTracking(runId, RepositoryFixtures.progressPatch(60).copy(routePoints = points(0..2)))

            val early = point(3).copy(at = point(1).at)
            val result = repository.appendTracking(runId, RepositoryFixtures.progressPatch(120).copy(routePoints = listOf(early)))

            assertEquals(ValidationCodes.ORDER, ((result as DomainResult.Failure).error as DomainError.Validation).code)
            val stored = repository.observe(runId).first()!!.tracking
            assertEquals(points(0..2), stored.routePoints)
            assertEquals(60_000L, stored.elapsedMs)
            assertEquals(1L, trackingLocalRevision(runId))
        }

    private suspend fun trackingLocalRevision(runId: com.learnrun.core.domain.model.RunId): Long =
        account.db
            .runDao()
            .getRun(runId.toString())!!
            .sync.trackingLocalRevision

    private fun points(seqs: IntRange): List<RoutePoint> = seqs.map(::point)

    private fun point(seq: Int): RoutePoint =
        RoutePoint(seq, RunFixtures.START.plusSeconds(seq.toLong()), 37.5, 127.0 + seq * 0.0001, 30.0, 5.0)
}
