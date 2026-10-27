package com.learnrun.core.simulator.course

import com.learnrun.core.simulator.scenario.CoursePoint
import com.learnrun.core.simulator.scenario.CourseSection
import com.learnrun.core.simulator.scenario.ScenarioError
import com.learnrun.core.simulator.scenario.ScenarioErrorCode
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.StrictJson
import com.learnrun.core.simulator.scenario.VirtualCourse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 정규화하며 바꾼 값 알림. 오류가 아니라 받아들이되 개발자가 확인할 값이다. */
data class CourseWarning(
    val path: String,
    val code: String,
    val message: String,
)

sealed interface CourseValidation {
    data class Valid(
        val course: VirtualCourse,
        val warnings: List<CourseWarning>,
    ) : CourseValidation

    /** 오류가 하나라도 있으면 아무것도 받아들이지 않는다. */
    data class Invalid(
        val errors: List<ScenarioError>,
    ) : CourseValidation
}

/**
 * 다음 실행에 쓸 코스 검증기(T069, data-model 3절). 시나리오 parser의 코스 규칙을 그대로 쓰고, 그 앞에서 구간 설정을 정규화한다.
 *
 * - 고도가 없거나 null인 점은 0m 평지로 바꾸고 경고를 남긴다(GPX 고도 누락).
 * - 입력의 `warnings`는 응답에만 쓰는 값이라 읽지 않는다. `totalDistanceMeters`는 다시 계산한 값과 같을 때만 받는다.
 * - 구간은 fromMeters 순서로 정렬한다. 겹침·고도 경계 불일치·범위 오류는 parser가 항목별로 모두 알린다.
 */
object CourseValidator {
    /** WS 프레임 한도와 같다(web-protocol 6절). */
    const val MAX_BYTES = 1024 * 1024

    fun validate(text: String): CourseValidation {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return CourseValidation.Invalid(listOf(ScenarioError("$", ScenarioErrorCode.SIZE_LIMIT, "코스는 ${MAX_BYTES}바이트 이하여야 한다")))
        }
        val json = StrictJson.parse(text)
        val root = json.element
        if (json.errors.isNotEmpty() || root == null) return CourseValidation.Invalid(json.errors)
        if (root !is JsonObject) {
            return CourseValidation.Invalid(listOf(ScenarioError("$", ScenarioErrorCode.INVALID_VALUE, "코스는 JSON 객체여야 한다")))
        }
        return validate(root)
    }

    fun validate(json: JsonObject): CourseValidation {
        val warnings = mutableListOf<CourseWarning>()
        val normalized = normalize(json, warnings)
        val (course, errors) = ScenarioParser.parseCourse(normalized)
        return if (course != null) CourseValidation.Valid(course, warnings) else CourseValidation.Invalid(errors)
    }

    private fun normalize(
        json: JsonObject,
        warnings: MutableList<CourseWarning>,
    ): JsonObject {
        val entries = json.toMutableMap()
        entries.remove("warnings")
        val points = json["points"] as? JsonArray
        if (points != null) {
            var filled = 0
            entries["points"] =
                JsonArray(
                    points.map { point ->
                        if (point is JsonObject && (point["altitudeMeters"] == null || point["altitudeMeters"] is JsonNull)) {
                            filled++
                            JsonObject(point + ("altitudeMeters" to JsonPrimitive(0.0)))
                        } else {
                            point
                        }
                    },
                )
            if (filled > 0) warnings += CourseWarning("$.points", "ALTITUDE_MISSING", "고도 없는 점 ${filled}개를 0m 평지로 가져왔다")
        }
        return JsonObject(entries)
    }

    /** 저장·전송용 코스 JSON. 다시 계산한 totalDistanceMeters를 넣는다. */
    fun toJson(
        course: VirtualCourse,
        warnings: List<CourseWarning> = emptyList(),
    ): JsonObject {
        val entries =
            mutableMapOf<String, JsonElement>(
                "courseId" to JsonPrimitive(course.courseId),
                "revision" to JsonPrimitive(course.revision),
                "name" to JsonPrimitive(course.name),
                "points" to JsonArray(course.points.map(::pointJson)),
                "totalDistanceMeters" to JsonPrimitive(course.totalDistanceMeters),
                "repeatCount" to JsonPrimitive(course.repeatCount),
                "sections" to JsonArray(course.sections.map(::sectionJson)),
            )
        if (warnings.isNotEmpty()) {
            entries["warnings"] =
                JsonArray(
                    warnings.map {
                        JsonObject(
                            mapOf(
                                "path" to JsonPrimitive(it.path),
                                "code" to JsonPrimitive(it.code),
                                "message" to JsonPrimitive(it.message),
                            ),
                        )
                    },
                )
        }
        return JsonObject(entries)
    }

    private fun pointJson(point: CoursePoint) =
        JsonObject(
            mapOf(
                "lat" to JsonPrimitive(point.lat),
                "lon" to JsonPrimitive(point.lon),
                "altitudeMeters" to JsonPrimitive(point.altitudeMeters),
            ),
        )

    private fun sectionJson(section: CourseSection) =
        JsonObject(
            mapOf(
                "sectionId" to JsonPrimitive(section.sectionId),
                "fromMeters" to JsonPrimitive(section.fromMeters),
                "toMeters" to JsonPrimitive(section.toMeters),
                "fromAltitudeMeters" to JsonPrimitive(section.fromAltitudeMeters),
                "toAltitudeMeters" to JsonPrimitive(section.toAltitudeMeters),
                "windFromDegrees" to JsonPrimitive(section.windFromDegrees),
                "windMps" to JsonPrimitive(section.windMps),
                "gpsErrorMeters" to JsonPrimitive(section.gpsErrorMeters),
                "gpsOutage" to JsonPrimitive(section.gpsOutage),
            ),
        )
}
