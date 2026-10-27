package com.learnrun.core.simulator.result

import com.learnrun.core.simulator.scenario.Assertion
import com.learnrun.core.simulator.scenario.AssertionOperator
import com.learnrun.core.simulator.scenario.AssertionTarget
import com.learnrun.core.simulator.scenario.Feature
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 시나리오 기대 결과(equals·count·absent)를 결과 JSON의 target·JSON Pointer로 본다.
class AssertionEvaluatorTest {
    private val result =
        Json
            .parseToJsonElement(
                """
                {
                  "record": {"distanceMeters": 3586.2071234, "pauses": [], "splits": [{"index":1},{"index":2},{"index":3}], "trackingEndReason": "USER"},
                  "coaching": {"split.km": [435000, 870000, 1305000], "goal.completed": [1500000]}
                }
                """.trimIndent(),
            ).jsonObject

    private fun assertion(
        target: AssertionTarget,
        path: String,
        operator: AssertionOperator,
        value: JsonElement? = null,
        atMs: Long = 1_560_000,
    ) = Assertion("a", Feature.TRACKING, atMs, target, path, operator, value)

    @Test
    fun `equals는 결과 비교 정밀도로 본다`() {
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.RECORD, "/distanceMeters", AssertionOperator.EQUALS, JsonPrimitive(3586.2071231)),
                    result,
                ).passed,
        )
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.RECORD, "/trackingEndReason", AssertionOperator.EQUALS, JsonPrimitive("USER")),
                    result,
                ).passed,
        )
        val wrong =
            AssertionEvaluator.evaluate(
                assertion(AssertionTarget.RECORD, "/trackingEndReason", AssertionOperator.EQUALS, JsonPrimitive("GOAL")),
                result,
            )
        assertFalse(wrong.passed)
        assertEquals(JsonPrimitive("USER"), wrong.actual)
    }

    @Test
    fun `count는 배열 길이이고 가상 시각이 있으면 assertion 시각까지만 센다`() {
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.RECORD, "/splits", AssertionOperator.COUNT, JsonPrimitive(3)),
                    result,
                ).passed,
        )
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.COACHING, "/split.km", AssertionOperator.COUNT, JsonPrimitive(3)),
                    result,
                ).passed,
        )
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.COACHING, "/split.km", AssertionOperator.COUNT, JsonPrimitive(2), atMs = 900_000),
                    result,
                ).passed,
        )
        // 없는 경로는 0건이다.
        assertTrue(
            AssertionEvaluator
                .evaluate(
                    assertion(AssertionTarget.COACHING, "/pace.fast", AssertionOperator.COUNT, JsonPrimitive(0)),
                    result,
                ).passed,
        )
    }

    @Test
    fun `absent는 경로가 없거나 비어 있으면 통과한다`() {
        assertTrue(AssertionEvaluator.evaluate(assertion(AssertionTarget.COACHING, "/pace.fast", AssertionOperator.ABSENT), result).passed)
        assertTrue(AssertionEvaluator.evaluate(assertion(AssertionTarget.RECORD, "/pauses", AssertionOperator.ABSENT), result).passed)
        assertFalse(
            AssertionEvaluator.evaluate(assertion(AssertionTarget.COACHING, "/goal.completed", AssertionOperator.ABSENT), result).passed,
        )
    }

    @Test
    fun `JSON Pointer는 escape와 배열 index를 따른다`() {
        val element = Json.parseToJsonElement("""{"a/b": {"c~d": [10, 20]}}""")

        assertEquals(JsonPrimitive(20), AssertionEvaluator.pointer(element, "/a~1b/c~0d/1"))
        assertEquals(null, AssertionEvaluator.pointer(element, "/a~1b/missing"))
    }
}
