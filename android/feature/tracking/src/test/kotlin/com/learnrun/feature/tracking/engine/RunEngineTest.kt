package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

// T027: RunEngine 계산·멈춤·정책 연결·종료(fake clock, 재생 스트림).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineTest {
    private val track400 = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    @Test
    fun `기기 시각을 9시간 바꿔도 경과 시간과 점 순서가 그대로다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()

            h.replay(track400, toSecond = 120) { second -> if (second == 60L) h.clock.shiftWallClock(Duration.ofHours(9)) }

            val snapshot = h.holder.snapshot.value!!
            assertEquals(120_000L, snapshot.elapsedMs)
            val points = h.store.checkpoints.flatMap { it.second?.routePoints.orEmpty() }
            assertTrue(points.zipWithNext().all { (a, b) -> b.at.isAfter(a.at) && Duration.between(a.at, b.at) <= Duration.ofSeconds(1) })
        }

    @Test
    fun `수동 일시정지는 Pause(MANUAL)로 남고 그동안 이동 시간이 늘지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track400, toSecond = 30)
            h.engine.pause()
            h.idle(20)
            // 일시정지한 시간은 움직인 시간과 따로 보인다(019 FR-007).
            assertEquals(
                20_000L,
                h.holder.snapshot.value!!
                    .pausedForMs,
            )
            assertEquals(
                30_000L,
                h.holder.snapshot.value!!
                    .movingMs,
            )
            h.engine.resume()
            assertEquals(
                0L,
                h.holder.snapshot.value!!
                    .pausedForMs,
            )
            h.replay(track400, fromSecond = 51, toSecond = 60)

            val snapshot = h.holder.snapshot.value!!
            assertEquals(60_000L, snapshot.elapsedMs)
            assertEquals(40_000L, snapshot.movingMs)
            h.engine.finish(FinishReason.USER)
            val tracking = h.store.finished.single()
            assertEquals(listOf(PauseKind.MANUAL), tracking.pauses.map { it.kind })
            assertEquals(Duration.ofSeconds(20), Duration.between(tracking.pauses[0].startedAt, tracking.pauses[0].endedAt))
        }

    @Test
    fun `시간 축 남은 시간은 연속 구간 기준이고 달성 뒤 0이다`() =
        runTest(UnconfinedTestDispatcher()) {
            val oneMinute =
                TrackingStarts.stage(
                    Goal(Axis.DURATION, durationMs = 60_000),
                    RunKind.MAINTENANCE,
                    TrackReplaySource.DEFAULT_START,
                    TrackingStarts.RUN_ID,
                    TrackingStarts.TARGET_PACE,
                    RunMode.PHONE,
                    emptyList(),
                )
            val h = EngineHarness(oneMinute, backgroundScope, policy = KeepRecordingStagePolicy)
            h.engine.begin()
            h.replay(track400, toSecond = 20)
            assertEquals(
                Remaining.Time(40_000),
                h.holder.snapshot.value!!
                    .remaining,
            )
            // 달리기 화면 연속 구간 카드는 이 목표·지금 연속 값을 그대로 쓴다(테스트용 22분이 아니다).
            val streak = h.holder.snapshot.value!!
            assertEquals(60_000L, streak.continuousGoalMs)
            assertEquals(20_000L, streak.currentContinuousMs)
            h.engine.pause()
            h.engine.resume()
            assertEquals(
                Remaining.Time(60_000),
                h.holder.snapshot.value!!
                    .remaining,
            )

            h.replay(track400, fromSecond = 21, toSecond = 120)

            assertEquals(
                Remaining.Time(0),
                h.holder.snapshot.value!!
                    .remaining,
            )
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
            h.engine.finish(FinishReason.USER)
            val tracking = h.store.finished.single()
            assertNotNull(tracking.goalCompletedAt)
            assertEquals(true, tracking.completed)
            assertEquals(true, tracking.durationGoalAchieved)
        }

    @Test
    fun `거리 축은 남은 거리를 보여 준다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.distance5Km(), backgroundScope)
            h.engine.begin()
            h.replay(track400, toSecond = 420)

            val remaining =
                h.holder.snapshot.value!!
                    .remaining as Remaining.Distance
            assertEquals(4_000.0, remaining.meters, 40.0)
            // 목표 도달 카드가 목표 거리를 말할 수 있게 snapshot에 싣는다(S15P31E104-488).
            assertEquals(
                5_000.0,
                h.holder.snapshot.value!!
                    .goalDistanceMeters!!,
                0.0,
            )
            assertNull(
                h.holder.snapshot.value!!
                    .continuousGoalMs,
            )
            assertNull(
                h.store.checkpoints
                    .last()
                    .first.maxContinuousMovingMs,
            )
        }

    @Test
    fun `신호 대기 30초는 멈춤 플래그와 STOPPED_EXCLUDED 구간 1개를 남기고 정책에 멈춤 시간을 넘긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val policy = RecordingPolicy()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, policy = policy)
            h.engine.begin()
            var stoppedSeen = false
            val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)

            h.replay(track) {
                if (h.holder.snapshot.value
                        ?.stopped == true
                ) {
                    stoppedSeen = true
                }
            }
            h.engine.finish(FinishReason.USER)

            assertTrue(stoppedSeen)
            val stopped =
                h.store.finished
                    .single()
                    .segments
                    .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
            assertEquals(1, stopped.size)
            assertTrue(policy.ticks.maxOf { it.stoppedForMs } >= 25_000)
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted) && h.events.contains(RunEvent.StoppedExcludedEnded))
            assertTrue(h.samples.any { it.excludedReason == ExcludedReason.STOPPED_EXCLUDED && it.liveGap == null })
            // 멈춘 시간은 경과 시간에만 남고 움직인 시간에는 넣지 않는다(019 FR-007).
            val tracking = h.store.finished.single()
            assertTrue(tracking.elapsedMs - tracking.movingMs in 20_000L..30_000L, "${tracking.elapsedMs - tracking.movingMs}")
        }

    @Test
    fun `멈춘 동안 움직인 시간이 늘지 않고 다시 달리면 이어서 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val stoppedMoving = mutableSetOf<Long>()
            val stoppedFor = mutableListOf<Long>()
            var previous = 0L
            h.replay(TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)) {
                val snapshot = h.holder.snapshot.value ?: return@replay
                // 화면 타이머가 뒤로 가지 않는다.
                assertTrue(snapshot.movingMs >= previous)
                previous = snapshot.movingMs
                if (snapshot.stopped) {
                    stoppedMoving += snapshot.movingMs
                    stoppedFor += snapshot.stoppedForMs
                } else {
                    assertEquals(0L, snapshot.stoppedForMs)
                }
            }

            assertEquals(1, stoppedMoving.size)
            assertTrue(stoppedFor.zipWithNext().all { (a, b) -> b > a })
            val snapshot = h.holder.snapshot.value!!
            assertEquals(270_000L, snapshot.elapsedMs)
            assertTrue(snapshot.movingMs in 240_000L..250_000L, "${snapshot.movingMs}")
        }

    @Test
    fun `멈춘 채 일시정지하면 멈춤 구간을 닫고 일시정지 동안 멈춤 시간을 세지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val policy = RecordingPolicy()
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = policy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
            h.replay(track, toSecond = 135)
            assertTrue(
                h.holder.snapshot.value!!
                    .stopped,
            )
            val movingAtPause =
                h.holder.snapshot.value!!
                    .movingMs

            h.engine.pause()
            val ticksBefore = policy.ticks.size
            // 121초에 멈췄으니 예전에는 141초에 20초 멈춤으로 끝났다.
            h.idle(15)
            val paused = h.holder.snapshot.value!!
            assertEquals(false, paused.stopped)
            assertEquals(0L, paused.stoppedForMs)
            assertEquals(movingAtPause, paused.movingMs)
            assertTrue(policy.ticks.drop(ticksBefore).all { it.stoppedForMs == 0L && it.stoppedSince == null })

            h.engine.resume()
            h.replay(track, fromSecond = 151, toSecond = 270)
            h.engine.finish(FinishReason.USER)
            val stops =
                h.store.finished
                    .single()
                    .segments
                    .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
            assertTrue(stops.all { it.endedAt != null })
            assertEquals(
                h.store.finished
                    .single()
                    .pauses
                    .single()
                    .startedAt,
                stops.first().endedAt,
            )
        }

    @Test
    fun `측정 정책도 같은 멈춤 시간을 받는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val policy = RecordingPolicy()
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = policy)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S))

            assertTrue(policy.ticks.maxOf { it.stoppedForMs } >= 25_000)
            assertTrue(policy.ticks.any { it.stoppedSince != null })
        }

    @Test
    fun `1Hz 샘플에 liveGap·판정 제외 이유·정책 표시를 채운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, policy = RecordingPolicy(tag = "FAST:1"))
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.HILL_5PCT_1KM))

            val running = h.samples.drop(30)
            assertTrue(running.all { it.liveGap != null && it.liveGap!!.grade > 0.04 })
            assertTrue(running.all { it.policyTag == "FAST:1" && !it.excluded })
            h.engine.pause()
            h.idle(1)
            assertEquals(ExcludedReason.PAUSED_MANUAL, h.samples.last().excludedReason)
        }

    @Test
    fun `008 피로 신호를 정책 onExternalSignal로 넘긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val policy = RecordingPolicy()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, policy = policy)
            h.engine.begin()
            val signal =
                FatigueSignal(
                    Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000006")),
                    FatigueSignalKind.OVERLOAD,
                    TrackReplaySource.DEFAULT_START,
                    null,
                    listOf("PACE"),
                    emptyMap(),
                    false,
                    false,
                    "008-1",
                )

            h.engine.onFatigueSignal(signal)

            assertEquals(listOf(signal), policy.signals)
        }

    @Test
    fun `위치 서비스가 꺼지면 안내하고 LOCATION_OFF로 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track400, toSecond = 30)

            h.engine.onAvailability(LocationAvailability.OFF)

            assertEquals(listOf(TrackingPhrases.LOCATION_LOST), h.voice.requests.map { it.phraseKey })
            assertEquals(
                TrackingEndReason.LOCATION_OFF,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
            assertTrue(h.events.contains(RunEvent.LocationUnavailable))
            assertNull(h.holder.snapshot.value)
        }

    @Test
    fun `측정 정책이 종료를 정하면 확인 없이 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = RecordingPolicy(finishAtMovingMs = 45_000))
            h.engine.begin()

            h.replay(track400, toSecond = 120)

            assertEquals(true, h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(45_000L, tracking.movingMs)
            assertNull(tracking.completed)
            assertTrue(h.events.contains(RunEvent.Finishing(FinishReason.GOAL)))
        }

    @Test
    fun `시작 뒤 위치가 한 번도 오지 않으면 10초 뒤 신호 불량을 연다`() =
        runTest(UnconfinedTestDispatcher()) {
            val policy = RecordingPolicy()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, policy = policy)
            h.engine.begin()

            h.idle(12)

            assertTrue(
                h.holder.snapshot.value!!
                    .signalLost,
            )
            assertTrue(h.events.contains(RunEvent.SignalLost))
            assertTrue(policy.events.contains(RunEvent.SignalLost))
            h.engine.finish(FinishReason.USER)
            val lost =
                h.store.finished
                    .single()
                    .segments
                    .single { it.kind == TrackSegmentKind.SIGNAL_LOST }
            assertEquals(TrackReplaySource.DEFAULT_START, lost.startedAt)
        }

    @Test
    fun `종료를 확정하면 구독자가 없어도 결과로 보낼 runId가 남는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track400, toSecond = 30)

            h.engine.onAvailability(LocationAvailability.OFF)

            assertNull(h.holder.snapshot.value)
            assertEquals(TrackingStarts.RUN_ID, h.holder.finishedRun.value)
            h.holder.consumeFinished(TrackingStarts.RUN_ID)
            assertNull(h.holder.finishedRun.value)
        }

    @Test
    fun `시작 실패로 닫은 run은 결과 화면으로 보내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()

            h.engine.finish(FinishReason.START_FAILED)

            assertTrue(h.engine.finished)
            assertNull(h.holder.finishedRun.value)
        }
}
