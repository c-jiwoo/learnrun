package com.learnrun.feature.report

import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.fixtures.fatigue.FatigueGapKind
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.feature.report.di.ReportModule
import com.learnrun.feature.report.di.ResultScreenModule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FatigueSectionBindingTest {
    @Test
    fun `결과 섹션 바인딩은 008 저장 판정 매퍼를 쓴다`() {
        val scenario = FatigueScenarios.cadenceDrop15Min()
        val final =
            FatigueFinalCalculator.calculate(
                scenario.run,
                FatigueEngine.replay(scenario.run, scenario.context()).signals,
                scenario.context(),
                FatigueScenarios.CLOCK_AT,
            )
        val run =
            scenario.run.copy(
                tracking = scenario.run.tracking.copy(fatigueSignals = final.signals, fatigueEvaluation = final.evaluation),
            )
        val expected = FatigueSectionMapper.map(run, final.evaluation)
        assertEquals(expected, ResultScreenModule.fatigueSectionSource().section(run))
        val result =
            ReportModule
                .reportJudgementEngine(
                    FatigueScenarios.clock(),
                    ReportRuleSet.Default,
                ).evaluate(run, final.evaluation, null)
        assertEquals(ImprovementKind.FATIGUE, result.improvement.kind)
        assertEquals(expected.improvementHint!!.startedMinute.toDouble(), result.improvement.numbers["startedMinute"])
    }

    @Test
    fun `009 고칠 점에도 역산 시각 대신 기록의 실제 시작 시각이 전달된다`() {
        val scenario =
            FatigueScenarios.build("BOUND_CLOCK_OFFSET_WITH_PAUSE") {
                phase(15.0, 360.0, 172.0)
                phase(3.0, 403.2, 160.0)
                phase(12.0, 360.0, 172.0)
                gap(5.0, 60, FatigueGapKind.MANUAL_PAUSE)
            }
        val final =
            FatigueFinalCalculator.calculate(
                scenario.run,
                FatigueEngine.replay(scenario.run, scenario.context()).signals,
                scenario.context(),
                FatigueScenarios.CLOCK_AT,
            )
        val engine = ReportModule.reportJudgementEngine(FatigueScenarios.clock(), ReportRuleSet.Default)
        for (delta in listOf(-60_000L, 0L, 60_000L)) {
            val run =
                scenario.run.copy(
                    tracking =
                        scenario.run.tracking.copy(
                            fatigueSignals = final.signals,
                            fatigueEvaluation = final.evaluation,
                            elapsedMs = scenario.run.tracking.elapsedMs + delta,
                        ),
                )
            val section = ResultScreenModule.fatigueSectionSource().section(run)!!
            val result = engine.evaluate(run, final.evaluation, null)
            assertEquals(15, section.firstSignal!!.startedMinute)
            assertEquals(15.0, result.improvement.numbers["startedMinute"], "elapsedMs 차이=$delta")
            assertEquals(section.improvementHint!!.numbers + ("startedMinute" to 15.0), result.improvement.numbers)
        }
    }
}
