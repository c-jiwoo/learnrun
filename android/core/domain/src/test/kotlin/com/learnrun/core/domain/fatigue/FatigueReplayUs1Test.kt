package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.time.Instant

// quickstart US1 표 재생 테스트. 006 없이 기록만으로 판정한다.
class FatigueReplayUs1Test {
    private fun replay(scenario: FatigueScenario): List<FatigueSignal> = FatigueEngine.replay(scenario.run, scenario.context()).signals

    private fun FatigueScenario.at(minutes: Int): Instant = run.startedAt.plus(Duration.ofMinutes(minutes.toLong()))

    @Test
    fun `15분부터 케이던스 하락·페이스 저하가 3분이면 15분 시작 피로 신호 하나`() {
        val scenario = FatigueScenarios.cadenceDrop15Min()

        val signal = replay(scenario).single()

        assertEquals(FatigueSignalKind.FATIGUE, signal.kind)
        assertEquals(scenario.at(15), signal.startedAt)
        assertEquals(listOf(FatigueCauses.CADENCE_DROP, FatigueCauses.PACE_SLOWDOWN), signal.causes)
        assertFalse(signal.sensitive)
        assertEquals(172.0, signal.evidence.getValue("baselineCadenceSpm"), 0.5)
        assertEquals(160.0, signal.evidence.getValue("cadenceAtDetectSpm"), 0.5)
        assertEquals(1.12, signal.evidence.getValue("paceRatio"), 0.01)
    }

    @Test
    fun `케이던스는 그대로이고 페이스가 오르내리면 흔들림 신호 하나`() {
        val signal = replay(FatigueScenarios.paceUnstable()).single()

        assertEquals(listOf(FatigueCauses.PACE_UNSTABLE), signal.causes)
        assertEquals(2.3, signal.evidence.getValue("rangeRatio"), 0.1)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("quietScenarios")
    fun `일시정지·멈춤·시작 직후 흔들림·GPS 튐·고도 없음 3분은 신호가 없다`(scenario: FatigueScenario) {
        assertTrue(replay(scenario).isEmpty())
    }

    @Test
    fun `민감 기준이면 1분 10초 저하로 신호가 열리고 아니면 열리지 않는다`() {
        val scenario = FatigueScenarios.sensitiveCheckIn()

        val signal = replay(scenario).single()
        assertTrue(signal.sensitive)
        assertEquals(scenario.at(20), signal.startedAt)

        val calm = scenario.context().copy(checkIn = null)
        assertTrue(FatigueEngine.replay(scenario.run, calm).signals.isEmpty())
    }

    @Test
    fun `케이던스가 없으면 원인은 페이스 저하뿐이다`() {
        val signal = replay(FatigueScenarios.noCadenceSlowdown()).single()

        assertEquals(listOf(FatigueCauses.PACE_SLOWDOWN), signal.causes)
        assertFalse("cadenceRatio" in signal.evidence)
    }

    @Test
    fun `고도가 없으면 지속 4분이 필요해 5분 저하에서만 신호가 열린다`() {
        val scenario = FatigueScenarios.noElevation(slowMinutes = 5.0)

        val signal = replay(scenario).single()

        assertEquals(scenario.at(15), signal.startedAt)
        assertEquals(0.0, signal.evidence.getValue("gapAvailable"))
    }

    @Test
    fun `이동 9분 기록은 판정하지 않는다`() {
        val scenario = FatigueScenarios.short9Min()
        val signals = replay(scenario)

        val result = FatigueFinalCalculator.calculate(scenario.run, signals, scenario.context(), scenario.run.endedAt!!)

        assertFalse(result.evaluation.evaluated)
        assertEquals(FatigueNotEvaluatedReason.TOO_SHORT, result.evaluation.notEvaluatedReason)
        assertTrue(result.signals.isEmpty())
    }

    @Test
    fun `같은 seed로 두 번 재생하면 id·시각·근거가 같다`() {
        listOf(FatigueScenarios.cadenceDrop15Min(), FatigueScenarios.paceUnstable(), FatigueScenarios.sensitiveCheckIn()).forEach {
            assertEquals(replay(it), replay(it))
        }
    }

    @Test
    fun `시작 후 3분·일시정지·멈춤 구간 안에서 시작한 신호는 없다(SC-007)`() {
        val warmup = Duration.ofMillis(FatigueRuleSet.DEFAULT.warmupExcludeMs)
        allScenarios().forEach { scenario ->
            val excluded =
                scenario.run.tracking.pauses
                    .map { it.startedAt to it.endedAt!! } +
                    scenario.run.tracking.segments
                        .map { it.startedAt to it.endedAt!! }
            replay(scenario).forEach { signal ->
                assertFalse(signal.startedAt.isBefore(scenario.run.startedAt.plus(warmup)), scenario.name)
                assertTrue(excluded.none { (from, to) -> signal.startedAt.isAfter(from) && signal.startedAt.isBefore(to) }, scenario.name)
            }
        }
    }

    companion object {
        @JvmStatic
        fun quietScenarios() =
            listOf(
                FatigueScenarios.autoPause30s(),
                FatigueScenarios.stopped40s(),
                FatigueScenarios.earlySpike(),
                FatigueScenarios.gpsSpike10s(),
                FatigueScenarios.noElevation(slowMinutes = 3.0),
                FatigueScenarios.steady(),
            )

        fun allScenarios() =
            quietScenarios() +
                listOf(
                    FatigueScenarios.cadenceDrop15Min(),
                    FatigueScenarios.paceUnstable(),
                    FatigueScenarios.sensitiveCheckIn(),
                    FatigueScenarios.noCadenceSlowdown(),
                    FatigueScenarios.noElevation(slowMinutes = 5.0),
                    FatigueScenarios.short9Min(),
                )
    }
}
