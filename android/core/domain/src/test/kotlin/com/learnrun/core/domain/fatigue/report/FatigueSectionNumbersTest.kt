package com.learnrun.core.domain.fatigue.report

import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatigueSectionNumbersTest {
    @Test
    fun `SC004 저장 시계열로 다시 센 초반과 신호 구간 평균이 표시 숫자와 일치한다`() {
        listOf(
            FatigueScenarios.cadenceDrop15Min() to FatigueCauses.CADENCE_DROP,
            FatigueScenarios.sensitiveCheckIn() to FatigueCauses.CADENCE_DROP,
            FatigueScenarios.noCadenceSlowdown() to FatigueCauses.PACE_SLOWDOWN,
            FatigueScenarios.noElevation(slowMinutes = 5.0) to FatigueCauses.CADENCE_DROP,
        ).forEach { (scenario, expectedCause) ->
            val run = finalized(scenario)
            val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation)
            val line = model.firstSignal!!
            assertEquals(expectedCause, model.improvementHint!!.primaryCause, scenario.name)
            assertTrue(expectedCause in line.causes, scenario.name)
            val signal = run.tracking.fatigueSignals.first { it.kind == com.learnrun.core.domain.model.run.FatigueSignalKind.FATIGUE }
            val frames = RecordFrameSource.frames(run)
            val baseline = frames.filter { it.movingMs > 180_000 && it.movingMs <= 480_000 && it.state == FrameState.RUNNING }
            val later =
                frames.filter {
                    it.at.isAfter(signal.startedAt) && !it.at.isAfter(signal.endedAt) &&
                        it.state == FrameState.RUNNING
                }

            fun verifyCadence(
                key: String,
                source: List<com.learnrun.core.domain.fatigue.LiveRunFrame>,
            ) {
                val readings = source.flatMap { it.cadence }
                assertTrue(key in line.numbers, "${scenario.name}: $key 누락")
                assertTrue(readings.isNotEmpty(), "${scenario.name}: 비교할 케이던스 표본 없음")
                assertEquals(readings.map { it.spm }.average(), line.numbers.getValue(key), 1.0, scenario.name)
            }

            fun verifyPace(
                key: String,
                source: List<com.learnrun.core.domain.fatigue.LiveRunFrame>,
            ) {
                assertTrue(key in line.numbers, "${scenario.name}: $key 누락")
                val meters = source.sumOf { it.gapDistanceMeters ?: it.routeDeltaMeters }
                assertEquals(source.size * 5_000.0 / meters, line.numbers.getValue(key), 1.0, scenario.name)
            }
            when (expectedCause) {
                FatigueCauses.CADENCE_DROP -> {
                    verifyCadence("baselineCadenceSpm", baseline)
                    verifyCadence("laterCadenceSpm", later)
                }

                FatigueCauses.PACE_SLOWDOWN -> {
                    // 케이던스를 측정하지 않은 표본은 페이스만 검증한다. 누락과 의도된 부재를 구분한다.
                    assertFalse("baselineCadenceSpm" in line.numbers, scenario.name)
                    assertFalse("laterCadenceSpm" in line.numbers, scenario.name)
                }

                else -> {
                    error("SC-004에서 검증하지 않은 원인: $expectedCause")
                }
            }
            assertTrue(FatigueCauses.PACE_SLOWDOWN in line.causes, scenario.name)
            verifyPace("baselineGapPaceSecPerKm", baseline)
            verifyPace("laterGapPaceSecPerKm", later)
        }
    }

    @Test
    fun `숫자는 evidence 정밀도를 유지하고 화면 값만 반올림한다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val signal =
            run.tracking.fatigueSignals
                .first()
                .copy(evidence = mapOf("baselineCadenceSpm" to 171.6, "laterCadenceSpm" to 159.5))
        val model =
            FatigueSectionMapper.map(
                run.copy(tracking = run.tracking.copy(fatigueSignals = listOf(signal))),
                run.tracking.fatigueEvaluation,
            )
        assertEquals(171.6, model.firstSignal!!.numbers.getValue("baselineCadenceSpm"))
        assertEquals("15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)", model.firstSignal.text)
    }
}
