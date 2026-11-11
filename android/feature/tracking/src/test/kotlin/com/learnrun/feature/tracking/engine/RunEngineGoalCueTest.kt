package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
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

    // 초마다 새로 나온 음성 요청 키.
    private suspend fun EngineHarness.keysBySecond(
        fromSecond: Long,
        toSecond: Long,
    ): Map<Long, List<String>> =
        (fromSecond..toSecond).associateWith { second ->
            val before = voice.requests.size
            replay(track, fromSecond = second, toSecond = second)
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
    fun `일시정지하면 남은 숫자를 버리고 다시 달려도 이어 세지 않는다`() =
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
            h.engine.resume()
            h.replay(track, fromSecond = 61, toSecond = 80)

            // 연속 구간이 끊겨 남은 시간이 다시 60초부터 줄어든다. 남은 5초를 이어 세거나 목표 달성을 알리지 않는다.
            assertTrue(
                h.voice.requests
                    .drop(before)
                    .none { it.phraseKey in goalCueKeys },
                h.voice.requests
                    .drop(before)
                    .toString(),
            )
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
}
