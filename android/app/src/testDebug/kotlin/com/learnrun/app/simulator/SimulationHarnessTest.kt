package com.learnrun.app.simulator

import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.simulator.input.InputChannel
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.ScheduledEvent
import com.learnrun.core.simulator.time.VirtualTimeline.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T032: 실제 엔진·음성 큐를 가상 시간에 붙인 harness가 시나리오를 끝까지 재생하고 같은 시각 순서를 지킨다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SimulationHarnessTest {
    @Test
    fun `2분 시나리오를 가상 시간으로 끝까지 재생하고 종료 명령으로 기록을 확정한다`() {
        val harness = SimulationHarness(HarnessScenarios.scenario(endAtMs = 120_000)).run()

        assertTrue(harness.engine.finished)
        assertEquals(1, harness.store.finished.size)
        assertNotNull(harness.result().finished)
        // 같은 시각에는 저장된 종료 명령이 입력보다 먼저라 120초 입력 전에 끝난다. 0~119초 입력 120회가 공급됐다.
        assertEquals(120, harness.suppliedInputs.count { it.channel == InputChannel.LOCATION })
        // 435초/km로 2분이면 약 276m다. 엔진이 계산한 거리도 그 근처다.
        val distance = harness.samples.last().distanceMeters
        assertTrue("distance=$distance", distance in 230.0..290.0)
        assertTrue(harness.events.any { it.second is RunEvent.Started })
    }

    @Test
    fun `엔진 tick은 같은 시각 입력 다음에 처리한다`() {
        val harness = SimulationHarness(HarnessScenarios.scenario(endAtMs = 10_000))
        val order = mutableListOf<String>()
        harness.start()
        harness.timeline.schedule(5_000, Phase.INPUT) { order += "input@${harness.timeline.nowMs}" }
        harness.timeline.schedule(5_000, Phase.TICK) { order += "tick@${harness.timeline.nowMs}" }
        harness.timeline.schedule(5_000, Phase.EVENT) { order += "event@${harness.timeline.nowMs}" }
        harness.timeline.advanceTo(5_000)

        assertEquals(listOf("event@5000", "input@5000", "tick@5000"), order)
        // 엔진은 5초까지 입력을 받아 거리가 늘었다.
        assertTrue(harness.samples.isNotEmpty())
    }

    @Test
    fun `GPS 끊김 동안 위치를 보내지 않아도 엔진은 계속 돌고 끊김 뒤 다시 받는다`() {
        val gps = ScheduledEvent("gps", 30_000, 0, 20_000, EventPayload.GpsOutage("gps"))
        val harness = SimulationHarness(HarnessScenarios.scenario(endAtMs = 90_000, events = listOf(gps))).run()

        val locations = harness.suppliedInputs.filter { it.channel == InputChannel.LOCATION }
        assertEquals(20, locations.count { it.value == null })
        assertTrue(harness.engine.finished)
        assertEquals(1, harness.store.finished.size)
    }

    @Test
    fun `같은 시나리오를 두 번 재생하면 결과가 같다`() {
        val first = SimulationHarness(HarnessScenarios.scenario(endAtMs = 60_000)).run().result()
        val second = SimulationHarness(HarnessScenarios.scenario(endAtMs = 60_000)).run().result()

        assertEquals(first.inputDigest, second.inputDigest)
        assertEquals(first.samples, second.samples)
        assertEquals(first.coaching, second.coaching)
        assertEquals(first.finished, second.finished)
    }
}
