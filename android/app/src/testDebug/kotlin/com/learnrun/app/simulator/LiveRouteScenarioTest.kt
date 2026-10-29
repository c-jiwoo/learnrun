package com.learnrun.app.simulator

import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRouteGapKind
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 017 T057: 015 기본 시나리오를 실제 엔진 → holder로 재생해 지도 경로(LiveRoute)를 확인한다.
 * 기대값은 시나리오 정의(BuiltInScenarioTest 주석)에서 정했다. 화면 렌더러는 JVM에서 늘 대체 화면이라 경로 값까지만 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveRouteScenarioTest {
    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    @Test
    fun `normal-run은 끊김 없이 이어진 경로와 끝난 1km 3개를 발행하고 종료 뒤 비운다`() {
        val harness = SimulationHarness(load("normal-run"))
        harness.start()

        // 25:00(1,500초) 시점. 7:15/km라 3km를 21:45에 넘었다.
        harness.advanceUntil(1_500_000)
        val route = harness.holder.liveRoute.value!!

        assertTrue(route.points.size > 1_400)
        assertTrue(route.gaps.isEmpty())
        assertEquals(listOf(1, 2, 3), route.kilometers.map { it.kilometer })
        route.kilometers.forEach { assertEquals(435.0, it.paceSecPerKm!!, 15.0) }
        assertEquals(LiveGpsState.AVAILABLE, route.current.gpsState)
        assertNotNull(route.current.headingDegrees)

        // 26:00 저장된 종료 명령까지 진행한다.
        harness.advanceUntil(harness.scenario.endAtMs + 60_000)
        assertTrue(harness.engine.finished)
        assertNull(harness.holder.liveRoute.value)
    }

    @Test
    fun `gps-outage는 끊긴 동안 회색 끊김과 열린 구간을 내고 다시 잡히면 구간을 닫는다`() {
        val harness = SimulationHarness(load("gps-outage"))
        harness.start()

        // 10:00부터 60초 끊김. 10:10 tick에 신호 불량이 열린다.
        harness.advanceUntil(630_000)
        val lost = harness.holder.liveRoute.value!!
        val open = lost.gaps.single { it.kind == LiveRouteGapKind.SIGNAL_LOST }
        assertEquals(LiveGpsState.LOST, lost.current.gpsState)
        assertNull(open.endEpochMs)
        assertNull(lost.current.headingDegrees)

        harness.advanceUntil(700_000)
        val recovered = harness.holder.liveRoute.value!!
        val closed = recovered.gaps.single { it.kind == LiveRouteGapKind.SIGNAL_LOST }
        assertNotNull(closed.endEpochMs)
        assertEquals(LiveGpsState.AVAILABLE, recovered.current.gpsState)
        // 끊긴 60초 동안 저장된 점이 없어 앞뒤 점 사이가 10초를 넘는다. 화면은 이 사이를 잇지 않는다.
        val gaps = recovered.points.zipWithNext().map { (a, b) -> b.atEpochMs - a.atEpochMs }
        assertTrue(gaps.max() > 50_000)
    }

    @Test
    fun `interval-run은 점마다 그때의 007 구간 표시를 담아 구간 색을 칠할 수 있다`() {
        val harness = SimulationHarness(load("interval-run"))
        harness.start()

        // 워밍업 5분 + 빠른 1분·회복 2분 첫 회까지 지난 9:00.
        harness.advanceUntil(540_000)
        val tags =
            harness.holder.liveRoute.value!!
                .points
                .mapNotNull { it.policyTag?.substringBefore(':') }
                .toSet()

        assertTrue(tags.containsAll(listOf("WARMUP", "FAST", "RECOVERY")))
    }
}
