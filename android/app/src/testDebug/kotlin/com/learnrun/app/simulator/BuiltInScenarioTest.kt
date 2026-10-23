package com.learnrun.app.simulator

import com.learnrun.core.simulator.result.AssertionEvaluator
import com.learnrun.core.simulator.scenario.Capability
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T033: 기본 시나리오를 실제 엔진으로 재생해 기대 결과(expected.assertions)와 입력 digest를 확인한다.
 * 기대값은 엔진을 돌린 값을 옮긴 것이 아니라 006 규칙에서 정했다. 근거:
 *
 * normal-run(목표 7:00~7:30/km, 25분 유지, 7:15/km로 26분, 오차·바람 없음)
 * - goal-achieved: 이동 26분 ≥ 목표 25분.
 * - no-pause: 페이스가 자동 일시정지 기준(1.5km/h 미만 5초)보다 늘 빠르다.
 * - four-splits: 1,560초 ÷ 435초/km = 3.586km. 기록 split은 1km 구간 3개와 마지막 잔여 구간 1개다(FR-006, SplitCalculator.finish).
 * - split-cues: 안내는 1km를 채운 구간만 한다. 3km는 21:45에 닿아 목표(25:00) 전이라 3번(목표 뒤에는 split 안내를 하지 않는다).
 * - end-by-user: 26:00 저장된 종료 명령 → FinishReason.USER → trackingEndReason USER.
 * - goal-cue-once: 목표 달성 안내는 한 번.
 * - no-fast-cue·no-first-km-cue: 늘 범위 안이라 빠름이 확정되지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BuiltInScenarioTest {
    private fun load(name: String): Scenario {
        val parsed = ScenarioResources.load(name)
        assertTrue("$name: $parsed", parsed is ScenarioParseResult.Valid)
        return (parsed as ScenarioParseResult.Valid).scenario
    }

    private fun verify(name: String) {
        val scenario = load(name)
        val harness = SimulationHarness(scenario).run()
        val result = harness.result()

        assertTrue("$name: 종료 명령으로 끝나야 한다", harness.engine.finished)
        assertEquals("$name 입력 digest", scenario.expected.inputDigest, result.inputDigest)
        val required = scenario.capabilities.filterValues { it == Capability.REQUIRED }.keys
        val outcomes =
            AssertionEvaluator.evaluate(
                scenario.expected.assertions.filter {
                    it.feature in required
                },
                result.toJson(harness.context.startedAt),
            )
        val failed = outcomes.filterNot { it.passed }
        assertTrue("$name 기대 결과 불일치:\n" + failed.joinToString("\n") { "${it.assertion.id}: ${it.message}" }, failed.isEmpty())
    }

    @Test
    fun `normal-run 기대 결과`() = verify("normal-run")

}
