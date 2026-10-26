package com.learnrun.core.simulator.scenario

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.security.MessageDigest

/**
 * 해시용 정규 JSON(scenario-format initialDataHash). 키는 정렬하고 배열 순서는 유지하며 공백은 넣지 않는다.
 * 숫자는 같은 값이면 같은 표기가 되게 지수·끝자리 0을 없앤 십진 표기로 바꾼다(1.50, 1.5e0 → 1.5, 2.0 → 2).
 * 필드 의미별 정밀도 반올림은 결과 비교(ResultComparator)가 맡는다. 여기서는 표기만 맞춘다.
 */
object CanonicalJson {
    fun write(element: JsonElement): String = StringBuilder().also { append(it, element) }.toString()

    fun sha256(element: JsonElement): String = sha256Hex(write(element))

    fun sha256Hex(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun append(
        out: StringBuilder,
        element: JsonElement,
    ) {
        when (element) {
            is JsonObject -> {
                out.append('{')
                element.keys.sorted().forEachIndexed { i, key ->
                    if (i > 0) out.append(',')
                    appendString(out, key)
                    out.append(':')
                    append(out, element.getValue(key))
                }
                out.append('}')
            }

            is JsonArray -> {
                out.append('[')
                element.forEachIndexed { i, item ->
                    if (i > 0) out.append(',')
                    append(out, item)
                }
                out.append(']')
            }

            JsonNull -> {
                out.append("null")
            }

            is JsonPrimitive -> {
                when {
                    element.isString -> appendString(out, element.content)
                    element.content == "true" || element.content == "false" -> out.append(element.content)
                    else -> out.append(number(element.content))
                }
            }
        }
    }

    private fun number(raw: String): String {
        val value = BigDecimal(raw).stripTrailingZeros()
        return if (value.signum() == 0) "0" else value.toPlainString()
    }

    private fun appendString(
        out: StringBuilder,
        value: String,
    ) {
        out.append('"')
        for (c in value) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }
}
