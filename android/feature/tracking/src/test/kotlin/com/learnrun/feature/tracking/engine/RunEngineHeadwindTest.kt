package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T078: 엔진의 맞바람 안내·이벤트(FR-033·034·036). 맞바람 구간은 기록에 남기지 않는다(S15P31E104-622).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineHeadwindTest {
    private val track = TrackReplaySource.load(ReplayStream.WEST_WIND_6MPS)

    @Test
    fun `서풍 6ms에 서쪽으로 달리면 한 번 안내하고 목표 페이스와 기록 구간은 그대로다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(weather = track.weather), backgroundScope)
            h.engine.begin()
            h.replay(track)
            // 맞바람이어도 목표 페이스(판정 범위)는 바꾸지 않는다(FR-035).
            assertEquals(
                TrackingStarts.TARGET_PACE,
                h.holder.snapshot.value!!
                    .targetPace,
            )
            h.engine.finish(FinishReason.USER)

            assertTrue(
                h.store.finished
                    .single()
                    .segments
                    .isEmpty(),
            )
            assertEquals(1, h.voice.requests.count { it.phraseKey == TrackingPhrases.HEADWIND })
            assertTrue(h.events.contains(RunEvent.HeadwindEntered) && h.events.contains(RunEvent.HeadwindLeft))
        }

    @Test
    fun `날씨가 비어 있으면 맞바람을 계산하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track)
            h.engine.finish(FinishReason.USER)

            assertTrue(h.voice.requests.none { it.phraseKey == TrackingPhrases.HEADWIND })
            assertTrue(h.events.none { it == RunEvent.HeadwindEntered })
        }

    @Test
    fun `3분 안에 다시 들어온 맞바람은 바로 말하지 않고 첫 안내 3분 뒤 Announce로 말한다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 서쪽 100m(맞바람, 안내) → 동쪽 200m → 서쪽 500m. 두 번째 구간은 들어올 때 말하지 않고 첫 안내 3분 뒤 말한다.
            val legs =
                listOf(TrackReplaySource.Leg(40, 2.5, 270.0), TrackReplaySource.Leg(80, 2.5, 90.0), TrackReplaySource.Leg(200, 2.5, 270.0))
            val reentry = TrackReplaySource.legs(ReplayStream.WEST_WIND_6MPS, legs, weather = track.weather)
            val h = EngineHarness(TrackingStarts.maintenance25Min(weather = track.weather), backgroundScope)
            h.engine.begin()
            h.replay(reentry)
            h.engine.finish(FinishReason.USER)

            assertEquals(2, h.events.count { it == RunEvent.HeadwindEntered })
            assertEquals(2, h.voice.requests.count { it.phraseKey == TrackingPhrases.HEADWIND })
        }

    @Test
    fun `맞바람 중 신호가 끊기면 맞바람을 끝낸 것으로 보고 한 번만 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 서쪽으로 가다 80~139초 터널, 나와서는 동쪽으로 간다.
            val tunnel =
                TrackReplaySource.legs(
                    ReplayStream.WEST_WIND_6MPS,
                    listOf(TrackReplaySource.Leg(140, 2.5, 270.0), TrackReplaySource.Leg(120, 2.5, 90.0)),
                    weather = track.weather,
                    gapSeconds = 80..139,
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(weather = tunnel.weather), backgroundScope)
            h.engine.begin()
            h.replay(tunnel)
            h.engine.finish(FinishReason.USER)

            assertEquals(1, h.events.count { it == RunEvent.HeadwindEntered })
            assertEquals(1, h.events.count { it == RunEvent.HeadwindLeft })
        }
}
