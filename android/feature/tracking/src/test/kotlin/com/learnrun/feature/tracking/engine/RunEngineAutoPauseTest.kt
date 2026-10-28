package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

// T072: 자동 일시정지 켜짐·꺼짐, 걷기 보호, 연속 구간, 일시정지 방치 알림·자동 종료(FR-029~032, FR-038).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineAutoPauseTest {
    private val signalWait = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)

    @Test
    fun `자동 일시정지가 켜져 있으면 신호 대기는 Pause(AUTO) 1개와 신호음 2회이고 이동 시간이 그만큼 준다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(listOf(PauseKind.AUTO), tracking.pauses.map { it.kind })
            assertTrue(tracking.segments.none { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertEquals(2, h.tones)
            val paused = Duration.between(tracking.pauses[0].startedAt, tracking.pauses[0].endedAt).toMillis()
            assertTrue(paused in 27_000L..31_000L, "일시정지 ${paused}ms")
            // 이동 시간은 경과 시간에서 일시정지만 뺀 값과 같아야 한다. 재개 틱의 dt를 또 더하면 1초까지 어긋난다.
            assertEquals(tracking.elapsedMs - paused, tracking.movingMs)
        }

    @Test
    fun `자동 재개 틱에서 이동 시간은 다시 움직인 시각부터 그 틱까지만 늘어난다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            // beforeTick(second)은 second초 틱 전에 불리므로 snapshot은 (second − 1)초 틱의 값이다.
            var beforeResume: Long? = null
            var atResume: Long? = null
            var resumeTickSecond: Long? = null
            h.replay(signalWait) { second ->
                if (resumeTickSecond != null) return@replay
                val moving =
                    h.holder.snapshot.value!!
                        .movingMs
                if (h.events.contains(RunEvent.Resumed)) {
                    atResume = moving
                    resumeTickSecond = second - 1
                } else {
                    beforeResume = moving
                }
            }
            h.engine.finish(FinishReason.USER)

            val resumedAt =
                h.store.finished
                    .single()
                    .pauses
                    .single()
                    .endedAt!!
            val resumeTickWall = TrackReplaySource.DEFAULT_START.plusSeconds(resumeTickSecond!!)
            assertEquals(Duration.between(resumedAt, resumeTickWall).toMillis(), atResume!! - beforeResume!!)
        }

    @Test
    fun `자동 일시정지 진입과 재개는 그 틱에 바로 중간 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            var pausedChecked = false
            var resumedChecked = false
            h.replay(signalWait) {
                // beforeTick은 다음 틱 전에 불리므로 직전 틱의 저장 결과를 본다.
                if (!pausedChecked && h.events.any { it is RunEvent.Paused }) {
                    assertEquals(RunSessionState.PAUSED, h.store.row!!.state)
                    assertEquals(PauseKind.AUTO, h.store.row!!.pauseKind)
                    assertEquals(
                        h.holder.snapshot.value!!
                            .movingMs,
                        h.store.row!!.movingMs,
                    )
                    pausedChecked = true
                }
                if (!resumedChecked && h.events.contains(RunEvent.Resumed)) {
                    assertEquals(RunSessionState.RUNNING, h.store.row!!.state)
                    assertEquals(null, h.store.row!!.pauseKind)
                    assertEquals(
                        h.holder.snapshot.value!!
                            .movingMs,
                        h.store.row!!.movingMs,
                    )
                    resumedChecked = true
                }
            }
            assertTrue(pausedChecked && resumedChecked)
        }

    @Test
    fun `자동 일시정지가 걸리는 틱에 수동 일시정지를 눌러도 Pause는 1개다`() =
        runTest(UnconfinedTestDispatcher()) {
            val pauseSecond = firstSecondOf { it is RunEvent.Paused }
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            // 그 초의 tick 전에 pause()가 먼저 advance()를 돌려 같은 틱에 자동 일시정지가 걸린다.
            h.replay(signalWait) { second -> if (second == pauseSecond) h.engine.pause() }

            assertEquals(1, h.events.count { it is RunEvent.Paused })
            h.engine.finish(FinishReason.USER)
            assertEquals(
                1,
                h.store.finished
                    .single()
                    .pauses.size,
            )
        }

    @Test
    fun `자동 재개가 걸리는 틱에 수동 재개를 눌러도 Resumed는 한 번이다`() =
        runTest(UnconfinedTestDispatcher()) {
            val resumeSecond = firstSecondOf { it == RunEvent.Resumed }
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait) { second -> if (second == resumeSecond) h.engine.resume() }

            assertEquals(1, h.events.count { it == RunEvent.Resumed })
            assertEquals(2, h.tones)
            h.engine.finish(FinishReason.USER)
            val tracking = h.store.finished.single()
            val paused = Duration.between(tracking.pauses.single().startedAt, tracking.pauses.single().endedAt).toMillis()
            assertEquals(tracking.elapsedMs - paused, tracking.movingMs)
        }

    // 같은 재생을 한 번 돌려 [match] 이벤트가 처음 나오는 tick의 초를 찾는다. 재생은 결정적이다.
    private suspend fun kotlinx.coroutines.test.TestScope.firstSecondOf(match: (RunEvent) -> Boolean): Long {
        val probe = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
        probe.engine.begin()
        var found: Long? = null
        probe.replay(signalWait) { second -> if (found == null && probe.events.any(match)) found = second - 1 }
        return found!!
    }

    @Test
    fun `자동 일시정지 직후 종료해도 최대 연속 이동 시간은 이동 시간을 넘지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val pauseSecond = firstSecondOf { it is RunEvent.Paused }
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait, toSecond = pauseSecond + 4)
            // FakeRunSessionStore.finish가 001 Tracking.validate()를 통과하는지 같이 본다.
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(PauseKind.AUTO, tracking.pauses.single().kind)
            // 멈춤 판정 동안 더했던 시간을 이동 시간에서 거슬러 뺐으니 연속 구간에서도 빠져야 한다. 구간이 하나라 둘이 같다.
            assertEquals(tracking.movingMs, tracking.maxContinuousMovingMs)
        }

    @Test
    fun `자동 일시정지가 꺼져 있으면 경과 시간은 그대로 가고 STOPPED_EXCLUDED 1개다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = false), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(1, tracking.segments.count { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertEquals(0, h.tones)
        }

    @Test
    fun `4kmh로 2분 걸으면 일시정지가 0회다`() =
        runTest(UnconfinedTestDispatcher()) {
            val walk =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(60, 2.5, 0.0), TrackReplaySource.Leg(120, 4.0 / 3.6, 0.0, spm = 110.0)),
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(walk)

            assertTrue(h.events.none { it is RunEvent.Paused })
        }

    @Test
    fun `멈추면 연속 구간이 끊긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            // 앞 120초와 뒤 120초 가운데 긴 쪽이 최대 연속이다.
            assertTrue(tracking.maxContinuousMovingMs!! in 110_000L..125_000L, "최대 연속 ${tracking.maxContinuousMovingMs}")
        }

    @Test
    fun `일시정지 30분이면 끝낼지 한 번 묻고 30분 더 지나면 일시정지 시작을 끝으로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            val pausedAt = h.store.row!!.pausedAt!!

            h.idle(30 * 60)
            assertEquals(1, h.pauseLongNotices)
            assertEquals(
                RunSessionState.PAUSED,
                h.holder.snapshot.value!!
                    .state,
            )
            h.idle(30 * 60)

            val tracking = h.store.finished.single()
            assertEquals(1, h.pauseLongNotices)
            assertEquals(TrackingEndReason.PAUSE_TIMEOUT, tracking.trackingEndReason)
            assertEquals(pausedAt, tracking.endedAt)
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(60_000L, tracking.elapsedMs)
            assertTrue(h.events.contains(RunEvent.Finishing(FinishReason.PAUSE_TIMEOUT)))
            // 이미 끝난 달리기를 두고 끝낼지 묻는 알림이 남지 않는다.
            assertEquals(1, h.pauseLongDismissals)
        }

    @Test
    fun `일시정지 30분 알림 뒤 재개하면 알림을 지운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            h.idle(30 * 60)
            assertEquals(1, h.pauseLongNotices)
            assertEquals(0, h.pauseLongDismissals)

            h.engine.resume()
            assertEquals(1, h.pauseLongDismissals)
            h.engine.finish(FinishReason.USER)
            assertEquals(1, h.pauseLongDismissals)
        }

    @Test
    fun `알림을 띄우지 않았으면 재개·종료 때 지우지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            h.idle(60)
            h.engine.resume()
            h.engine.finish(FinishReason.USER)
            assertEquals(0, h.pauseLongDismissals)
        }

    @Test
    fun `측정은 자동 일시정지가 켜져 있어도 일시정지하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(autoPause = true), backgroundScope, policy = RecordingPolicy())
            h.engine.begin()
            h.replay(signalWait)

            assertTrue(h.events.none { it is RunEvent.Paused })
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
        }
}
