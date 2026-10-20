package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.TrackSegmentKind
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

// T078: 엔진의 맞바람 구간 기록·안내·이벤트(FR-033~036).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineHeadwindTest {
    private val track = TrackReplaySource.load(ReplayStream.WEST_WIND_6MPS)

    @Test
    fun `서풍 6ms에 서쪽으로 달리면 HEADWIND 구간을 남기고 한 번 안내하며 목표 페이스는 그대로다`() =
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

            val headwind =
                h.store.finished
                    .single()
                    .segments
                    .filter { it.kind == TrackSegmentKind.HEADWIND }
            assertEquals(1, headwind.size)
            assertEquals(270.0, headwind.single().headingDegrees!!, 1.0)
            assertEquals(6.0, headwind.single().headwindMps!!, 0.1)
            assertEquals(true, headwind.single().announced)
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

            assertTrue(
                h.store.finished
                    .single()
                    .segments
                    .none { it.kind == TrackSegmentKind.HEADWIND },
            )
            assertTrue(h.voice.requests.none { it.phraseKey == TrackingPhrases.HEADWIND })
        }
}
