package com.learnrun.app.simulator

import com.learnrun.core.simulator.result.ResultComparator
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T037: 기본 시나리오를 각각 10회 재생하면 공급 입력·기록·구간 전환·피로 신호·코칭 결정의 정규화 결과가 100% 같다(SC-002, FR-008).
 * 일부러 바꾼 fixture와 비교하면 처음 다른 가상 시각과 JSON 경로를 알려 준다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ScenarioDeterminismTest {
    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    private fun play(scenario: Scenario): JsonObject {
        val harness = SimulationHarness(scenario).run()
        return harness.result().toJson(harness.context.startedAt)
    }

    private fun assertRepeatable(name: String) {
        val scenario = load(name)
        val first = play(scenario)
        repeat(RUNS - 1) { run ->
            val mismatch = ResultComparator().firstMismatch(first, play(scenario))
            assertNull("$name ${run + 2}번째 실행이 첫 실행과 다르다: $mismatch", mismatch)
        }
    }

    @Test
    fun `normal-run 10회 결과가 같다`() = assertRepeatable("normal-run")

    @Test
    fun `pace-excursion 10회 결과가 같다`() = assertRepeatable("pace-excursion")

    @Test
    fun `interval-run 10회 결과가 같다`() = assertRepeatable("interval-run")

    @Test
    fun `late-fatigue 10회 결과가 같다`() = assertRepeatable("late-fatigue")

    @Test
    fun `바꾼 fixture는 처음 다른 가상 시각과 경로를 알려 준다`() {
        val original = load("pace-excursion")
        // 빠른 페이스 지정을 10:00에서 10:01로 1초 늦춘다. 그 전 기록은 같고 그 뒤부터 달라진다.
        val shifted =
            original.copy(
                events = original.events.map { if (it.eventId == "fast") it.copy(atMs = it.atMs + 1_000) else it },
            )
        val expected = play(original).getValue("samples")
        val actual = play(shifted).getValue("samples")

        val mismatch = ResultComparator().firstMismatch(expected, actual)

        assertNotNull(mismatch)
        assertTrue("가상 시각 ${mismatch!!.atMs}", mismatch.atMs!! in 600_000L..612_000L)
        assertTrue("경로 ${mismatch.path}", Regex("/\\d+/\\w+").matches(mismatch.path))
        assertTrue(mismatch.expected != mismatch.actual)
        // 처음 다른 샘플 앞까지는 그대로 같다.
        val firstDifferent = mismatch.path.split('/')[1].toInt()
        assertEquals(expected.jsonArray.take(firstDifferent), actual.jsonArray.take(firstDifferent))
    }

    private companion object {
        const val RUNS = 10
    }
}
