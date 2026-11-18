package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchSampleMerge
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class WatchRetryCollectorTest {
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000351"))
    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000451"))
    private val second = 1_000_000_000L
    private val clock = FixedClock(Instant.parse("2026-10-23T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(owner, clock, SeededIdGenerator(351))
    private val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 64)
    private val completions = MutableSharedFlow<RunCompleted>(extraBufferCapacity = 8)
    private val accounts = MutableStateFlow<Id?>(owner)
    private val outbox = RecordingOutbox()
    private val clocks = WatchClockStore()
    private val notifications = RecordingNotifications()
    private val startedAt = clock.now().minusSeconds(660)

    private val template: RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, 351, clock, owner)
            .runs
            .first { !it.inProgress }

    // 워치 시각 (103 + s)초가 기록 시작 s초 뒤다.
    private val anchor = WatchClockAnchor(offsetNanos = 3 * second, phoneElapsedNanos = 100 * second, phoneAt = startedAt)

    private fun TestScope.collector(
        repository: RunRepository = runs,
        collectorScope: CoroutineScope = backgroundScope,
    ) = WatchRetryCollector(
        inbox =
            object : WatchMessageInbox {
                override fun messages(): Flow<WatchMessage> = inbox
            },
        outbox = outbox,
        runs = repository,
        completions = completions,
        accounts = accounts,
        clocks = clocks,
        notifications = notifications,
        clock = clock,
        scope = collectorScope,
    ).also { it.install() }

    private fun packet(
        seq: Long,
        atSecond: Long = seq,
        bpm: Int? = 150,
    ) = WatchLivePacket(runId, seq, (103 + atSecond) * second, 170.0, bpm, trusted = true)

    /**
     * 처음 1분과 마지막 1분에만 실시간 심박·케이던스가 5초마다 있는 종료 기록. [endedAt]이 null이면 달리는 중인 기록이다.
     * [heartRateOnlyAt]초에는 실시간 심박만 있고 케이던스는 없다.
     */
    private suspend fun finishedRun(
        mode: RunMode = RunMode.PHONE_WATCH,
        endedAt: Instant? = startedAt.plusSeconds(600),
        heartRateOnlyAt: List<Long> = emptyList(),
    ): RunRecord {
        val liveSeconds = (0L..60L step 5) + (540L..600L step 5)
        val live =
            (liveSeconds + heartRateOnlyAt).sorted().mapIndexed { index, s ->
                HeartRateSample(index, startedAt.plusSeconds(s), 140, trusted = true, HeartRateSource.WATCH_LIVE)
            }
        val liveCadence =
            liveSeconds.mapIndexed { index, s -> CadenceSample(index, startedAt.plusSeconds(s), 168.0, CadenceSource.WATCH) }
        val date = RunCalendar.localDateOf(startedAt, template.start.zoneId)
        val run =
            template.copy(
                id = runId,
                start = template.start.copy(runId = runId, localDate = date, belongingWeek = RunCalendar.belongingWeekOf(date)),
                mode = mode,
                startedAt = startedAt,
                report = null,
                tracking =
                    template.tracking.copy(
                        endedAt = endedAt,
                        trackingEndReason = template.tracking.trackingEndReason.takeIf { endedAt != null },
                        heartRateSamples = live,
                        cadenceSamples = liveCadence,
                    ),
            )
        check(runs.restore(run) is DomainResult.Success)
        return run
    }

    private suspend fun samples(): List<HeartRateSample> =
        runs
            .observe(runId)
            .first()!!
            .tracking.heartRateSamples
            .orEmpty()

    private suspend fun cadences(): List<CadenceSample> =
        runs
            .observe(runId)
            .first()!!
            .tracking.cadenceSamples

    private fun TestScope.send(vararg packets: WatchLivePacket) {
        packets.forEach { inbox.tryEmit(it) }
        runCurrent()
    }

    private fun TestScope.waitAck() {
        advanceTimeBy(WatchRetryCollector.SETTLE_DELAY.toMillis() + WatchRetryCollector.ACK_DELAY.toMillis() + 1)
        runCurrent()
    }

    private fun TestScope.waitSettle() {
        advanceTimeBy(WatchRetryCollector.SETTLE_DELAY.toMillis() + 1)
        runCurrent()
    }

    @Test
    fun `종료 기록에 저장하기 전에는 ACK하지 않고 저장 뒤 누적 ACK한다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(*(0L..9L).map { packet(it) }.toTypedArray())
            assertTrue(outbox.acks().isEmpty())
            waitAck()
            assertEquals(listOf(9L), outbox.acks())

            send(packet(10), packet(11))
            assertEquals(listOf(9L), outbox.acks())
            waitAck()

            assertEquals(listOf(9L, 11L), outbox.acks())
            assertEquals(11L, clocks.ackedThrough(runId))
        }

    @Test
    fun `빠진 seq가 있으면 그 앞까지만 ACK하고 다시 오면 이어서 ACK한다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0), packet(2))
            waitAck()
            send(packet(1))
            waitAck()

            assertEquals(listOf(0L, 2L), outbox.acks())
        }

    @Test
    fun `이미 ACK한 packet이 다시 오면 워치가 ACK를 놓친 것으로 보고 다시 보낸다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0))
            waitAck()
            send(packet(0))
            waitAck()

            assertEquals(listOf(0L, 0L), outbox.acks())
        }

    @Test
    fun `앱을 다시 띄워도 전에 보낸 ACK 다음 seq부터 이어 센다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            clocks.saveAck(runId, 49)
            collector()
            runCurrent()

            send(packet(50))
            waitAck()

            assertEquals(listOf(50L), outbox.acks())
        }

    @Test
    fun `이미 끝난 기록에 늦게 온 심박은 실시간 값과 겹치지 않는 것만 워치 재전송으로 넣고 008에 알린다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300), packet(1, atSecond = 305), packet(2, atSecond = 30))
            waitSettle()

            val retried = samples().filter { it.source == HeartRateSource.WATCH_RETRY }
            assertEquals(listOf(startedAt.plusSeconds(300), startedAt.plusSeconds(305)), retried.map { it.at })
            assertEquals(listOf(runId), notifications.stored)
        }

    @Test
    fun `이미 끝난 기록에 늦게 온 케이던스는 기록 간격 5초 안에 값이 없는 곳에만 워치 값으로 넣는다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300), packet(1, atSecond = 302), packet(2, atSecond = 305), packet(3, atSecond = 30))
            waitAck()

            val added = cadences().filter { it.at > startedAt.plusSeconds(60) && it.at < startedAt.plusSeconds(540) }
            assertEquals(listOf(startedAt.plusSeconds(300), startedAt.plusSeconds(305)), added.map { it.at })
            assertTrue(added.all { it.source == CadenceSource.WATCH && it.spm == 170.0 })
            assertEquals(cadences().indices.toList(), cadences().map { it.seq })
            assertEquals(listOf(3L), outbox.acks())
        }

    @Test
    fun `달리는 중 심박만 checkpoint에 들어가고 케이던스가 빠진 packet은 ACK하지 않고 종료 뒤 케이던스를 넣는다`() =
        runTest {
            finishedRun(endedAt = null, heartRateOnlyAt = listOf(300))
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())

            finishedRun(heartRateOnlyAt = listOf(300))
            completions.emit(RunCompleted(runId, CompletionOrigin.LOCAL_FINISH))
            runCurrent()
            waitAck()

            assertEquals(listOf(startedAt.plusSeconds(300)), cadences().filter { it.at == startedAt.plusSeconds(300) }.map { it.at })
            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `기록이 끝나기 전에 받은 심박은 모았다가 이 기기에서 끝나면 넣는다`() =
        runTest {
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitSettle()
            assertTrue(outbox.acks().isEmpty())
            finishedRun()
            completions.emit(RunCompleted(runId, CompletionOrigin.LOCAL_FINISH))
            runCurrent()
            waitAck()

            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `settle은 보관한 packet을 저장한 뒤 돌아와 Health Connect 보충보다 워치 값을 먼저 넣는다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            val collector = collector()
            runCurrent()
            send(packet(0, atSecond = 300))
            assertTrue(samples().none { it.source == HeartRateSource.WATCH_RETRY })

            collector.settle(runId)

            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
            collector.settle(runId)
            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        }

    @Test
    fun `먼저 들어간 Health Connect 값과 1초 안에 겹치는 워치 재전송은 그 값을 대체한다`() =
        runTest {
            val run = finishedRun()
            val filled =
                WatchSampleMerge.addHealthConnect(
                    run.tracking.heartRateSamples.orEmpty(),
                    listOf(HeartRateReading(startedAt.plusSeconds(300), 120)),
                    startedAt,
                    startedAt.plusSeconds(600),
                )
            check(runs.supplementTracking(runId, TrackingSupplement.HeartRate(filled)) is DomainResult.Success)
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitSettle()

            val at300 = samples().single { it.at == startedAt.plusSeconds(300) }
            assertEquals(HeartRateSource.WATCH_RETRY, at300.source)
            assertEquals(150, at300.bpm)
        }

    @Test
    fun `이 기기가 시작한 적 없는 run의 packet은 기록이 없으면 바로 ACK한다`() =
        runTest {
            collector()
            runCurrent()

            send(packet(0, atSecond = 300), packet(1, atSecond = 301))
            waitAck()

            assertEquals(listOf(1L), outbox.acks())
        }

    @Test
    fun `기록이 없는 run은 이 기기가 시작한 지 하루가 지나면 ACK해 워치가 버리게 한다`() =
        runTest {
            clocks.saveClock(runId, anchor.copy(phoneAt = clock.now().minus(Duration.ofDays(2))))
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitAck()

            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `계정 DB가 닫혀 있으면 기록이 없어도 ACK하지 않고 열린 뒤 저장한다`() =
        runTest {
            accounts.value = null
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())

            finishedRun()
            clocks.saveClock(runId, anchor)
            accounts.value = owner
            waitAck()

            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `워치에서 넘겨받은 기록이 끝나도 보관한 packet을 바로 처리한다`() =
        runTest {
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()
            send(packet(0, atSecond = 300))
            waitSettle()
            assertTrue(outbox.acks().isEmpty())

            finishedRun()
            completions.emit(RunCompleted(runId, CompletionOrigin.WATCH_TRANSFER))
            runCurrent()
            advanceTimeBy(WatchRetryCollector.ACK_DELAY.toMillis() + 1)
            runCurrent()

            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `저장에 실패하면 워치가 다시 보내지 않아도 잠시 뒤 다시 저장한다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            var failing = true
            val repository =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> =
                        if (failing) DomainResult.Failure(DomainError.Offline) else runs.supplementTracking(id, supplement)
                }
            collector(repository)
            runCurrent()
            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())

            failing = false
            advanceTimeBy(WatchRetryCollector.LIVE_SETTLE_DELAY.toMillis() + WatchRetryCollector.ACK_DELAY.toMillis() + 1)
            runCurrent()

            assertEquals(listOf(0L), outbox.acks())
            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        }

    @Test
    fun `기록 조회가 예외를 던져도 수집은 멈추지 않고 잠시 뒤 다시 저장한다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            var throwing = true
            val repository =
                object : RunRepository by runs {
                    override fun observe(id: RunId): Flow<RunRecord?> = if (throwing) flow { error("db closed") } else runs.observe(id)
                }
            collector(repository)
            runCurrent()
            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())

            throwing = false
            advanceTimeBy(WatchRetryCollector.LIVE_SETTLE_DELAY.toMillis() + WatchRetryCollector.ACK_DELAY.toMillis() + 1)
            runCurrent()

            assertEquals(listOf(0L), outbox.acks())
            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        }

    @Test
    fun `휴대폰 기록에 보충하지 않는 packet도 종료를 확인한 뒤 ACK한다`() =
        runTest {
            finishedRun(mode = RunMode.PHONE)
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            send(packet(0, atSecond = 300), packet(1, atSecond = 310, bpm = 0), packet(2, atSecond = 320, bpm = null))
            waitSettle()
            waitAck()

            assertTrue(samples().none { it.source == HeartRateSource.WATCH_RETRY })
            assertTrue(notifications.stored.isEmpty())
            assertEquals(listOf(2L), outbox.acks())
        }

    @Test
    fun `종료된 기록에 시각 변환값이 없으면 넣지 못하므로 그대로 ACK한다`() =
        runTest {
            finishedRun()
            collector()
            runCurrent()

            send(packet(0, atSecond = 300))
            waitAck()

            assertTrue(samples().none { it.source == HeartRateSource.WATCH_RETRY })
            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `달리는 중 checkpoint에 들어간 packet은 미리 ACK하고 나머지는 종료 뒤 넣는다`() =
        runTest {
            finishedRun(endedAt = null)
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()

            // 5초 값은 006이 이미 저장했고 300초 값은 끊긴 구간이다.
            send(packet(0, atSecond = 5), packet(1, atSecond = 300))
            waitAck()
            assertEquals(listOf(0L), outbox.acks())
            assertTrue(samples().none { it.source == HeartRateSource.WATCH_RETRY })

            finishedRun()
            completions.emit(RunCompleted(runId, CompletionOrigin.LOCAL_FINISH))
            runCurrent()
            waitAck()

            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
            assertEquals(listOf(0L, 1L), outbox.acks())
        }

    @Test
    fun `ACK 전송에 실패하면 잠시 뒤 다시 보낸다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            collector()
            runCurrent()
            outbox.failing = true

            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())
            outbox.failing = false
            advanceTimeBy(WatchRetryCollector.ACK_DELAY.toMillis() + 1)
            runCurrent()

            assertEquals(listOf(0L), outbox.acks())
        }

    @Test
    fun `저장 실패 시 ACK하지 않고 같은 packet 재수신 뒤 다시 저장한다`() =
        runTest {
            finishedRun()
            clocks.saveClock(runId, anchor)
            var failing = true
            val repository =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> =
                        if (failing) DomainResult.Failure(DomainError.Offline) else runs.supplementTracking(id, supplement)
                }
            collector(repository)
            runCurrent()
            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())
            assertTrue(samples().none { it.source == HeartRateSource.WATCH_RETRY })

            failing = false
            send(packet(0, atSecond = 300))
            waitAck()

            assertEquals(listOf(0L), outbox.acks())
            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        }

    @Test
    fun `저장 전 phone 프로세스가 종료돼도 재시작 후 워치 재전송으로 복구한다`() =
        runTest {
            clocks.saveClock(runId, anchor)
            val firstScope = CoroutineScope(backgroundScope.coroutineContext + Job())
            collector(collectorScope = firstScope)
            runCurrent()
            send(packet(0, atSecond = 300))
            waitAck()
            assertTrue(outbox.acks().isEmpty())
            firstScope.cancel()

            finishedRun()
            collector()
            runCurrent()
            send(packet(0, atSecond = 300))
            waitAck()

            assertEquals(listOf(0L), outbox.acks())
            assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        }

    @Test
    fun `케이던스 저장 충돌 3회를 소진해도 저장된 심박은 먼저 알리고 재시도 성공 뒤 중복 알리지 않는다`() =
        verifyCadenceFailureRetry(DomainError.Conflict("CADENCE_SAMPLES_CHANGED"), expectedAttempts = 3)

    @Test
    fun `케이던스 저장이 실패해도 저장된 심박은 먼저 알리고 재시도 성공 뒤 중복 알리지 않는다`() = verifyCadenceFailureRetry(DomainError.Offline, expectedAttempts = 1)

    private fun verifyCadenceFailureRetry(
        error: DomainError,
        expectedAttempts: Int,
    ) = runTest {
        finishedRun()
        clocks.saveClock(runId, anchor)
        var failing = true
        var cadenceAttempts = 0
        var heartRateWrites = 0
        val repository =
            object : RunRepository by runs {
                override suspend fun supplementTracking(
                    id: RunId,
                    supplement: TrackingSupplement,
                ): DomainResult<Unit> {
                    if (supplement is TrackingSupplement.HeartRate) heartRateWrites++
                    if (supplement is TrackingSupplement.Cadence) {
                        cadenceAttempts++
                        if (failing) return DomainResult.Failure(error)
                    }
                    return runs.supplementTracking(id, supplement)
                }
            }
        collector(repository)
        runCurrent()
        send(packet(0, atSecond = 300))
        waitAck()

        assertEquals(expectedAttempts, cadenceAttempts)
        assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        assertTrue(cadences().none { it.at == startedAt.plusSeconds(300) })
        assertTrue(outbox.acks().isEmpty())
        assertEquals(listOf(runId), notifications.stored)

        failing = false
        advanceTimeBy(WatchRetryCollector.LIVE_SETTLE_DELAY.toMillis() + WatchRetryCollector.ACK_DELAY.toMillis() + 1)
        runCurrent()

        assertEquals(expectedAttempts + 1, cadenceAttempts)
        assertEquals(1, heartRateWrites)
        assertEquals(1, samples().count { it.source == HeartRateSource.WATCH_RETRY })
        assertEquals(1, cadences().count { it.at == startedAt.plusSeconds(300) })
        assertEquals(listOf(0L), outbox.acks())
        assertEquals(listOf(runId), notifications.stored)
    }

    private class RecordingOutbox : WatchMessageOutbox {
        val sent = mutableListOf<WatchMessage>()
        var failing = false

        fun acks() = sent.filterIsInstance<WatchPacketAck>().map { it.throughSeq }

        override suspend fun send(message: WatchMessage): DomainResult<Unit> {
            if (failing) return DomainResult.Failure(DomainError.Offline)
            sent += message
            return DomainResult.Success(Unit)
        }
    }

    private class RecordingNotifications : HeartRateBackfillNotifications {
        val stored = mutableListOf<RunId>()
        override val events: Flow<RunId> = emptyFlow()

        override suspend fun notifyStored(runId: RunId) {
            stored += runId
        }
    }
}
