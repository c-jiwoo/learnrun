package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T223: 목표 절반 안내와 마지막 10초 카운트다운(006 FR-043).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineGoalCueTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
    private val countdownKeys = (TrackingPhrases.COUNTDOWN_FROM downTo 1).map(TrackingPhrases::countdown)
    private val goalCueKeys = countdownKeys.toSet() + TrackingPhrases.GOAL_HALF + TrackingPhrases.GOAL_COMPLETED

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

    private fun extend(durationMs: Long) =
        request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = durationMs, distanceMeters = 5000.0))

    // 남은 숫자를 큰 수부터 건너뛰지 않고 1까지 읽은 뒤 목표 달성을 알렸는지 본다. 시작 숫자는 그때 남은 시간에 따라 다르다.
    private fun assertCountsDownToGoal(cues: List<String>) {
        assertEquals(TrackingPhrases.GOAL_COMPLETED, cues.lastOrNull(), cues.toString())
        val numbers = cues.dropLast(1)
        assertTrue(numbers.isNotEmpty(), cues.toString())
        assertEquals(countdownKeys.takeLast(numbers.size), numbers)
    }

    // 초마다 새로 나온 음성 요청 키.
    private suspend fun EngineHarness.keysBySecond(
        fromSecond: Long,
        toSecond: Long,
        stream: com.learnrun.core.fixtures.tracking.ReplayTrack = track,
    ): Map<Long, List<String>> =
        (fromSecond..toSecond).associateWith { second ->
            val before = voice.requests.size
            replay(stream, fromSecond = second, toSecond = second)
            voice.requests.drop(before).map { it.phraseKey }
        }

    @Test
    fun `시간 고정 60초는 30초에 절반을 한 번, 50초부터 10에서 1까지 숫자를 한 번씩 읽고 60초에 목표 달성을 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(60_000), backgroundScope)
            h.engine.begin()
            val keys = h.keysBySecond(1, 70)

            assertEquals(listOf(TrackingPhrases.GOAL_HALF), keys.getValue(30).filter { it in goalCueKeys })
            (50L..59L).forEachIndexed { index, second ->
                assertEquals(listOf(countdownKeys[index]), keys.getValue(second).filter { it in goalCueKeys }, "$second")
            }
            assertEquals(listOf(TrackingPhrases.GOAL_COMPLETED), keys.getValue(60).filter { it in goalCueKeys })
            assertEquals(
                listOf(TrackingPhrases.GOAL_HALF) + countdownKeys + TrackingPhrases.GOAL_COMPLETED,
                h.voice.requests
                    .map { it.phraseKey }
                    .filter { it in goalCueKeys },
            )
            val half = h.voice.requests.single { it.phraseKey == TrackingPhrases.GOAL_HALF }
            assertEquals(mapOf("remaining" to "30초"), half.args)
        }

    @Test
    fun `남은 시간이 초 경계와 어긋나면 숫자가 바뀌는 순간에 엔진을 깨워 읽는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(60_500), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 50)
            assertTrue(h.voice.requests.none { it.phraseKey in countdownKeys })

            // 남은 10.5초. 화면이 00:10으로 바뀌는 0.5초 뒤에 깨운다.
            assertEquals(500L, h.engine.nextWakeDelayMs())
            h.clock.advanceMs(500)
            h.engine.wake()
            assertEquals(
                TrackingPhrases.countdown(10),
                h.voice.requests
                    .last()
                    .phraseKey,
            )

            h.replay(track, fromSecond = 51, toSecond = 51)
            assertTrue(h.voice.requests.none { it.phraseKey == TrackingPhrases.countdown(9) })
            assertEquals(500L, h.engine.nextWakeDelayMs())
        }

    @Test
    fun `일시정지하면 남은 숫자를 읽지 않고 다시 달리면 남은 시간에 맞춰 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(60_000), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 55)
            val last = h.voice.requests.last()
            assertEquals(TrackingPhrases.countdown(5), last.phraseKey)
            assertTrue(last.isStillValid!!())

            h.engine.pause()
            assertFalse(last.isStillValid!!())
            assertEquals(null, h.engine.nextWakeDelayMs())
            val before = h.voice.requests.size
            h.idle(5)
            // 일시정지 동안에는 숫자를 읽지 않는다.
            assertTrue(
                h.voice.requests
                    .drop(before)
                    .none { it.phraseKey in goalCueKeys },
            )
            h.engine.resume()
            h.replay(track, fromSecond = 61, toSecond = 80)

            // 2026-11-12: 늘리기는 일시정지에서 끊지 않는다. 남은 5초를 이어 세고 목표 달성으로 끝난다(FR-038·FR-043).
            val cues =
                h.voice.requests
                    .drop(before)
                    .map { it.phraseKey }
                    .filter { it in goalCueKeys }
            assertCountsDownToGoal(cues)
            assertTrue(cues.size <= 6, cues.toString())
            assertTrue(h.engine.finished)
        }

    @Test
    fun `카운트다운 13초 전부터는 1km 구간 안내를 새로 내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val probe = EngineHarness(extend(30 * 60_000L), backgroundScope)
            probe.engine.begin()
            val splitSecond =
                probe
                    .keysBySecond(1, track.durationMs / 1_000)
                    .entries
                    .first { TrackingPhrases.SPLIT_KM in it.value }
                    .key

            val h = EngineHarness(extend((splitSecond + 5) * 1_000), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = splitSecond + 5)

            assertTrue(h.voice.requests.none { it.phraseKey == TrackingPhrases.SPLIT_KM })
            assertTrue(h.voice.requests.any { it.phraseKey == TrackingPhrases.countdown(1) })
            assertTrue(h.voice.requests.any { it.phraseKey == TrackingPhrases.GOAL_COMPLETED })
        }

    @Test
    fun `이어 달리기로 복원해도 이미 넘은 절반은 다시 알리지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = extend(60_000)
            val h = EngineHarness(req, backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 40)
            assertEquals(1, h.voice.requests.count { it.phraseKey == TrackingPhrases.GOAL_HALF })

            val restored = EngineHarness(req, backgroundScope, session = h.store.row!!, clock = h.clock)
            restored.engine.resumeAfterGap(1_000)
            restored.replay(track, fromSecond = 42, toSecond = 90)

            assertTrue(restored.voice.requests.none { it.phraseKey == TrackingPhrases.GOAL_HALF })
        }

    @Test
    fun `거리 버티기는 연속 거리 절반에서 한 번 알리고 숫자 카운트다운은 하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0)), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 60)

            val half = h.voice.requests.single { it.phraseKey == TrackingPhrases.GOAL_HALF }
            assertTrue(half.args.getValue("remaining").endsWith("미터"), half.args.toString())
            assertTrue(h.voice.requests.none { it.phraseKey in countdownKeys })
            assertTrue(h.voice.requests.any { it.phraseKey == TrackingPhrases.GOAL_COMPLETED })
        }

    @Test
    fun `멈춤이 감지되면 남은 숫자를 읽지 않고 다시 달리면 남은 시간에 맞춰 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val wait = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
            // 같은 기록을 긴 목표로 돌려 멈춤 직전 연속 시간을 찾는다.
            val probe = EngineHarness(extend(30 * 60_000L), backgroundScope)
            probe.engine.begin()
            var stopSecond = 0L
            var continuousBeforeStop = 0L
            for (second in 1L..wait.durationMs / 1_000) {
                val before =
                    probe.holder.snapshot.value!!
                        .currentContinuousMs ?: 0L
                probe.replay(wait, fromSecond = second, toSecond = second)
                if (probe.holder.snapshot.value!!
                        .stopped
                ) {
                    stopSecond = second
                    continuousBeforeStop = before
                    break
                }
            }
            assertTrue(stopSecond > 0 && continuousBeforeStop > 10_000, "$stopSecond $continuousBeforeStop")

            // 멈춤 직전 남은 시간이 5초가 되게 목표를 잡는다.
            val goalMs = continuousBeforeStop + 5_000
            val h = EngineHarness(extend(goalMs), backgroundScope)
            h.engine.begin()
            val beforeStop =
                h
                    .keysBySecond(
                        1,
                        stopSecond - 1,
                        wait,
                    ).values
                    .flatten()
                    .filter { it in goalCueKeys - TrackingPhrases.GOAL_HALF }
            assertEquals(countdownKeys.take(6), beforeStop)

            // 2026-11-12: 멈춤을 감지해도 남은 시간이 목표로 돌아가지 않는다. 멈춤으로 확정되기 전에 센 시간만 되돌려
            // 남은 시간이 조금 늘고(10초 이내), 멈춘 동안에는 남은 숫자와 깨울 예약이 사라진다.
            val atStop = h.keysBySecond(stopSecond, stopSecond, wait).values.flatten()
            val snapshot = h.holder.snapshot.value!!
            assertTrue(snapshot.stopped)
            val stoppedRemaining = (snapshot.remaining as Remaining.Time).ms
            assertTrue(stoppedRemaining in 5_000L..10_000L, "멈춘 동안 남은 시간 $stoppedRemaining")
            assertEquals(null, h.engine.nextWakeDelayMs())
            assertTrue(atStop.none { it in goalCueKeys }, atStop.toString())

            // 다시 달리면 그때 남은 시간에 맞춰 이어 세고 목표 달성으로 끝난다.
            val after =
                h
                    .keysBySecond(stopSecond + 1, wait.durationMs / 1_000, wait)
                    .values
                    .flatten()
                    .filter { it in goalCueKeys }
            assertCountsDownToGoal(after)
            assertTrue(h.engine.finished)
        }

    @Test
    fun `늘리기는 앱 공백 뒤 이어 달리면 남은 시간에 맞춰 이어 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = extend(60_000)
            val h = EngineHarness(req, backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 55)
            assertEquals(
                TrackingPhrases.countdown(5),
                h.voice.requests
                    .last()
                    .phraseKey,
            )

            // 50초 중간 저장(남은 10초)에서 이어 간다. 2026-11-12: 늘리기는 앱 공백에서도 끊지 않고 남은 시간을 이어 센다(FR-038).
            val restored = EngineHarness(req, backgroundScope, session = h.store.row!!, clock = h.clock)
            restored.engine.resumeAfterGap(3_000)
            restored.replay(track, fromSecond = 57, toSecond = 130)

            val cues =
                restored.voice.requests
                    .map { it.phraseKey }
                    .filter { it in goalCueKeys }
            assertCountsDownToGoal(cues)
            assertTrue(restored.engine.finished)
        }

    @Test
    fun `버티기는 30초를 넘는 앱 공백 뒤 이어 달리면 연속 구간을 새로 세어 10부터 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = request(JourneyKind.HOLD, Goal(Axis.DURATION, durationMs = 60_000))
            val h = EngineHarness(req, backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 55)

            val restored = EngineHarness(req, backgroundScope, session = h.store.row!!, clock = h.clock)
            restored.engine.resumeAfterGap(31_000)
            restored.replay(track, fromSecond = 57, toSecond = 130)

            val cues =
                restored.voice.requests
                    .map { it.phraseKey }
                    .filter { it in goalCueKeys }
            assertEquals(countdownKeys + TrackingPhrases.GOAL_COMPLETED, cues)
        }

    @Test
    fun `목표가 짧아 절반이 카운트다운 직전 구간에 들어가면 절반 안내를 생략한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(extend(20_000), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 25)

            assertTrue(h.voice.requests.none { it.phraseKey == TrackingPhrases.GOAL_HALF })
            assertEquals(
                countdownKeys + TrackingPhrases.GOAL_COMPLETED,
                h.voice.requests
                    .map { it.phraseKey }
                    .filter { it in goalCueKeys },
            )
        }
}
