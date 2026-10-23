package com.learnrun.core.domain.fatigue.finalize

import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatigueFinalCalculatorHeartRateTest {
    @Test
    fun `페이스 차가 5퍼센트를 넘으면 심박이 올라도 DRIFT가 아니다`() {
        val scenario =
            FatigueScenarios.build("HR_PACE_CHANGE") {
                phase(15.0, 360.0, 172.0, 140)
                phase(15.0, 400.0, 172.0, 154)
            }
        assertEquals(false, calculate(scenario).evaluation.driftDetected)
    }

    @Test
    fun `기기 GAP이 없으면 디커플링을 원 페이스로 대신 계산하지 않는다`() {
        val scenario =
            FatigueScenarios.build("HR_NO_GAP") {
                altitude = false
                phase(15.0, 360.0, 172.0, 140)
                phase(15.0, 360.0, 172.0, 154)
            }
        assertNull(calculate(scenario).evaluation.decouplingPct)
        assertNull(calculate(scenario).evaluation.driftDetected)
    }

    private fun calculate(s: FatigueScenario) =
        FatigueFinalCalculator.calculate(
            s.run,
            FatigueEngine.replay(s.run, s.context()).signals,
            s.context(),
            FatigueScenarios.CLOCK_AT,
        )

    @Test
    fun `같은 GAP 속도에 심박 10퍼센트 상승이면 디커플링 10과 DRIFT다`() {
        val result = calculate(FatigueScenarios.hrDrift())
        assertEquals(10.0, result.evaluation.decouplingPct!!, 0.1)
        assertEquals(true, result.evaluation.driftDetected)
        val drift = result.signals.single { it.kind == FatigueSignalKind.DRIFT }
        assertEquals(10.0, drift.evidence.getValue("hrRisePct"), 0.1)
        assertTrue(drift.evidence.getValue("firstHalfHrPerSpeed") > 0)
    }

    @Test
    fun `나중에 채운 두 출처는 종료 계산에만 쓰고 라이브 신호는 없다`() {
        val scenario = FatigueScenarios.hrBackfill()
        assertTrue(FatigueEngine.replay(scenario.run, scenario.context()).signals.isEmpty())
        assertEquals(true, calculate(scenario).evaluation.driftDetected)
    }

    @Test
    fun `과강도 누적은 상한 초과 이동 시간이며 기본 상한도 저장한다`() {
        assertEquals(360_000L, calculate(FatigueScenarios.highHeartRate()).evaluation.overloadTotalMs)
        assertEquals(171, calculate(FatigueScenarios.noBirthYear()).evaluation.hrLimitBpm)
    }

    @Test
    fun `심박 없으면 요약의 심박 값이 null이다`() {
        val e = calculate(FatigueScenarios.steady()).evaluation
        assertNull(e.hrLimitBpm)
        assertNull(e.decouplingPct)
        assertNull(e.overloadTotalMs)
    }

    @Test
    fun `backfill 재계산은 기존 신호와 비심박 요약을 유지한다`() {
        val base = FatigueScenarios.hrDrift()
        val before = calculate(base)
        val after = FatigueFinalCalculator.recomputeHeartRate(FatigueScenarios.hrBackfill().run, before.evaluation, base.context())
        assertEquals(before.evaluation, after)
    }
}
