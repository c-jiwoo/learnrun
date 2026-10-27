package com.learnrun.core.simulator.scenario

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

/**
 * RFC 8259 JSON을 엄격하게 읽는다. kotlinx 기본 parser는 중복 키를 마지막 값으로 덮어쓰므로 시나리오 계약(중복 키 거절)을 지키려고 따로 둔다.
 * 숫자는 원래 표기를 그대로 보존한다. 중복 키는 모두 모아 알리고, 문법 오류는 그 자리에서 멈춘다.
 */
internal class StrictJson private constructor(
    private val text: String,
) {
    private var pos = 0
    private val duplicates = mutableListOf<ScenarioError>()

    class Result(
        val element: JsonElement?,
        val errors: List<ScenarioError>,
    )

    private class SyntaxError(
        val path: String,
        override val message: String,
    ) : Exception(message)

    private fun read(): Result =
        try {
            skipWhitespace()
            val element = value("$", 0)
            skipWhitespace()
            if (pos != text.length) throw SyntaxError("$", "JSON 값 뒤에 남은 문자가 있다(위치 $pos)")
            Result(element, duplicates.toList())
        } catch (e: SyntaxError) {
            Result(null, duplicates + ScenarioError(e.path, ScenarioErrorCode.INVALID_JSON, e.message))
        }

    private fun value(
        path: String,
        depth: Int,
    ): JsonElement {
        if (depth > MAX_DEPTH) throw SyntaxError(path, "중첩이 ${MAX_DEPTH}단계를 넘는다")
        if (pos >= text.length) throw SyntaxError(path, "JSON이 중간에 끝났다")
        return when (val c = text[pos]) {
            '{' -> obj(path, depth)
            '[' -> array(path, depth)
            '"' -> JsonPrimitive(string(path))
            't' -> literal("true", path).let { JsonPrimitive(true) }
            'f' -> literal("false", path).let { JsonPrimitive(false) }
            'n' -> literal("null", path).let { JsonNull }
            else -> if (c == '-' || c in '0'..'9') number(path) else throw SyntaxError(path, "알 수 없는 문자 '$c'(위치 $pos)")
        }
    }

    private fun obj(
        path: String,
        depth: Int,
    ): JsonObject {
        pos++
        val content = LinkedHashMap<String, JsonElement>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return JsonObject(content)
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') throw SyntaxError(path, "객체 키는 문자열이어야 한다(위치 $pos)")
            val key = string(path)
            val childPath = "$path.$key"
            skipWhitespace()
            expect(':', path)
            skipWhitespace()
            val child = value(childPath, depth + 1)
            if (key in content) {
                duplicates += ScenarioError(childPath, ScenarioErrorCode.DUPLICATE_KEY, "같은 키 '$key'가 두 번 나온다")
            } else {
                content[key] = child
            }
            skipWhitespace()
            when (peek()) {
                ',' -> {
                    pos++
                }

                '}' -> {
                    pos++
                    return JsonObject(content)
                }

                else -> {
                    throw SyntaxError(path, "객체에 ',' 또는 '}'가 필요하다(위치 $pos)")
                }
            }
        }
    }

    private fun array(
        path: String,
        depth: Int,
    ): JsonArray {
        pos++
        val items = mutableListOf<JsonElement>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return JsonArray(items)
        }
        while (true) {
            skipWhitespace()
            items += value("$path[${items.size}]", depth + 1)
            skipWhitespace()
            when (peek()) {
                ',' -> {
                    pos++
                }

                ']' -> {
                    pos++
                    return JsonArray(items)
                }

                else -> {
                    throw SyntaxError(path, "배열에 ',' 또는 ']'가 필요하다(위치 $pos)")
                }
            }
        }
    }

    private fun string(path: String): String {
        pos++
        val out = StringBuilder()
        while (true) {
            if (pos >= text.length) throw SyntaxError(path, "문자열이 닫히지 않았다")
            val c = text[pos++]
            when {
                c == '"' -> return out.toString()
                c == '\\' -> out.append(escape(path))
                c < ' ' -> throw SyntaxError(path, "문자열 안에 제어 문자가 있다(위치 ${pos - 1})")
                else -> out.append(c)
            }
        }
    }

    private fun escape(path: String): Char {
        if (pos >= text.length) throw SyntaxError(path, "escape가 중간에 끝났다")
        return when (val c = text[pos++]) {
            '"' -> {
                '"'
            }

            '\\' -> {
                '\\'
            }

            '/' -> {
                '/'
            }

            'b' -> {
                '\b'
            }

            'f' -> {
                '\u000C'
            }

            'n' -> {
                '\n'
            }

            'r' -> {
                '\r'
            }

            't' -> {
                '\t'
            }

            'u' -> {
                if (pos + 4 > text.length) throw SyntaxError(path, "\\u escape가 짧다")
                val hex = text.substring(pos, pos + 4)
                pos += 4
                hex.toIntOrNull(16)?.toChar() ?: throw SyntaxError(path, "\\u escape가 16진수가 아니다: $hex")
            }

            else -> {
                throw SyntaxError(path, "지원하지 않는 escape '\\$c'")
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun number(path: String): JsonPrimitive {
        val start = pos
        if (peek() == '-') pos++
        when {
            peek() == '0' -> pos++
            peek() in '1'..'9' -> while (peek() in '0'..'9') pos++
            else -> throw SyntaxError(path, "숫자 형식이 아니다(위치 $start)")
        }
        if (peek() == '.') {
            pos++
            if (peek() !in '0'..'9') throw SyntaxError(path, "소수점 뒤에 숫자가 없다(위치 $start)")
            while (peek() in '0'..'9') pos++
        }
        if (peek() == 'e' || peek() == 'E') {
            pos++
            if (peek() == '+' || peek() == '-') pos++
            if (peek() !in '0'..'9') throw SyntaxError(path, "지수에 숫자가 없다(위치 $start)")
            while (peek() in '0'..'9') pos++
        }
        return JsonUnquotedLiteral(text.substring(start, pos))
    }

    private fun literal(
        word: String,
        path: String,
    ) {
        if (!text.startsWith(word, pos)) throw SyntaxError(path, "알 수 없는 값(위치 $pos)")
        pos += word.length
    }

    private fun expect(
        c: Char,
        path: String,
    ) {
        if (peek() != c) throw SyntaxError(path, "'$c'가 필요하다(위치 $pos)")
        pos++
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

    private fun skipWhitespace() {
        while (pos < text.length && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
    }

    companion object {
        private const val MAX_DEPTH = 64

        fun parse(text: String): Result = StrictJson(text.removePrefix("")).read()
    }
}
