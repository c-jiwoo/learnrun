package com.learnrun.core.simulator.course

import com.learnrun.core.simulator.scenario.ScenarioErrorCode
import com.learnrun.core.simulator.scenario.ScenarioFixtures
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T066: 점 2개 이상, 좌표 범위, 거리 재계산, 겹치는 구간·고도 경계 불일치 거절, 반복 코스 폐경로 조건, 오류는 항목별로 모두 보고한다.
class CourseValidatorTest {
    private fun point(
        lat: Double,
        lon: Double,
        altitude: Double? = 10.0,
    ) = buildJsonObject {
        put("lat", lat)
        put("lon", lon)
        altitude?.let { put("altitudeMeters", it) }
    }

    private fun course(
        points: List<JsonObject> = listOf(point(37.5, 127.0), point(37.5, 127.01), point(37.5, 127.02, 12.0)),
        repeatCount: Int = 1,
        sections: List<JsonObject> = listOf(ScenarioFixtures.section("a", 0.0, 500.0), ScenarioFixtures.section("b", 500.0, 1000.0)),
        extra: Map<String, JsonElement> = emptyMap(),
    ): JsonObject =
        JsonObject(
            buildJsonObject {
                put("courseId", "han-river")
                put("revision", 1)
                put("name", "한강 직선")
                put("points", JsonArray(points))
                put("repeatCount", repeatCount)
                put("sections", JsonArray(sections))
            } + extra,
        )

    private fun errors(json: JsonObject) = (CourseValidator.validate(json) as CourseValidation.Invalid).errors

    @Test
    fun `유효한 코스는 거리를 다시 계산해 받는다`() {
        val result = CourseValidator.validate(course()) as CourseValidation.Valid

        val expected = ScenarioParser.lapDistanceMeters(result.course.points)
        assertEquals(expected, result.course.totalDistanceMeters)
        assertEquals(listOf("a", "b"), result.course.sections.map { it.sectionId })
        assertTrue(result.warnings.isEmpty())
        // 주장한 거리가 다시 계산한 값과 다르면 거절한다.
        val claimed = course(extra = mapOf("totalDistanceMeters" to JsonPrimitive(expected + 5)))
        assertEquals(listOf(ScenarioErrorCode.INVALID_VALUE), errors(claimed).map { it.code })
    }

    @Test
    fun `점 개수와 좌표 범위를 검사한다`() {
        assertEquals(listOf("$.points"), errors(course(points = listOf(point(37.5, 127.0)))).map { it.path })
        val bad = errors(course(points = listOf(point(91.0, 127.0), point(37.5, 181.0))))
        assertEquals(listOf("$.points[0].lat", "$.points[1].lon"), bad.map { it.path })
        assertTrue(bad.all { it.code == ScenarioErrorCode.OUT_OF_RANGE })
        assertEquals(
            listOf(ScenarioErrorCode.INVALID_VALUE),
            errors(course(points = listOf(point(37.5, 127.0), point(37.5, 127.0)), sections = emptyList())).map { it.code },
        )
    }

    @Test
    fun `겹치는 구간과 맞닿은 고도 불일치를 거절한다`() {
        val overlap = course(sections = listOf(ScenarioFixtures.section("a", 0.0, 600.0), ScenarioFixtures.section("b", 500.0, 1000.0)))
        assertEquals(listOf(ScenarioErrorCode.OVERLAPPING_SECTION), errors(overlap).map { it.code })

        val mismatch =
            course(
                sections =
                    listOf(
                        ScenarioFixtures.section("a", 0.0, 500.0, toAltitude = 15.0),
                        ScenarioFixtures.section("b", 500.0, 1000.0, fromAltitude = 10.0),
                    ),
            )
        assertEquals(listOf(ScenarioErrorCode.ALTITUDE_MISMATCH), errors(mismatch).map { it.code })
    }

    @Test
    fun `반복 코스는 폐경로만 받는다`() {
        assertEquals(listOf("$.repeatCount"), errors(course(repeatCount = 2)).map { it.path })

        val loop = listOf(point(37.5, 127.0), point(37.5, 127.01), point(37.51, 127.01), point(37.5, 127.0))
        val valid = CourseValidator.validate(course(points = loop, repeatCount = 3, sections = emptyList())) as CourseValidation.Valid
        assertEquals(3, valid.course.repeatCount)
    }

    @Test
    fun `오류는 항목별로 모두 모은다`() {
        val many =
            course(
                points = listOf(point(91.0, 127.0), point(37.5, 127.01)),
                repeatCount = 0,
                sections = listOf(ScenarioFixtures.section("a", 0.0, 600.0), ScenarioFixtures.section("b", 500.0, 900.0)),
                extra = mapOf("color" to JsonPrimitive("red")),
            )

        val codes = errors(many).map { it.path to it.code }.toSet()

        assertTrue(("$.points[0].lat" to ScenarioErrorCode.OUT_OF_RANGE) in codes, "$codes")
        assertTrue(("$.repeatCount" to ScenarioErrorCode.OUT_OF_RANGE) in codes, "$codes")
        assertTrue(("$.color" to ScenarioErrorCode.UNKNOWN_FIELD) in codes, "$codes")
    }

    @Test
    fun `고도 없는 점은 0m로 가져오고 경고를 남긴다`() {
        val points = listOf(point(37.5, 127.0, altitude = null), point(37.5, 127.01, altitude = null), point(37.5, 127.02))
        val withNull = points.mapIndexed { i, p -> if (i == 1) JsonObject(p + ("altitudeMeters" to JsonNull)) else p }

        val result = CourseValidator.validate(course(points = withNull, sections = emptyList())) as CourseValidation.Valid

        assertEquals(listOf(0.0, 0.0, 10.0), result.course.points.map { it.altitudeMeters })
        assertEquals(listOf("$.points"), result.warnings.map { it.path })
        assertTrue(
            result.warnings
                .single()
                .message
                .contains("2"),
        )
    }

    @Test
    fun `1MiB를 넘는 코스는 읽지 않는다`() {
        val huge =
            buildJsonObject {
                put("courseId", "big")
                put("pad", "x".repeat(CourseValidator.MAX_BYTES))
            }.toString()

        assertEquals(
            listOf(ScenarioErrorCode.SIZE_LIMIT),
            (CourseValidator.validate(huge) as CourseValidation.Invalid).errors.map { it.code },
        )
        assertEquals(
            listOf(ScenarioErrorCode.INVALID_JSON),
            (CourseValidator.validate("{\"courseId\":") as CourseValidation.Invalid).errors.map { it.code },
        )
    }

    @Test
    fun `정규화한 JSON을 다시 읽으면 같은 코스다`() {
        val first = CourseValidator.validate(course()) as CourseValidation.Valid

        val json = CourseValidator.toJson(first.course)
        val again = CourseValidator.validate(json.toString()) as CourseValidation.Valid

        assertEquals(first.course, again.course)
        assertTrue(json.containsKey("totalDistanceMeters"))
        // 시나리오 안의 코스로 넣어도 같은 규칙으로 읽힌다.
        val scenario = ScenarioFixtures.valid().let { JsonObject(it + ("course" to json)) }
        assertTrue(ScenarioParser.parse(scenario.toString()) is ScenarioParseResult.Valid)
    }
}
