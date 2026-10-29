package com.learnrun.app.simulator.judge

import com.learnrun.app.simulator.SimulationHarness
import com.learnrun.app.simulator.toJson
import com.learnrun.core.simulator.result.AssertionEvaluator
import com.learnrun.core.simulator.scenario.Capability
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T082(SC-010): 앱 경로의 판정이 JVM 판정과 항목별로 같다.
 * 앱은 실행 로그(run.event·coaching.decision REQUESTED·fatigue.signal)와 종료 기록으로 결과를 조립한다. 여기서는 harness가 만든 같은 실행을
 * 그 로그 모양으로 바꿔 앱 경로에 넣고, harness 결과 JSON을 바로 판정한 값과 비교한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class JudgementParityTest {
    private fun verify(name: String) {
        val scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario
        val harness = SimulationHarness(scenario).run()
        val startedAt = harness.context.startedAt
        val required = scenario.capabilities.filterValues { it == Capability.REQUIRED }.keys
        val assertions = scenario.expected.assertions.filter { it.feature in required }

        val jvm = AssertionEvaluator.evaluate(assertions, harness.result().toJson(startedAt)).map { it.passed }

        val log =
            harness.events.map { (atMs, event) ->
                LoggedEvent(
                    atMs,
                    ExecutionJudge.RUN_EVENT,
                    JsonObject(mapOf("type" to JsonPrimitive(event::class.simpleName), "detail" to JsonPrimitive(event.toString()))),
                )
            } +
                harness.coaching.map { (atMs, request) ->
                    LoggedEvent(
                        atMs,
                        ExecutionJudge.COACHING,
                        JsonObject(
                            mapOf(
                                "outcome" to JsonPrimitive(ExecutionJudge.REQUESTED),
                                "phraseKey" to JsonPrimitive(request.phraseKey),
                                "source" to JsonPrimitive(request.source.name),
                            ),
                        ),
                    )
                } +
                harness.fatigueSignals.map { (atMs, signal) ->
                    LoggedEvent(
                        atMs,
                        ExecutionJudge.FATIGUE,
                        JsonObject(
                            mapOf(
                                "kind" to JsonPrimitive(signal.kind.name),
                                "causes" to JsonArray(signal.causes.map(::JsonPrimitive)),
                                "closed" to JsonPrimitive(signal.endedAt != null),
                            ),
                        ),
                    )
                }
        val app =
            ExecutionJudge
                .judge(
                    assertions,
                    ComparisonMode.Enabled,
                    judgedAtMs = scenario.endAtMs,
                    result = ExecutionJudge.resultFrom(log.sortedBy { it.atMs }, harness.store.finished.lastOrNull()).toJson(startedAt),
                ).items
                .map { it.result == ItemResult.PASS }

        assertEquals("$name 항목별 판정", jvm, app)
    }

    @Test
    fun `normal-run`() = verify("normal-run")

    @Test
    fun `pace-excursion`() = verify("pace-excursion")

    @Test
    fun `interval-run`() = verify("interval-run")

    @Test
    fun `late-fatigue`() = verify("late-fatigue")

    @Test
    fun `gps-outage`() = verify("gps-outage")
}
