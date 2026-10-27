package com.learnrun.app.simulator.storage

import com.learnrun.core.simulator.course.CourseResources
import com.learnrun.core.simulator.scenario.ScenarioErrorCode
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// T067: 기본 코스·GPX 변환 코스를 구간 설정과 함께 저장·재로드하면 경로·구간·반복이 같다.
// 검증 실패·1MiB 초과면 저장된 코스를 유지하고, 실행 중 저장한 코스는 지금 실행에 반영되지 않는다.
class CourseStoreTest {
    @TempDir
    lateinit var dir: File

    private val store by lazy { CourseStore(File(dir, "courses")) }

    private fun section(
        id: String,
        from: Double,
        to: Double,
        fromAltitude: Double,
        toAltitude: Double,
        outage: Boolean = false,
    ) = buildJsonObject {
        put("sectionId", id)
        put("fromMeters", from)
        put("toMeters", to)
        put("fromAltitudeMeters", fromAltitude)
        put("toAltitudeMeters", toAltitude)
        put("windFromDegrees", 270.0)
        put("windMps", 4.5)
        put("gpsErrorMeters", 8.0)
        put("gpsOutage", outage)
    }

    private fun withSections(
        course: JsonObject,
        vararg sections: JsonObject,
    ) = JsonObject(course + ("sections" to JsonArray(sections.toList())))

    // 브라우저 gpx.js가 만드는 모양. 고도 없는 점과 시간 필드 없는 좌표만 온다.
    private fun gpxCourse(): JsonObject =
        Json
            .parseToJsonElement(
                """
                {"courseId":"gpx-river","revision":1,"name":"강변 GPX","repeatCount":1,"sections":[],
                 "points":[{"lat":37.52,"lon":126.93},{"lat":37.521,"lon":126.94,"altitudeMeters":12.5},{"lat":37.522,"lon":126.95}]}
                """.trimIndent(),
            ).jsonObject

    @Test
    fun `기본 코스와 GPX 코스를 구간 설정과 함께 저장하고 다시 읽으면 같다`() {
        val hill = Json.parseToJsonElement(CourseResources.text("hill")).jsonObject
        val hillWithSections =
            withSections(hill, section("up", 0.0, 500.0, 10.0, 25.0), section("tunnel", 500.0, 700.0, 25.0, 31.0, outage = true))

        val saved = store.save(hillWithSections.toString()) as CourseStore.SaveResult.Saved
        val gpx = store.save(withSections(gpxCourse(), section("wind", 100.0, 400.0, 0.0, 0.0))) as CourseStore.SaveResult.Saved

        val reloadedHill = store.load("hill")!!
        assertEquals(saved.course, reloadedHill)
        assertEquals(listOf("up", "tunnel"), reloadedHill.sections.map { it.sectionId })
        assertEquals(2, reloadedHill.repeatCount)
        assertEquals(hill["points"]!!.let { (it as JsonArray).size }, reloadedHill.points.size)
        assertEquals(gpx.course, store.load("gpx-river"))
        assertEquals(listOf("ALTITUDE_MISSING"), gpx.warnings.map { it.code })
        // 다시 읽어도 같은 내용으로 남는다.
        assertEquals(listOf(gpx.course, saved.course).sortedBy { it.courseId }, CourseStore(File(dir, "courses")).list())
        assertEquals(gpx.course, store.next())
    }

    @Test
    fun `검증에 실패하거나 1MiB를 넘으면 저장된 코스를 유지한다`() {
        val flat = Json.parseToJsonElement(CourseResources.text("flat-5k")).jsonObject
        store.save(flat)
        val file = File(dir, "courses/flat-5k.json")
        val before = file.readText()

        val overlap = withSections(flat, section("a", 0.0, 600.0, 8.0, 8.0), section("b", 500.0, 900.0, 8.0, 8.0))
        val rejected = store.save(overlap) as CourseStore.SaveResult.Rejected
        assertEquals(listOf(ScenarioErrorCode.OVERLAPPING_SECTION), rejected.errors.map { it.code })

        val huge = JsonObject(flat + ("name" to JsonPrimitive("x".repeat(1024 * 1024))))
        assertEquals(listOf(ScenarioErrorCode.SIZE_LIMIT), (store.save(huge) as CourseStore.SaveResult.Rejected).errors.map { it.code })
        assertEquals(
            listOf(ScenarioErrorCode.SIZE_LIMIT),
            (store.save(huge.toString()) as CourseStore.SaveResult.Rejected).errors.map { it.code },
        )

        val badId = JsonObject(flat + ("courseId" to JsonPrimitive("../escape")))
        assertEquals(listOf("$.courseId"), (store.save(badId) as CourseStore.SaveResult.Rejected).errors.map { it.path })

        assertEquals(before, file.readText())
        assertEquals("flat-5k", store.next()!!.courseId)
        assertEquals(listOf("flat-5k.json", "next.txt"), File(dir, "courses").list()!!.sorted())
    }

    @Test
    fun `실행 중 저장한 코스는 지금 실행에 반영되지 않는다`() {
        val base = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario
        assertEquals(base, store.applyTo(base))
        store.save(Json.parseToJsonElement(CourseResources.text("track-400m")).jsonObject)

        val running = store.applyTo(base)
        assertEquals("track-400m", running.course.courseId)

        store.save(Json.parseToJsonElement(CourseResources.text("hill")).jsonObject)

        assertEquals("track-400m", running.course.courseId)
        assertEquals("hill", store.applyTo(base).course.courseId)
        assertNull(store.load("missing"))
        assertTrue(base.course.courseId != "hill")
    }
}
