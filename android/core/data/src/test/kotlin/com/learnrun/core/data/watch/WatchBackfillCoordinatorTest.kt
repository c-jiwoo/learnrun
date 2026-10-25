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
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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
    private val coordinator =
        WatchBackfillCoordinator(runs, history, HealthConnectPermissionStore(permissionSource), notifications, clock)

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
    fun `다음 앱 실행 때 최근 워치 기록의 남은 공백을 다시 채운다`() =
        runTest {
            val recent = watchRun()
            val old =
                watchRun(endedAt = clock.now().minus(Duration.ofDays(8)), id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000521")))
            val phone = watchRun(mode = RunMode.PHONE, id = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000621")))
            history.readings += HeartRateReading(recent.startedAt.plusSeconds(200), 148)
            coordinator.backfill(recent.id)
            history.readings += HeartRateReading(recent.startedAt.plusSeconds(400), 152)
            history.readings += HeartRateReading(old.startedAt.plusSeconds(200), 148)

            val outcomes = coordinator.backfillRecent()

            assertEquals(mapOf(recent.id to BackfillOutcome.FILLED, phone.id to BackfillOutcome.NOT_APPLICABLE), outcomes)
            assertEquals(
                2,
                stored(recent.id)
                    .tracking.heartRateSamples
                    .orEmpty()
                    .count { it.source == HeartRateSource.HEALTH_CONNECT },
            )
            assertTrue(stored(old.id).supplementedGroups.isEmpty())
            assertEquals(null, stored(phone.id).tracking.heartRateSamples?.find { it.source == HeartRateSource.HEALTH_CONNECT })
        }

    @Test
    fun `Health Connect 조회가 실패하면 다음 시도에서 다시 볼 결과로 돌려준다`() =
        runTest {
            val run = watchRun()
            history.failing = true

            assertEquals(BackfillOutcome.FAILED, coordinator.backfill(run.id))
            assertEquals(mapOf(run.id to BackfillOutcome.FAILED), coordinator.backfillRecent())
            assertTrue(BackfillOutcome.FAILED.retryLater)
            assertTrue(BackfillOutcome.NO_PERMISSION.retryLater)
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

    private class FakeHistory : HeartRateHistory {
        val readings = mutableListOf<HeartRateReading>()
        val asked = mutableListOf<Pair<Instant, Instant?>>()
        var failing = false

        override suspend fun read(
            from: Instant,
            to: Instant,
        ): List<HeartRateReading> {
            if (failing) error("health connect unavailable")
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
