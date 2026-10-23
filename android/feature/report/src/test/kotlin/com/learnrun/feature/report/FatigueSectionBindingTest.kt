package com.learnrun.feature.report

import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.report.ReportRuleSet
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
}
