package com.learnrun.core.simulator.result

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.math.BigDecimal
import java.math.RoundingMode

/** 처음 다른 곳. [path]는 JSON Pointer이고, 없는 쪽 값은 null이다. */
data class Mismatch(
    val atMs: Long?,
    val path: String,
    val expected: JsonElement?,
    val actual: JsonElement?,
)

/**
 * 결과 비교기(scenario-format comparison, simulator-1 정밀도).
 * - 실행 식별자·실제 시각 키([excludedKeys])는 어디에 있든 비교하지 않는다.
 * - 실제 001 runId는 [runMapping]으로 논리 ID로 바꾼 뒤 비교한다.
 * - 정수 표기끼리는 그대로, 소수는 키 이름별 자리수로 half-even 반올림해 같으면 같다. 임의 허용 오차는 두지 않는다.
 * - 문서 순서로 훑어 처음 다른 곳 하나를 가장 가까운 상위 객체의 atMs와 함께 돌려준다. 결과 배열은 가상 시각 순서라 가장 이른 불일치다.
 */
class ResultComparator(
    private val runMapping: Map<String, String> = emptyMap(),
    private val excludedKeys: Set<String> = DEFAULT_EXCLUDED_KEYS,
) {
    fun firstMismatch(
        expected: JsonElement,
        actual: JsonElement,
    ): Mismatch? = compare(expected, mapIds(actual), "", null)

    private fun compare(
        expected: JsonElement,
        actual: JsonElement,
        path: String,
        atMs: Long?,
    ): Mismatch? =
        when {
            expected is JsonObject && actual is JsonObject -> compareObjects(expected, actual, path, atMsOf(expected) ?: atMs)
            expected is JsonArray && actual is JsonArray -> compareArrays(expected, actual, path, atMs)
            expected is JsonPrimitive && actual is JsonPrimitive && samePrimitive(expected, actual, path) -> null
            else -> Mismatch(atMs, path, expected, actual)
        }

    private fun compareObjects(
        expected: JsonObject,
        actual: JsonObject,
        path: String,
        atMs: Long?,
    ): Mismatch? {
        val keys = (expected.keys + actual.keys).filter { it !in excludedKeys }.distinct()
        // 문서 순서를 지키되 기대 쪽 키를 먼저 본다.
        val ordered = expected.keys.filter { it in keys } + keys.filter { it !in expected.keys }
        for (key in ordered) {
            val child = "$path/${escape(key)}"
            val e = expected[key]
            val a = actual[key]
            if (e == null || a == null) return Mismatch(atMs, child, e, a)
            compare(e, a, child, atMs)?.let { return it }
        }
        return null
    }

    private fun compareArrays(
        expected: JsonArray,
        actual: JsonArray,
        path: String,
        atMs: Long?,
    ): Mismatch? {
        for (i in 0 until maxOf(expected.size, actual.size)) {
            val e = expected.getOrNull(i)
            val a = actual.getOrNull(i)
            val itemAt = (e as? JsonObject)?.let(::atMsOf) ?: (a as? JsonObject)?.let(::atMsOf) ?: atMs
            if (e == null || a == null) return Mismatch(itemAt, "$path/$i", e, a)
            compare(e, a, "$path/$i", atMs)?.let { return it }
        }
        return null
    }

    private fun samePrimitive(
        expected: JsonPrimitive,
        actual: JsonPrimitive,
        path: String,
    ): Boolean {
        if (expected is JsonNull || actual is JsonNull) return expected is JsonNull && actual is JsonNull
        if (expected.isString || actual.isString) return expected.isString && actual.isString && expected.content == actual.content
        if (isBoolean(expected) || isBoolean(actual)) return expected.content == actual.content
        val e = BigDecimal(expected.content)
        val a = BigDecimal(actual.content)
        if (isInteger(expected) && isInteger(actual)) return e.compareTo(a) == 0
        val scale = scaleFor(path.substringAfterLast('/'))
        return e.setScale(scale, RoundingMode.HALF_EVEN).compareTo(a.setScale(scale, RoundingMode.HALF_EVEN)) == 0
    }

    private fun mapIds(element: JsonElement): JsonElement =
        when (element) {
            is JsonObject -> JsonObject(element.mapValues { (_, value) -> mapIds(value) })
            is JsonArray -> JsonArray(element.map(::mapIds))
            is JsonPrimitive -> if (element.isString) runMapping[element.content]?.let(::JsonPrimitive) ?: element else element
        }

    private fun atMsOf(obj: JsonObject): Long? = (obj["atMs"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

    private fun isBoolean(primitive: JsonPrimitive) = !primitive.isString && (primitive.content == "true" || primitive.content == "false")

    private fun isInteger(primitive: JsonPrimitive) = primitive.content.none { it == '.' || it == 'e' || it == 'E' }

    private fun escape(key: String) = key.replace("~", "~0").replace("/", "~1")

    companion object {
        val DEFAULT_EXCLUDED_KEYS = setOf("simulationId", "executionId", "realAt", "realAtMs", "receivedAt", "createdAtReal")

        /** 키 이름별 비교 자리수. 좌표 7, 심박·케이던스 3, 나머지(거리·고도·속도·페이스 등) 6. */
        fun scaleFor(key: String): Int {
            val name = key.lowercase()
            return when {
                name == "lat" || name == "lon" || name.contains("latitude") || name.contains("longitude") -> 7
                name.contains("heartrate") || name.contains("cadence") -> 3
                else -> 6
            }
        }
    }
}
