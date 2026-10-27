package com.learnrun.app.simulator

import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.simulator.result.ResultComparator
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T038: 시뮬레이터 일시정지는 가상 시간 진행기만 멈춘다. 앱 달리기를 일시정지하는 것이 아니라 Pause(MANUAL)가 생기지 않고,
 * 재개하면 입력·예약·판정 대기가 멈춘 자리부터 이어져 결과가 멈추지 않은 실행과 같다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SimulatorPauseTest {
    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    @Test
    fun `가상 10분에서 멈췄다 재개해도 대기 잔량이 그대로이고 결과가 멈추지 않은 실행과 같다`() {
        val scenario = load("pace-excursion")
        val uninterrupted = SimulationHarness(scenario).run()

        val paused = SimulationHarness(scenario)
        paused.start()
        paused.advanceUntil(PAUSE_AT_MS)
        paused.timeline.paused = true
        val nowBefore = paused.timeline.nowMs
        val nextBefore = paused.timeline.nextDeadlineMs()
        val inputsBefore = paused.generatedInputs.size
        val samplesBefore = paused.samples.size
        val coachingBefore = paused.coaching.size

        // 멈춘 동안 실제 시간이 흘러도(배속 60으로 30분어치) 가상 시간·입력·엔진 tick·코칭 대기가 진행하지 않는다.
        repeat(30) { assertEquals(0, paused.timeline.advanceReal(60_000)) }
        paused.advanceUntil(scenario.endAtMs)

        assertEquals(nowBefore, paused.timeline.nowMs)
        assertEquals(nextBefore, paused.timeline.nextDeadlineMs())
        assertEquals(inputsBefore, paused.generatedInputs.size)
        assertEquals(samplesBefore, paused.samples.size)
        assertEquals(coachingBefore, paused.coaching.size)

        paused.timeline.paused = false
        paused.advanceUntil(scenario.endAtMs + SimulationHarness.FINISH_GRACE_MS)

        assertTrue(paused.engine.finished)
        val mismatch =
            ResultComparator().firstMismatch(
                uninterrupted.result().toJson(uninterrupted.context.startedAt),
                paused.result().toJson(paused.context.startedAt),
            )
        assertNull("멈췄다 재개한 실행이 다르다: $mismatch", mismatch)
        // 시뮬레이터 일시정지는 앱 달리기 일시정지가 아니다.
        assertTrue(paused.events.none { (_, event) -> event is RunEvent.Paused && event.kind == PauseKind.MANUAL })
        assertTrue(
            paused.store.finished
                .single()
                .pauses
                .isEmpty(),
        )
    }

    private companion object {
        const val PAUSE_AT_MS = 600_000L
    }
}
