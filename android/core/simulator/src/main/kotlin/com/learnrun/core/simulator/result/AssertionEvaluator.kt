package com.learnrun.core.simulator.result

import com.learnrun.core.simulator.scenario.Assertion
import com.learnrun.core.simulator.scenario.AssertionOperator
import com.learnrun.core.simulator.scenario.AssertionTarget
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** assertion 하나의 결과. 통과면 [message]가 null이다. */
data class AssertionOutcome(
    val assertion: Assertion,
    val actual: JsonElement?,
    val message: String?,
) {
    val passed: Boolean get() = message == null
}

/**
 * 시나리오 expected.assertions를 결과 JSON에 맞춰 본다(scenario-format 기대 결과).
 *
 * 결과 JSON은 target 이름(record·transition·fatigue·report·coaching)을 최상위 키로 가진다. path는 그 아래 JSON Pointer다.
 * - equals: 같은 값인지 [ResultComparator] 정밀도로 본다.
 * - count: 배열 길이. 원소가 가상 시각(정수)이거나 atMs가 있는 객체면 assertion의 atMs 이하인 것만 센다.
 * - absent: 경로가 없거나 null이거나 빈 배열이다.
 */
object AssertionEvaluator {
    fun evaluate(
        assertions: List<Assertion>,
        result: JsonObject,
    ): List<AssertionOutcome> = assertions.map { evaluate(it, result) }

    fun evaluate(
        assertion: Assertion,
        result: JsonObject,
    ): AssertionOutcome {
        val root = result[targetKey(assertion.target)]
        val actual = root?.let { pointer(it, assertion.path) }
        val message =
            when (assertion.operator) {
                AssertionOperator.EQUALS -> {
                    val expected = assertion.value ?: JsonNull
                    when {
                        actual == null -> "${assertion.path} 값이 없다"
                        ResultComparator().firstMismatch(expected, actual) != null -> "기대 $expected, 실제 $actual"
                        else -> null
                    }
                }

                AssertionOperator.COUNT -> {
                    val expected = (assertion.value as JsonPrimitive).content.toLong()
                    val counted = (actual as? JsonArray)?.count { atOf(it)?.let { at -> at <= assertion.atMs } ?: true }?.toLong() ?: 0L
                    if (counted == expected) null else "${assertion.atMs}ms까지 기대 ${expected}건, 실제 ${counted}건"
                }

                AssertionOperator.ABSENT -> {
                    if (actual == null || actual is JsonNull || (actual is JsonArray && actual.isEmpty())) null else "없어야 하는데 $actual 이 있다"
                }
            }
        return AssertionOutcome(assertion, actual, message)
    }

    fun targetKey(target: AssertionTarget): String = target.name.lowercase()

    /** RFC 6901 JSON Pointer. 빈 문자열은 전체다. */
    fun pointer(
        element: JsonElement,
        path: String,
    ): JsonElement? {
        if (path.isEmpty()) return element
        var current: JsonElement = element
        for (raw in path.removePrefix("/").split('/')) {
            val token = raw.replace("~1", "/").replace("~0", "~")
            current =
                when (current) {
                    is JsonObject -> current[token] ?: return null
                    is JsonArray -> token.toIntOrNull()?.let { current.getOrNull(it) } ?: return null
                    else -> return null
                }
        }
        return current
    }

    private fun atOf(element: JsonElement): Long? =
        when (element) {
            is JsonPrimitive -> if (element.isString) null else element.longOrNull
            is JsonObject -> (element["atMs"] as? JsonPrimitive)?.longOrNull
            else -> null
        }
}
