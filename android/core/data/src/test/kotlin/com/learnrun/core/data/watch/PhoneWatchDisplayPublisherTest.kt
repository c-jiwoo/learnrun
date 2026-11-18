package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.core.fixtures.fatigue.FakeRunSessionReader
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneWatchDisplayPublisherTest {
    @Test
    fun `활성 러닝이 없으면 주기적으로 표시 전송을 준비하지 않는다`() =
        runTest {
            val reader = FakeRunSessionReader()
            reader.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val active = MutableStateFlow<RunId?>(null)
            var clockReads = 0
            PhoneWatchDisplayPublisher(
                WatchMessageOutbox { DomainResult.Success(Unit) },
                { currentTime * 1_000_000 },
                {
                    clockReads++
                    WatchClockSync(0, 0)
                },
            ).start(reader, active, backgroundScope)
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(0, clockReads)
            active.value = WatchScenarios.RUN_ID
            runCurrent()
            assertEquals(1, clockReads)
            active.value = null
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(1, clockReads)
        }

    @Test
    fun `확인된 같은 기록만 전송하고 실패 뒤 이력 대신 최신 값으로 복구한다`() =
        runTest {
            val fixture = FakeRunSessionReader()
            fixture.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val snapshot = MutableStateFlow(fixture.snapshot.value)
            val reader =
                object : RunSessionReader by fixture {
                    override val snapshot = snapshot
                }
            val sent = mutableListOf<WatchRunDisplaySnapshot>()
            val active = MutableStateFlow<RunId?>(WatchScenarios.RUN_ID)
            var offline = false
            val publisher =
                PhoneWatchDisplayPublisher(
                    WatchMessageOutbox {
                        if (offline) {
                            DomainResult.Failure(DomainError.Offline)
                        } else {
                            sent += it as WatchRunDisplaySnapshot
                            DomainResult.Success(Unit)
                        }
                    },
                    { currentTime * 1_000_000 },
                    { WatchClockSync(2_000_000_000, 0) },
                )
            publisher.start(reader, active, backgroundScope)
            runCurrent()
            assertEquals(1, sent.size)
            assertEquals(2_000_000_000L, sent.last().watchGeneratedAtNanos)
            offline = true
            snapshot.value = snapshot.value!!.copy(distanceMeters = 100.0)
            advanceTimeBy(1_000)
            runCurrent()
            snapshot.value = snapshot.value!!.copy(distanceMeters = 200.0)
            offline = false
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(listOf(0.0, 200.0), sent.map { it.distanceMeters })
            assertTrue(sent[1].seq > sent[0].seq)
            snapshot.value = snapshot.value!!.copy(state = RunSessionState.PAUSED)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(RunSessionState.PAUSED, sent.last().state)
            snapshot.value = snapshot.value!!.copy(state = RunSessionState.FINISHING)
            val count = sent.size
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(count, sent.size)
            snapshot.value = snapshot.value!!.copy(state = RunSessionState.RUNNING, mode = RunMode.PHONE)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(count, sent.size)
            snapshot.value = snapshot.value!!.copy(mode = RunMode.PHONE_WATCH)
            active.value = Id(UUID.randomUUID())
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(count, sent.size)
            active.value = null
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(count, sent.size)
        }

    @Test
    fun `멈춘 snapshot 재전송은 생성 시각을 바꾸지 않고 유효시간 뒤 멈춘다`() =
        runTest {
            val reader = FakeRunSessionReader()
            reader.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val sent = mutableListOf<WatchRunDisplaySnapshot>()
            PhoneWatchDisplayPublisher(
                WatchMessageOutbox {
                    sent += it as WatchRunDisplaySnapshot
                    DomainResult.Success(Unit)
                },
                { currentTime * 1_000_000 },
                { WatchClockSync(0, 0) },
            ).start(reader, MutableStateFlow(WatchScenarios.RUN_ID), backgroundScope)
            runCurrent()
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(6, sent.size)
            assertTrue(sent.all { it.watchGeneratedAtNanos == 0L })
        }

    @Test
    fun `값이 고정된 일시정지도 최신 전송 시각으로 표시를 유지한다`() =
        runTest {
            val fixture = FakeRunSessionReader()
            fixture.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val snapshot = MutableStateFlow(fixture.snapshot.value!!.copy(state = RunSessionState.PAUSED))
            val reader =
                object : RunSessionReader by fixture {
                    override val snapshot = snapshot
                }
            val sent = mutableListOf<WatchRunDisplaySnapshot>()
            val active = MutableStateFlow<RunId?>(WatchScenarios.RUN_ID)
            PhoneWatchDisplayPublisher(
                WatchMessageOutbox {
                    sent += it as WatchRunDisplaySnapshot
                    DomainResult.Success(Unit)
                },
                { currentTime * 1_000_000 },
                { WatchClockSync(2_000_000_000, 0) },
            ).start(reader, active, backgroundScope)
            runCurrent()
            advanceTimeBy(12_000)
            runCurrent()
            assertEquals(13, sent.size)
            assertEquals(14_000_000_000L, sent.last().watchGeneratedAtNanos)
            assertTrue(sent.last().isFresh(currentTime * 1_000_000 + 2_000_000_000))
            assertTrue(sent.all { it.state == RunSessionState.PAUSED && it.elapsedMs == snapshot.value.elapsedMs })
            snapshot.value = snapshot.value.copy(state = RunSessionState.RUNNING)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(RunSessionState.RUNNING, sent.last().state)
            advanceTimeBy(7_000)
            runCurrent()
            assertEquals(13_000_000_000L + 2_000_000_000, sent.last().watchGeneratedAtNanos)
            assertEquals(19, sent.size)
            active.value = null
            runCurrent()
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(19, sent.size)
        }

    @Test
    fun `전송이 느려도 전송 시작 주기에 지연을 더하지 않는다`() =
        runTest {
            val reader = FakeRunSessionReader()
            reader.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val starts = mutableListOf<Long>()
            PhoneWatchDisplayPublisher(
                WatchMessageOutbox {
                    starts += currentTime
                    delay(900)
                    DomainResult.Success(Unit)
                },
                { currentTime * 1_000_000 },
                { WatchClockSync(0, 0) },
            ).start(reader, MutableStateFlow(WatchScenarios.RUN_ID), backgroundScope)
            runCurrent()
            advanceTimeBy(3_500)
            runCurrent()
            assertEquals(listOf(0L, 1_000L, 2_000L, 3_000L), starts)
        }

    @Test
    fun `전송 제한 시간을 넘겨도 다음 주기에 최신 값만 보낸다`() =
        runTest {
            val fixture = FakeRunSessionReader()
            fixture.start(WatchScenarios.RUN_ID, mode = RunMode.PHONE_WATCH)
            val snapshot = MutableStateFlow(fixture.snapshot.value)
            val reader =
                object : RunSessionReader by fixture {
                    override val snapshot = snapshot
                }
            val starts = mutableListOf<Long>()
            val sent = mutableListOf<WatchRunDisplaySnapshot>()
            var slow = true
            PhoneWatchDisplayPublisher(
                WatchMessageOutbox {
                    starts += currentTime
                    if (slow) delay(1_500)
                    sent += it as WatchRunDisplaySnapshot
                    DomainResult.Success(Unit)
                },
                { currentTime * 1_000_000 },
                { WatchClockSync(0, 0) },
            ).start(reader, MutableStateFlow(WatchScenarios.RUN_ID), backgroundScope)
            runCurrent()
            advanceTimeBy(2_500)
            runCurrent()
            assertTrue(sent.isEmpty())
            snapshot.value = snapshot.value!!.copy(distanceMeters = 200.0)
            slow = false
            advanceTimeBy(500)
            runCurrent()
            assertEquals(listOf(0L, 1_000L, 2_000L, 3_000L), starts)
            assertEquals(listOf(200.0), sent.map { it.distanceMeters })
        }

    @Test
    fun `목표 진행률은 남은 연속 시간 또는 거리이며 목표가 없으면 비운다`() =
        runTest {
            val reader = FakeRunSessionReader()
            reader.start(WatchScenarios.RUN_ID)
            val base = reader.snapshot.value!!
            assertNull(base.toWatchDisplay(1, 0).goalProgress)
            assertEquals(0.25, base.copy(continuousGoalMs = 100_000, remaining = Remaining.Time(75_000)).toWatchDisplay(1, 0).goalProgress)
            assertEquals(0.25, base.copy(distanceMeters = 250.0, remaining = Remaining.Distance(750.0)).toWatchDisplay(1, 0).goalProgress)
            assertEquals(1.0, base.copy(goalCompleted = true).toWatchDisplay(1, 0).goalProgress)
        }

    @Test
    fun `휴식 뒤 거리 링은 최신 목표 계약을 따르고 시간 늘리기는 남은 거리를 넘기지 않는다`() =
        runTest {
            val reader = FakeRunSessionReader()
            reader.start(WatchScenarios.RUN_ID)
            val base = reader.snapshot.value!!
            val hold =
                base.copy(
                    distanceMeters = 1250.0,
                    currentContinuousDistanceMeters = 250.0,
                    goalDistanceMeters = 1000.0,
                    remaining = Remaining.Distance(750.0),
                )
            assertEquals(0.25, hold.toWatchDisplay(1, 0).goalProgress)
            val extend = base.copy(continuousGoalMs = 100_000, remaining = Remaining.Time(75_000), remainingDistanceMeters = 500.0)
            assertEquals(0.25, extend.toWatchDisplay(1, 0).goalProgress)
            // 늘리기는 워치에서도 남은 시간만 보인다(2026-11-17, S15P31E104-685).
            assertEquals(null, extend.toWatchDisplay(1, 0).remainingMeters)
            assertEquals(750.0, hold.toWatchDisplay(1, 0).remainingMeters)
        }
}
