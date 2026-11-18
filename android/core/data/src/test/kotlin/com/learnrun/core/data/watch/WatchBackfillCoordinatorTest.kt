package com.learnrun.core.data.watch

import com.learnrun.core.data.health.HealthConnectPermissionSource
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.RunKey
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class WatchBackfillCoordinatorTest {
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000321"))
    private val clock = FixedClock(Instant.parse("2026-10-23T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val ids = SeededIdGenerator(321)
    private val runs = InMemoryRunRepository(owner, clock, ids)
    private val history = FakeHistory()
    private val permissionSource = FakePermissionSource()
    private val notifications = RecordingNotifications()
    private val pending = PendingHeartRateBackfillStore()
    private var activeOwner: Id? = owner
    private val coordinator =
        WatchBackfillCoordinator(runs, history, HealthConnectPermissionStore(permissionSource), notifications, pending, { activeOwner })

    private val template: RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, 321, clock, owner)
            .runs
            .first { !it.inProgress }

    /** 종료 10분 전에 끝난 PHONE_WATCH 기록. 워치 심박은 처음 1분과 마지막 1분에만 있다. */
    private suspend fun watchRun(
        endedAt: Instant = clock.now().minusSeconds(60),
        mode: RunMode = RunMode.PHONE_WATCH,
        id: RunId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000421")),
    ): RunRecord {
        val startedAt = endedAt.minusSeconds(600)
        val live =
            ((0L..60L step 5) + (540L..600L step 5)).mapIndexed { index, s ->
                HeartRateSample(index, startedAt.plusSeconds(s), 140, trusted = true, HeartRateSource.WATCH_LIVE)
            }
        val run =
            template.copy(
                id = id,
                start =
                    RunCalendar.localDateOf(startedAt, template.start.zoneId).let { date ->
                        template.start.copy(runId = id, localDate = date, belongingWeek = RunCalendar.belongingWeekOf(date))
                    },
                mode = mode,
                startedAt = startedAt,
                // 보충에는 결과 보고가 필요 없다. 보고 안 칼로리 기록은 원래 id를 가리켜 검증에 걸린다.
                report = null,
                tracking = template.tracking.copy(endedAt = endedAt, heartRateSamples = live),
            )
        val saved = runs.restore(run)
        check(saved is DomainResult.Success) { "$saved" }
        return run
    }

    private suspend fun stored(id: RunId): RunRecord = runs.observe(id).first()!!

    @Test
    fun `종료 직후에 Health Connect 값이 있으면 공백만 채우고 008에 알린다`() =
        runTest {
            val run = watchRun()
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)

            assertEquals(BackfillOutcome.FILLED, coordinator.backfill(run.id))

            val samples = stored(run.id).tracking.heartRateSamples.orEmpty()
            assertEquals(HeartRateSource.HEALTH_CONNECT, samples.single { it.at == run.startedAt.plusSeconds(300) }.source)
            assertTrue(TrackingSupplementGroup.HEART_RATE in stored(run.id).supplementedGroups)
            assertEquals(listOf(run.id), notifications.stored)
            assertEquals(run.startedAt to run.tracking.endedAt, history.asked.single())
        }

    @Test
    fun `종료 직후 비어 있으면 저장하지 않고 10분 뒤 들어온 값을 채운다`() =
        runTest {
            val run = watchRun()

            assertEquals(BackfillOutcome.NOTHING_NEW, coordinator.backfill(run.id))
            assertTrue(notifications.stored.isEmpty())

            history.readings += HeartRateReading(run.startedAt.plusSeconds(200), 148)
            assertEquals(BackfillOutcome.FILLED, coordinator.backfill(run.id))
            assertEquals(
                1,
                stored(run.id)
                    .tracking.heartRateSamples
                    .orEmpty()
                    .count { it.source == HeartRateSource.HEALTH_CONNECT },
            )
        }

    @Test
    fun `다음 앱 실행 때 오래된 워치 기록도 남은 공백을 다시 채운다`() =
        runTest {
            val recent = watchRun()
            val old =
                watchRun(endedAt = clock.now().minus(Duration.ofDays(8)), id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000521")))
            val phone = watchRun(mode = RunMode.PHONE, id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000621")))
            history.readings += HeartRateReading(recent.startedAt.plusSeconds(200), 148)
            coordinator.backfill(recent.id)
            history.readings += HeartRateReading(recent.startedAt.plusSeconds(400), 152)
            history.readings += HeartRateReading(old.startedAt.plusSeconds(200), 148)

            val outcomes = coordinator.backfillRecent().outcomes

            assertEquals(
                mapOf(
                    recent.id to BackfillOutcome.FILLED,
                    old.id to BackfillOutcome.FILLED,
                    phone.id to BackfillOutcome.NOT_APPLICABLE,
                ),
                outcomes,
            )
            assertEquals(
                2,
                stored(recent.id)
                    .tracking.heartRateSamples
                    .orEmpty()
                    .count { it.source == HeartRateSource.HEALTH_CONNECT },
            )
            assertTrue(TrackingSupplementGroup.HEART_RATE in stored(old.id).supplementedGroups)
            assertEquals(null, stored(phone.id).tracking.heartRateSamples?.find { it.source == HeartRateSource.HEALTH_CONNECT })
        }

    @Test
    fun `Health Connect 조회가 실패하면 다음 시도에서 다시 볼 결과로 돌려준다`() =
        runTest {
            val run = watchRun()
            history.failing = true

            assertEquals(BackfillOutcome.FAILED, coordinator.backfill(run.id))
            assertEquals(mapOf(run.id to BackfillOutcome.FAILED), coordinator.backfillRecent().outcomes)
            assertTrue(notifications.stored.isEmpty())
        }

    @Test
    fun `Health Connect 심박 권한이 없으면 읽지 않고 끊김으로 둔다`() =
        runTest {
            permissionSource.granted = emptySet()
            val run = watchRun()
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)

            assertEquals(BackfillOutcome.NO_PERMISSION, coordinator.backfill(run.id))
            assertTrue(history.asked.isEmpty())
            assertTrue(stored(run.id).supplementedGroups.isEmpty())
        }

    @Test
    fun `공백이 없으면 Health Connect를 읽지 않는다`() =
        runTest {
            val run = watchRun()
            val full =
                (0L..600L step 5).mapIndexed { index, s ->
                    HeartRateSample(index, run.startedAt.plusSeconds(s), 140, trusted = true, HeartRateSource.WATCH_LIVE)
                }
            runs.restore(run.copy(tracking = run.tracking.copy(heartRateSamples = full)))

            assertEquals(BackfillOutcome.NO_GAP, coordinator.backfill(run.id))
            assertTrue(history.asked.isEmpty())
        }

    @Test
    fun `휴대폰만 기록이나 진행 중 기록은 보충하지 않는다`() =
        runTest {
            val phone = watchRun(mode = RunMode.PHONE)

            assertEquals(BackfillOutcome.NOT_APPLICABLE, coordinator.backfill(phone.id))
            assertEquals(BackfillOutcome.NOT_APPLICABLE, coordinator.backfill(Id(UUID.randomUUID())))
        }

    @Test
    fun `같은 시각의 기록도 다음 페이지까지 읽고 50개를 넘겨 모두 보충한다`() =
        runTest {
            val records = (0..50).map { watchRun(id = Id(UUID.randomUUID()), endedAt = clock.now().minus(Duration.ofDays(40))) }
            history.readings += HeartRateReading(records.first().startedAt.plusSeconds(300), 150)
            val outcomes = coordinator.backfillRecent().outcomes
            assertEquals(records.map { it.id }.toSet(), outcomes.keys)
            assertTrue(outcomes.values.all { it == BackfillOutcome.FILLED })
            assertEquals(51, history.asked.size)
            assertEquals(51, pending.ids(owner).size)
        }

    @Test
    fun `전체 탐색은 기록 본문 목록을 읽지 않고 열쇠로 페이지를 넘긴다`() =
        runTest {
            val records = (0..50).map { watchRun(id = Id(UUID.randomUUID()), endedAt = clock.now().minus(Duration.ofDays(40))) }
            var bodyPages = 0
            val counting =
                object : RunRepository by runs {
                    // 기록이 많으면 본문 페이지(경로 점·표본 포함 50건)가 앱 시작 때 메모리를 다 쓴다(S15P31E104-403).
                    override fun observePage(query: RunQuery): Flow<List<RunRecord>> {
                        bodyPages++
                        return runs.observePage(query)
                    }

                    override fun observePageKeys(query: RunQuery): Flow<List<RunKey>> = runs.observePageKeys(query)
                }
            val reader =
                WatchBackfillCoordinator(
                    counting,
                    history,
                    HealthConnectPermissionStore(permissionSource),
                    notifications,
                    pending,
                    { activeOwner },
                )

            val outcomes = reader.backfillRecent().outcomes

            assertEquals(records.map { it.id }.toSet(), outcomes.keys)
            assertEquals(0, bodyPages)
        }

    @Test
    fun `값 없음 권한 거절 부분 보충은 대기에 남고 전부 채운 뒤에만 제거한다`() =
        runTest {
            val run = watchRun()
            permissionSource.granted = emptySet()
            assertEquals(BackfillOutcome.NO_PERMISSION, coordinator.backfill(run.id))
            assertEquals(setOf(run.id), pending.ids(owner))
            permissionSource.granted = HealthConnectPermissionStore.REQUESTED
            assertEquals(BackfillOutcome.NOTHING_NEW, coordinator.backfill(run.id))
            assertEquals(setOf(run.id), pending.ids(owner))
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)
            assertEquals(BackfillOutcome.FILLED, coordinator.backfill(run.id))
            assertEquals(setOf(run.id), pending.ids(owner))
            val restarted =
                WatchBackfillCoordinator(
                    runs,
                    history,
                    HealthConnectPermissionStore(permissionSource),
                    notifications,
                    pending,
                    { activeOwner },
                )
            history.readings += (65L..535L step 5).map { HeartRateReading(run.startedAt.plusSeconds(it), 150) }
            assertEquals(BackfillOutcome.FILLED, restarted.backfillRecent().outcomes[run.id])
            assertTrue(pending.ids(owner).isEmpty())
        }

    @Test
    fun `남은 공백은 대기가 맡으므로 계정 재오픈 때 전체 탐색을 다시 돌리지 않는다`() {
        assertTrue(BackfillOutcome.FAILED.retryLater)
        assertTrue(BackfillOutcome.NO_PERMISSION.retryLater)
        assertFalse(BackfillOutcome.FILLED.retryLater)
        assertFalse(BackfillOutcome.NOTHING_NEW.retryLater)
        assertFalse(BackfillOutcome.NO_GAP.retryLater)
        assertFalse(BackfillOutcome.NOT_APPLICABLE.retryLater)
    }

    @Test
    fun `기록 하나를 읽다 실패해도 나머지 기록은 계속 보충한다`() =
        runTest {
            val broken =
                watchRun(endedAt = clock.now().minus(Duration.ofDays(1)), id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000521")))
            val run = watchRun()
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)
            val failing =
                object : RunRepository by runs {
                    override fun observe(id: RunId): Flow<RunRecord?> {
                        if (id == broken.id) return flow { error("db closed") }
                        return runs.observe(id)
                    }
                }
            val reader =
                WatchBackfillCoordinator(
                    failing,
                    history,
                    HealthConnectPermissionStore(permissionSource),
                    notifications,
                    pending,
                    { activeOwner },
                )

            assertEquals(mapOf(run.id to BackfillOutcome.FILLED, broken.id to BackfillOutcome.FAILED), reader.backfillRecent().outcomes)
            assertTrue(TrackingSupplementGroup.HEART_RATE in stored(run.id).supplementedGroups)
        }

    @Test
    fun `전체 탐색이 Health Connect 조회를 기다리는 동안에도 종료 직후 보충은 끝난다`() =
        runTest {
            watchRun(endedAt = clock.now().minus(Duration.ofDays(8)), id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000521")))
            val gate = CompletableDeferred<Unit>()
            var blocking = true
            history.onRead = {
                if (blocking) {
                    blocking = false
                    gate.await()
                }
            }
            val traversal = async { coordinator.backfillRecent() }
            runCurrent()

            val run = watchRun()
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)
            assertEquals(BackfillOutcome.FILLED, withTimeout(1_000) { coordinator.backfill(run.id) })

            gate.complete(Unit)
            traversal.await()
        }

    @Test
    fun `계정이 조회 중 바뀌면 저장하지 않고 이전 계정 대기만 보존한다`() =
        runTest {
            val run = watchRun()
            history.readings += HeartRateReading(run.startedAt.plusSeconds(300), 150)
            val other = Id(UUID.randomUUID())
            history.onRead = { activeOwner = other }
            assertEquals(BackfillOutcome.FAILED, coordinator.backfill(run.id))
            assertEquals(setOf(run.id), pending.ids(owner))
            assertTrue(pending.ids(other).isEmpty())
            assertTrue(stored(run.id).supplementedGroups.isEmpty())
            assertTrue(notifications.stored.isEmpty())
        }

    @Test
    fun `삭제되어 없는 기록은 대기에서 제거한다`() =
        runTest {
            val missing = Id(UUID.randomUUID())
            pending.add(owner, missing)
            assertEquals(mapOf(missing to BackfillOutcome.NOT_APPLICABLE), coordinator.backfillRecent().outcomes)
            assertTrue(pending.ids(owner).isEmpty())
        }

    @Test
    fun `페이지 조회 중 계정이 바뀌면 중단으로 돌려주고 완료 처리하지 않는다`() =
        runTest {
            val run = watchRun()
            pending.add(owner, run.id)
            val switched =
                object : RunRepository by runs {
                    override fun observePageKeys(query: RunQuery): Flow<List<RunKey>> =
                        flow {
                            activeOwner = Id(UUID.randomUUID())
                            emit(emptyList())
                        }
                }
            val reader =
                WatchBackfillCoordinator(
                    switched,
                    history,
                    HealthConnectPermissionStore(permissionSource),
                    notifications,
                    pending,
                    { activeOwner },
                )
            val sweep = reader.backfillRecent()
            assertTrue(sweep.interrupted)
            assertFalse(sweep.complete)
            assertTrue(sweep.outcomes.isEmpty())
            assertEquals(setOf(run.id), pending.ids(owner))
        }

    @Test
    fun `기록을 보충하는 중 계정이 바뀌면 남은 기록은 보지 않고 중단으로 돌려준다`() =
        runTest {
            watchRun(endedAt = clock.now().minus(Duration.ofDays(8)), id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000521")))
            watchRun()
            history.onRead = { activeOwner = Id(UUID.randomUUID()) }

            val sweep = coordinator.backfillRecent()

            assertTrue(sweep.interrupted)
            assertEquals(1, history.asked.size)
            assertEquals(listOf(BackfillOutcome.FAILED), sweep.outcomes.values.toList())
        }

    @Test
    fun `계정이 열려 있지 않으면 탐색하지 않고 중단으로 돌려준다`() =
        runTest {
            watchRun()
            activeOwner = null

            val sweep = coordinator.backfillRecent()

            assertTrue(sweep.interrupted)
            assertTrue(history.asked.isEmpty())
        }

    @Test
    fun `공백만 남은 탐색은 완료로 보고 실패나 권한 없음이 있으면 완료로 보지 않는다`() {
        val id = Id(UUID.randomUUID())
        assertTrue(BackfillSweep(mapOf(id to BackfillOutcome.FILLED, Id(UUID.randomUUID()) to BackfillOutcome.NOTHING_NEW)).complete)
        assertFalse(BackfillSweep(mapOf(id to BackfillOutcome.FAILED)).complete)
        assertFalse(BackfillSweep(mapOf(id to BackfillOutcome.NO_PERMISSION)).complete)
        assertFalse(BackfillSweep(mapOf(id to BackfillOutcome.NO_GAP), interrupted = true).complete)
    }

    private class FakeHistory : HeartRateHistory {
        val readings = mutableListOf<HeartRateReading>()
        val asked = mutableListOf<Pair<Instant, Instant?>>()
        var failing = false
        var onRead: suspend () -> Unit = {}

        override suspend fun read(
            from: Instant,
            to: Instant,
        ): List<HeartRateReading> {
            if (failing) error("health connect unavailable")
            onRead()
            asked += from to to
            return readings.filter { it.at in from..to }
        }
    }

    private class FakePermissionSource : HealthConnectPermissionSource {
        var granted: Set<String> = HealthConnectPermissionStore.REQUESTED

        override fun isAvailable(): Boolean = true

        override suspend fun grantedPermissions(): Set<String> = granted
    }

    private class RecordingNotifications : HeartRateBackfillNotifications {
        val stored = mutableListOf<RunId>()
        override val events: Flow<RunId> = emptyFlow()

        override suspend fun notifyStored(runId: RunId) {
            stored += runId
        }
    }
}
