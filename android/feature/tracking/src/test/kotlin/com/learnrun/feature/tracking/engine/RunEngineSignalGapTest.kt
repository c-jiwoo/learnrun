package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * S15P31E104-602: 터널처럼 위치가 끊기거나 드문드문·부정확하게 들어와도 멈춤 표시가 깜빡이지 않고,
 * 이동 시간이 멈췄다가 몰아서 늘지 않으며, 버티기·첫 측정이 카운트다운 없이 바로 끝나지 않는다.
 * 끊긴 동안 달리던 중이면 이동 시간은 계속 늘고, 끊긴 사이 거리는 메우지 않는다(006 FR-007).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineSignalGapTest {
    private val run = 2.5

    /** 60초 달리고, 60초에 선 점 하나, [gapSeconds]초 동안 위치 없음, 다시 선 점 하나를 받은 뒤 60초 더 달린다. */
    private fun stillPointsAroundGap(gapSeconds: Int): ReplayTrack =
        TrackReplaySource.legs(
            ReplayStream.SIGNAL_WAIT_30S,
            listOf(
                TrackReplaySource.Leg(60, run, 90.0),
                TrackReplaySource.Leg(gapSeconds + 1, 0.0, 90.0, spm = 0.0),
                TrackReplaySource.Leg(60, run, 90.0),
            ),
            gapSeconds = 61 until 60 + gapSeconds,
        )

    private fun holdTime() =
        TrackingStarts.distance5Km().let {
            val goal = Goal(Axis.DURATION, durationMs = 10 * 60_000L)
            it.copy(
                goalSnapshot = it.goalSnapshot!!.copy(goal = goal),
                startSnapshot =
                    it.startSnapshot!!.copy(
                        axis = goal.axis,
                        journeyId = TrackingStarts.LADDER_ID,
                        journeyKind = JourneyKind.HOLD,
                        stageRuleVersion = "stage-2.0.0",
                        targetDistanceMeters = goal.distanceMeters,
                    ),
            )
        }

    private fun EngineHarness.stoppedSeen(): Boolean = holder.snapshot.value?.stopped == true

    private fun EngineHarness.movingNow(): Long = requireNotNull(holder.snapshot.value).movingMs

    @Test
    fun `위치가 60초 끊겨도 달리던 중이면 이동 시간은 그만큼 늘고 멈춤으로 바뀌지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val tunnel =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(180, run, 90.0)),
                    gapSeconds = 60 until 120,
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val moving = mutableMapOf<Long, Long>()
            var stopped = false
            h.replay(tunnel) { second ->
                moving[second] = h.movingNow()
                stopped = stopped || h.stoppedSeen()
            }

            assertTrue(h.events.contains(RunEvent.SignalLost))
            assertFalse(stopped)
            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
            // 끊긴 60초 동안 초마다 1초씩 늘고, 신호가 돌아와도 몰아서 늘지 않는다.
            assertEquals(60_000L, moving.getValue(120) - moving.getValue(60))
            (61L..179L).forEach { assertEquals(1_000L, moving.getValue(it) - moving.getValue(it - 1), "${it}초") }
        }

    @Test
    fun `신호 불량이 열린 순간의 움직인 시간을 끊긴 동안 고정해 싣고 돌아오면 비운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val tunnel =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(180, run, 90.0)),
                    gapSeconds = 60 until 120,
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val frozen = mutableMapOf<Long, Long?>()
            val moving = mutableMapOf<Long, Long>()
            h.replay(tunnel) { second ->
                val snapshot = requireNotNull(h.holder.snapshot.value)
                frozen[second] = snapshot.signalLostAtMovingMs
                moving[second] = snapshot.movingMs
            }

            // 마지막 점이 59초라 70초 tick에 신호 불량이 열린다. 그때까지 움직인 시간은 69초다.
            val lostSeconds = frozen.filterValues { it != null }.keys
            assertEquals(69_000L, frozen.getValue(lostSeconds.min()))
            assertEquals(setOf(69_000L), lostSeconds.map { frozen.getValue(it) }.toSet())
            assertTrue(moving.getValue(lostSeconds.max()) > 100_000L)
            assertEquals(null, frozen.getValue(179))
            assertEquals(null, frozen.getValue(60))
        }

    @Test
    fun `끊긴 앞뒤의 선 점 둘이 공백까지 멈춤으로 확정하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 신호 불량(10초)이 열리기 전의 짧은 공백. 예전에는 68초에 61초부터의 멈춤으로 확정했다가 다시 달리면 풀렸다.
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            var stopped = false
            h.replay(stillPointsAroundGap(gapSeconds = 8)) { stopped = stopped || h.stoppedSeen() }

            assertFalse(stopped)
            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
        }

    @Test
    fun `정확도가 나쁜 점의 속도 0으로는 멈추지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val clean =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(
                        TrackReplaySource.Leg(60, run, 90.0),
                        TrackReplaySource.Leg(60, 0.0, 90.0),
                        TrackReplaySource.Leg(60, run, 90.0),
                    ),
                )
            // 가운데 60초는 정확도 40m에 속도 0인 점만 온다. 걸음은 계속 잡힌다.
            val noisy =
                ReplayTrack(
                    stream = clean.stream,
                    durationMs = clean.durationMs,
                    fixes =
                        clean.fixes.map {
                            if (it.elapsedRealtimeNanos / EngineHarness.SECOND in 60L until 120L) it.copy(accuracyMeters = 40.0) else it
                        },
                    steps = clean.steps,
                    pressure = clean.pressure,
                    weather = clean.weather,
                    expectedDistanceMeters = clean.expectedDistanceMeters,
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val moving = mutableMapOf<Long, Long>()
            var stopped = false
            h.replay(noisy) { second ->
                moving[second] = h.movingNow()
                stopped = stopped || h.stoppedSeen()
            }

            assertFalse(stopped)
            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
            assertEquals(60_000L, moving.getValue(120) - moving.getValue(60))
        }

    @Test
    fun `버티기는 끊긴 앞뒤의 선 점으로 30초 넘게 쉰 것으로 보고 바로 끝내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 예전에는 100초에 61초부터의 멈춤으로 확정해 쉰 시간이 이미 30초를 넘어 알림·숫자 없이 끝났다.
            val h = EngineHarness(holdTime(), backgroundScope)
            h.engine.begin()
            h.replay(stillPointsAroundGap(gapSeconds = 40))

            assertFalse(h.engine.finished)
            assertEquals(emptyList<Any>(), h.restAlerts)
            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
        }

    @Test
    fun `첫 측정은 끊긴 앞뒤의 선 점으로 20초 멈춤 종료를 바로 내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            h.replay(stillPointsAroundGap(gapSeconds = 25))

            assertFalse(h.engine.finished)
            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
        }
}
