package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRouteGapKind
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackReplaySource.Leg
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

// 017 T009: 엔진이 달리기 화면 지도용 경로를 점 저장·1km·신호 불량마다 바로 발행한다(data-model 4절).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineLiveRouteTest {
    @Test
    fun `시작하면 점이 없는 경로를 GPS 찾는 중으로 발행하고 끝나면 비운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)

            h.engine.begin()
            val route = h.holder.liveRoute.value!!

            assertEquals(h.context.runId, route.runId)
            assertTrue(route.points.isEmpty())
            assertEquals(LiveGpsState.SEARCH, route.current.gpsState)

            h.engine.finish(FinishReason.USER)
            assertNull(h.holder.liveRoute.value)
        }

    @Test
    fun `저장한 점마다 tick을 기다리지 않고 경로에 더하고 진행 방향을 낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val track = TrackReplaySource.legs(ReplayStream.TRACK_400M_5LAPS, listOf(Leg(30, 2.5, 90.0)))
            val fixes = track.fixes.toList()
            val beforeTick = mutableListOf<Int>()

            // replay는 1초부터 넣으므로 n초 tick 전에는 점이 n개다.
            h.replay(track, toSecond = 10) {
                beforeTick +=
                    h.holder.liveRoute.value!!
                        .points.size
            }

            val route = h.holder.liveRoute.value!!
            assertEquals((1..10).toList(), beforeTick)
            assertEquals(10, route.points.size)
            assertEquals(LiveGpsState.AVAILABLE, route.current.gpsState)
            assertEquals(fixes[10].latitude, route.current.point!!.latitude, 1e-12)
            assertEquals(90.0, route.current.headingDegrees!!, 10.0)
            assertFalse(route.points.any { it.weak })
        }

    @Test
    fun `정확도 20m는 정상이고 20m를 넘으면 거리에서 빼도 약한 점으로 경로에 남는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val good = TrackReplaySource.legs(ReplayStream.TRACK_400M_5LAPS, listOf(Leg(5, 2.5, 0.0)), accuracyMeters = 20.0)
            val bad = TrackReplaySource.legs(ReplayStream.TRACK_400M_5LAPS, listOf(Leg(8, 2.5, 0.0)), accuracyMeters = 25.0)

            (good.fixes.toList() + bad.fixes.toList().drop(5)).forEach {
                h.clock.advanceTo(it.elapsedRealtimeNanos)
                h.engine.onLocation(it)
            }

            val route = h.holder.liveRoute.value!!
            assertEquals(listOf(false, false, false, false, false, true, true, true), route.points.map { it.weak })
            assertEquals(LiveGpsState.WEAK, route.current.gpsState)
            assertNull(route.current.headingDegrees)
        }

    @Test
    fun `1km를 넘기면 그 점과 구간 페이스로 1km 표시를 더하고 이후 발행에서도 유지한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val track = TrackReplaySource.legs(ReplayStream.TRACK_400M_5LAPS, listOf(Leg(480, 2.5, 0.0)))

            h.replay(track)

            val route = h.holder.liveRoute.value!!
            val first = route.kilometers.single()
            assertEquals(1, first.kilometer)
            assertEquals(400.0, first.paceSecPerKm!!, 10.0)
            assertTrue(route.points.contains(first.point))
            assertTrue(route.points.indexOf(first.point) < route.points.lastIndex)
        }

    @Test
    fun `위치가 끊기면 tick에서 신호 불량 구간을 열어 발행하고 다시 잡히면 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.TUNNEL_60S)

            h.replay(track, toSecond = 150)
            val lost = h.holder.liveRoute.value!!
            h.replay(track, fromSecond = 151)
            val recovered = h.holder.liveRoute.value!!

            assertEquals(LiveGpsState.LOST, lost.current.gpsState)
            assertNull(lost.current.headingDegrees)
            assertNull(lost.gaps.single { it.kind == LiveRouteGapKind.SIGNAL_LOST }.endEpochMs)
            assertNotNull(recovered.gaps.single { it.kind == LiveRouteGapKind.SIGNAL_LOST }.endEpochMs)
            assertEquals(LiveGpsState.AVAILABLE, recovered.current.gpsState)
        }
}
