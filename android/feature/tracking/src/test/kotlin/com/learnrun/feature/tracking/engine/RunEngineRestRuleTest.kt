package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.HoldRestLimit
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 멈춤·일시정지 때 남은 시간을 처음부터 다시 세지 않는다(FR-038, 2026-11-12).
 * 늘리기는 이어 세고, 버티기는 30초 쉬면 자동 종료한다(FR-044).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineRestRuleTest {
    private val tenMinutes = 10 * 60_000L

    private fun request(
        kind: JourneyKind,
        goal: Goal,
    ) = TrackingStarts.distance5Km().let {
        it.copy(
            goalSnapshot = it.goalSnapshot!!.copy(goal = goal),
            startSnapshot =
                it.startSnapshot!!.copy(
                    axis = goal.axis,
                    journeyId = TrackingStarts.LADDER_ID,
                    journeyKind = kind,
                    stageRuleVersion = "stage-2.0.0",
                    targetDistanceMeters = goal.distanceMeters,
                ),
        )
    }

    private fun extend() = request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = tenMinutes, distanceMeters = 5_000.0))

    private fun holdTime() = request(JourneyKind.HOLD, Goal(Axis.DURATION, durationMs = tenMinutes))

    /** 60초 달리고 [stopSeconds]초 서 있다가 60초 더 달린다. */
    private fun runStopRun(stopSeconds: Int): ReplayTrack =
        TrackReplaySource.legs(
            ReplayStream.SIGNAL_WAIT_30S,
            listOf(
                TrackReplaySource.Leg(60, 2.5, 90.0),
                TrackReplaySource.Leg(stopSeconds, 0.0, 90.0, spm = 0.0),
                TrackReplaySource.Leg(60, 2.5, 90.0),
            ),
            jitterMeters = 1.0,
        )

    private fun EngineHarness.remainingMs(): Long = (holder.snapshot.value!!.remaining as Remaining.Time).ms

    private fun EngineHarness.spokenKeys(): List<String> = voice.requests.map { it.phraseKey }

    @Test
    fun `늘리기는 멈췄다 다시 달려도 남은 시간이 처음으로 돌아가지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(), backgroundScope)
            h.engine.begin()
            val whileStopped = mutableListOf<Long>()

            h.replay(runStopRun(stopSeconds = 40)) {
                if (h.holder.snapshot.value
                        ?.stopped == true
                ) {
                    whileStopped += h.remainingMs()
                }
            }

            // 멈춘 동안 남은 시간은 그대로 머문다. 멈추기 전 60초를 달렸으니 9분 근처다.
            assertTrue(whileStopped.isNotEmpty())
            assertTrue(whileStopped.all { it in 535_000L..545_000L }, "멈춘 동안 남은 시간 $whileStopped")
            assertEquals(1, whileStopped.distinct().size)
            // 다시 60초를 달려 8분 근처까지 이어서 줄었다.
            assertTrue(h.remainingMs() in 475_000L..485_000L, "남은 시간 ${h.remainingMs()}")
            assertFalse(h.engine.finished)
            assertTrue(h.restAlerts.isEmpty())
            assertNull(
                h.holder.snapshot.value!!
                    .restRemainingMs,
            )
        }

    @Test
    fun `늘리기는 멈춘 시간을 뺀 이동 시간이 고정 시간을 채우면 완료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h =
                EngineHarness(
                    request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 100_000, distanceMeters = 5_000.0)),
                    backgroundScope,
                )
            h.engine.begin()

            h.replay(runStopRun(stopSeconds = 40))

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            // 60초 달리고 40초 선 뒤 40초를 더 달린 때다. 선 시간은 넣지 않는다.
            val completedAfter =
                java.time.Duration
                    .between(TrackReplaySource.DEFAULT_START, tracking.goalCompletedAt)
                    .seconds
            assertTrue(completedAfter in 138L..143L, "완료 시각 ${completedAfter}초")
        }

    @Test
    fun `늘리기는 일시정지했다 재개해도 남은 시간을 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(), backgroundScope)
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.engine.begin()
            h.replay(track, toSecond = 60)
            val before = h.remainingMs()

            h.engine.pause()
            h.idle(120)
            assertEquals(before, h.remainingMs())
            assertFalse(h.engine.finished)
            h.engine.resume()
            h.replay(track, fromSecond = 181, toSecond = 240)

            assertEquals(before - 60_000, h.remainingMs())
            assertTrue(h.restAlerts.isEmpty())
            assertTrue(h.spokenKeys().none { it == TrackingPhrases.HOLD_REST_WARNING })
        }

    @Test
    fun `버티기는 30초 안에 다시 달리면 끊지 않고 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(holdTime(), backgroundScope)
            h.engine.begin()
            val restRemaining = mutableListOf<Long>()

            h.replay(runStopRun(stopSeconds = 20)) {
                h.holder.snapshot.value
                    ?.restRemainingMs
                    ?.let { restRemaining += it }
            }

            assertFalse(h.engine.finished)
            assertTrue(h.remainingMs() in 475_000L..485_000L, "남은 시간 ${h.remainingMs()}")
            // 멈춤이 감지되자마자 한 번 알리고, 5초가 남기 전에 다시 달려 숫자는 읽지 않는다.
            assertEquals(listOf<HoldRestLimit.Alert>(HoldRestLimit.Alert.Started), h.restAlerts)
            assertEquals(1, h.spokenKeys().count { it == TrackingPhrases.HOLD_REST_WARNING })
            assertTrue(h.spokenKeys().none { it.startsWith("goal.countdown.") }, "안내 ${h.spokenKeys()}")
            // 쉬는 동안에는 자동 종료까지 남은 시간이 줄어들고, 다시 달리면 사라진다.
            assertTrue(restRemaining.isNotEmpty())
            assertEquals(restRemaining.sortedDescending(), restRemaining)
            assertTrue(restRemaining.first() in 24_000L..27_000L, "쉬는 동안 남은 시간 $restRemaining")
            assertNull(
                h.holder.snapshot.value!!
                    .restRemainingMs,
            )
        }

    @Test
    fun `버티기는 30초 넘게 멈추면 알리고 숫자를 센 뒤 STOP으로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(holdTime(), backgroundScope)
            h.engine.begin()

            h.replay(runStopRun(stopSeconds = 60))

            assertTrue(h.engine.finished)
            assertEquals(
                listOf(
                    HoldRestLimit.Alert.Started,
                    HoldRestLimit.Alert.Countdown(5),
                    HoldRestLimit.Alert.Countdown(4),
                    HoldRestLimit.Alert.Countdown(3),
                    HoldRestLimit.Alert.Countdown(2),
                    HoldRestLimit.Alert.Countdown(1),
                    HoldRestLimit.Alert.TimedOut,
                ),
                h.restAlerts,
            )
            assertEquals(
                listOf(
                    TrackingPhrases.HOLD_REST_WARNING,
                ) + (5 downTo 1).map(TrackingPhrases::countdown) + TrackingPhrases.HOLD_REST_TIMEOUT,
                h.spokenKeys().filter { it.startsWith("rest.") || it.startsWith("goal.countdown.") },
            )
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.STOP, tracking.trackingEndReason)
            assertEquals(false, tracking.completed)
            assertTrue(h.events.contains(RunEvent.Finishing(FinishReason.STOP)))
            // 멈춘 시각부터 30초 뒤에 끝난다. 멈춘 구간은 판정 제외로 남는다.
            val stopped = tracking.segments.single { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
            val restedSeconds =
                java.time.Duration
                    .between(stopped.startedAt, tracking.endedAt)
                    .seconds
            assertTrue(restedSeconds in 30L..31L, "쉰 시간 ${restedSeconds}초")
            assertTrue(tracking.maxContinuousMovingMs!! in 55_000L..65_000L, "최대 연속 ${tracking.maxContinuousMovingMs}")
        }

    @Test
    fun `버티기는 30초 직전에 다시 달리기 시작하면 재개 확인을 기다리고 끝내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(holdTime(), backgroundScope)
            h.engine.begin()

            // 28초 서 있다가 출발한다. 재개 확정(3초)은 30초를 넘긴 뒤에 난다.
            h.replay(runStopRun(stopSeconds = 28))

            assertFalse(h.engine.finished)
            assertTrue(h.restAlerts.none { it == HoldRestLimit.Alert.TimedOut })
            assertTrue(h.remainingMs() in 475_000L..487_000L, "남은 시간 ${h.remainingMs()}")
        }

    @Test
    fun `버티기는 일시정지가 30초 이어지면 일시정지 시작을 끝으로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(holdTime(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            val pausedAt = h.store.row!!.pausedAt!!

            h.idle(29)
            assertFalse(h.engine.finished)
            assertEquals(
                RunSessionState.PAUSED,
                h.holder.snapshot.value!!
                    .state,
            )
            assertEquals(
                1_000L,
                h.holder.snapshot.value!!
                    .restRemainingMs,
            )
            h.idle(1)

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.PAUSE_TIMEOUT, tracking.trackingEndReason)
            assertEquals(pausedAt, tracking.endedAt)
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(60_000L, tracking.elapsedMs)
            assertEquals(false, tracking.completed)
            assertEquals(HoldRestLimit.Alert.Started, h.restAlerts.first())
            assertEquals(HoldRestLimit.Alert.TimedOut, h.restAlerts.last())
            assertEquals(
                (5 downTo 1).map { HoldRestLimit.Alert.Countdown(it) },
                h.restAlerts.filterIsInstance<HoldRestLimit.Alert.Countdown>(),
            )
            // 버티기는 30초에 먼저 끝나므로 30분 방치 알림은 띄우지 않는다.
            assertEquals(0, h.pauseLongNotices)
        }

    @Test
    fun `버티기는 일시정지했다 30초 안에 재개하면 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(holdTime(), backgroundScope)
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.engine.begin()
            h.replay(track, toSecond = 60)
            val before = h.remainingMs()

            h.engine.pause()
            h.idle(20)
            h.engine.resume()
            h.replay(track, fromSecond = 81, toSecond = 140)

            assertFalse(h.engine.finished)
            assertEquals(before - 60_000, h.remainingMs())
            assertEquals(listOf<HoldRestLimit.Alert>(HoldRestLimit.Alert.Started), h.restAlerts)
            assertNull(
                h.holder.snapshot.value!!
                    .restRemainingMs,
            )
        }

    @Test
    fun `거리 버티기는 30초 안에 다시 달리면 연속 거리를 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 3_000.0)), backgroundScope)
            h.engine.begin()

            h.replay(runStopRun(stopSeconds = 20))

            assertFalse(h.engine.finished)
            val snapshot = h.holder.snapshot.value!!
            // 앞뒤 60초씩 2.5m/s로 달렸다. 멈춤 확인 전후로 보류한 거리만 빠진다.
            assertNotNull(snapshot.currentContinuousDistanceMeters)
            assertTrue(snapshot.currentContinuousDistanceMeters!! > 250.0, "연속 거리 ${snapshot.currentContinuousDistanceMeters}")
            assertEquals(snapshot.currentContinuousDistanceMeters, snapshot.maxContinuousDistanceMeters)
        }

    @Test
    fun `여정 종류가 없는 이전 시작 조건은 쉬는 시간 제한 없이 종전대로 구간을 끊는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()

            h.replay(runStopRun(stopSeconds = 60))

            assertFalse(h.engine.finished)
            assertTrue(h.restAlerts.isEmpty())
            assertNull(
                h.holder.snapshot.value!!
                    .restRemainingMs,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .currentContinuousMs!! in 50_000L..62_000L,
            )
        }
}
