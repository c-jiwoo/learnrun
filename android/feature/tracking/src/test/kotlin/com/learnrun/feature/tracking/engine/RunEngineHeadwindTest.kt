package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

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

    @Test
    fun `3분 안에 다시 들어온 맞바람은 바로 말하지 않고 첫 안내 3분 뒤 Announce로 말하며 announced를 남긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 서쪽 100m(맞바람, 안내) → 동쪽 200m → 서쪽 500m. 두 번째 구간은 들어올 때 말하지 않고 첫 안내 3분 뒤 말한다.
            val legs =
                listOf(TrackReplaySource.Leg(40, 2.5, 270.0), TrackReplaySource.Leg(80, 2.5, 90.0), TrackReplaySource.Leg(200, 2.5, 270.0))
            val reentry = TrackReplaySource.legs(ReplayStream.WEST_WIND_6MPS, legs, weather = track.weather)
            val h = EngineHarness(TrackingStarts.maintenance25Min(weather = track.weather), backgroundScope)
            h.engine.begin()
            h.replay(reentry)
            h.engine.finish(FinishReason.USER)

            val headwind = headwindOf(h)
            assertEquals(2, headwind.size)
            assertEquals(listOf(true, true), headwind.map { it.announced })
            assertNotNull(headwind[0].endedAt)
            assertEquals(2, h.voice.requests.count { it.phraseKey == TrackingPhrases.HEADWIND })
        }

    @Test
    fun `맞바람 중 신호가 끊기면 끊긴 시각에 HEADWIND 구간을 닫아 SIGNAL_LOST와 겹치지 않는다`() =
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

            val segments =
                h.store.finished
                    .single()
                    .segments
            val lost = segments.single { it.kind == TrackSegmentKind.SIGNAL_LOST }
            val headwind = segments.single { it.kind == TrackSegmentKind.HEADWIND }
            assertNotNull(headwind.endedAt)
            assertTrue(!headwind.endedAt!!.isAfter(lost.startedAt), "HEADWIND ${headwind.endedAt}가 SIGNAL_LOST ${lost.startedAt} 뒤까지 간다")
            assertEquals(1, h.events.count { it == RunEvent.HeadwindLeft })
        }

    @Test
    fun `맞바람 중 앱이 꺼졌다 이어 가면 복원한 HEADWIND 구간을 공백 시작에 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val clock = ReplayClock()
            val runs = InMemoryRunRepository(Id(UUID.fromString("11111111-1111-4111-8111-000000000076")), clock, SeededIdGenerator(76))
            val store = FakeRunSessionStore(runs)
            val request = TrackingStarts.maintenance25Min(weather = track.weather)
            runs.start(request)
            val h = EngineHarness(request, backgroundScope, clock = clock, store = store)
            h.engine.begin()
            // 서쪽으로 65초. 60초 저장에 열린 HEADWIND 구간이 들어가고 그 뒤 프로세스가 죽는다.
            h.replay(track, toSecond = 65)
            val saved = runs.observe(TrackingStarts.RUN_ID).first()!!.tracking
            assertTrue(saved.segments.any { it.kind == TrackSegmentKind.HEADWIND && it.endedAt == null })
            clock.advanceMs(60_000)

            val resumed = EngineHarness(request, backgroundScope, session = store.row, restored = saved, clock = clock, store = store)
            resumed.engine.resumeAfterGap(65_000)
            resumed.engine.finish(FinishReason.USER)

            val segments =
                h.store.finished
                    .single()
                    .segments
            val gap = segments.single { it.kind == TrackSegmentKind.APP_GAP }
            val headwind = segments.single { it.kind == TrackSegmentKind.HEADWIND }
            assertNotNull(headwind.endedAt)
            assertTrue(!headwind.endedAt!!.isAfter(gap.startedAt), "HEADWIND ${headwind.endedAt}가 APP_GAP ${gap.startedAt} 뒤까지 간다")
            assertTrue(resumed.events.contains(RunEvent.HeadwindLeft))
        }

    private fun headwindOf(h: EngineHarness) =
        h.store.finished
            .single()
            .segments
            .filter { it.kind == TrackSegmentKind.HEADWIND }
}
