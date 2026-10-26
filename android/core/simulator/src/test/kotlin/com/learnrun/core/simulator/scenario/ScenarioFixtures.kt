package com.learnrun.core.simulator.scenario

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 계약 1.0.0을 모두 지키는 30분 시나리오. 테스트는 여기서 한 곳만 바꿔 오류를 만든다. */
object ScenarioFixtures {
    const val END_AT_MS = 1_800_000L

    val initialData: JsonObject =
        buildJsonObject {
            putJsonObject("profile") { put("heightCm", 172.5) }
            putJsonArray("history") {}
            put("checkIn", JsonNull)
            putJsonArray("weather") {}
            putJsonObject("startCondition") { put("mode", "PHONE") }
            put("stage", JsonNull)
            putJsonObject("externalResponses") {
                put("weather", JsonNull)
                put("dem", JsonNull)
                put("watchRetry", JsonNull)
                put("healthConnect", JsonNull)
            }
        }

    fun fatigueCurve(
        enabled: Boolean = false,
        startAtMs: Long = 1_200_000,
    ): JsonObject =
        buildJsonObject {
            put("enabled", enabled)
            put("startAtMs", startAtMs)
            put("durationMs", 300_000)
            put("endPaceSecPerKm", 420.0)
            put("endHeartRateBpm", 170.0)
            put("endCadenceSpm", JsonNull)
        }

    fun section(
        id: String,
        from: Double,
        to: Double,
        fromAltitude: Double = 10.0,
        toAltitude: Double = 10.0,
    ): JsonObject =
        buildJsonObject {
            put("sectionId", id)
            put("fromMeters", from)
            put("toMeters", to)
            put("fromAltitudeMeters", fromAltitude)
            put("toAltitudeMeters", toAltitude)
            put("windFromDegrees", 270.0)
            put("windMps", 3.0)
            put("gpsErrorMeters", 5.0)
            put("gpsOutage", false)
        }

    fun event(
        id: String,
        atMs: Long,
        order: Int,
        kind: String,
        durationMs: Long? = null,
        payload: JsonObject.() -> JsonObject = { this },
    ): JsonObject =
        buildJsonObject {
            put("eventId", id)
            put("atMs", atMs)
            put("order", order)
            put("kind", kind)
            durationMs?.let { put("durationMs", it) }
            put("payload", JsonObject(emptyMap()).payload())
        }

    fun finish(atMs: Long = END_AT_MS): JsonObject = event("finish", atMs, 0, "RUN_COMMAND") { obj("action" to JsonPrimitive("FINISH")) }

    fun obj(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(mapOf(*entries))

    fun valid(): JsonObject =
        buildJsonObject {
            put("schemaVersion", "1.0.0")
            put("scenarioId", "normal-run")
            put("revision", 1)
            put("name", "정상 달리기")
            put("seed", "1")
            put("generatorVersion", "simulator-1")
            putJsonObject("baseline") {
                put("appVersion", "1.0.0-debug")
                putJsonObject("ruleVersions") { put("tracking", "006-1") }
                put("initialDataHash", CanonicalJson.sha256(initialData))
            }
            put("initialData", initialData)
            putJsonObject("clock") {
                put("startedAt", "2026-05-01T06:00:00+09:00")
                put("zoneId", "Asia/Seoul")
                put("monotonicOriginNanos", "1000000000000")
                put("bootCount", 3)
            }
            put("endAtMs", END_AT_MS)
            put("inputIntervalMs", 1000)
            put("initialSpeed", 10)
            putJsonObject("runner") {
                put("fitness", "NORMAL")
                put("basePaceSecPerKm", 360.0)
                put("baseHeartRateBpm", 150.0)
                put("maxHeartRateBpm", 190.0)
                put("baseCadenceSpm", 170.0)
                put("movement", "RUN")
                put("walkPaceSecPerKm", 720.0)
                put("walkCadenceSpm", 100.0)
                putJsonObject("overrides") {
                    put("pace", JsonNull)
                    put("heartRate", JsonNull)
                    put("cadence", JsonNull)
                }
                put("fatigueCurve", fatigueCurve())
            }
            putJsonObject("course") {
                put("courseId", "han-river")
                put("revision", 1)
                put("name", "한강 직선")
                putJsonArray("points") {
                    addJsonObject {
                        put("lat", 37.5)
                        put("lon", 127.0)
                        put("altitudeMeters", 10.0)
                    }
                    addJsonObject {
                        put("lat", 37.5)
                        put("lon", 127.01)
                        put("altitudeMeters", 10.0)
                    }
                    addJsonObject {
                        put("lat", 37.5)
                        put("lon", 127.02)
                        put("altitudeMeters", 12.0)
                    }
                }
                put("repeatCount", 1)
                putJsonArray("sections") {
                    add(section("a", 0.0, 500.0))
                    add(section("b", 500.0, 1000.0))
                }
            }
            putJsonArray("events") {
                add(event("gps-1", 600_000, 0, "GPS_OUTAGE", durationMs = 30_000) { obj("outageId" to JsonPrimitive("gps-1")) })
                add(finish())
            }
            putJsonObject("capabilities") {
                put("tracking", "REQUIRED")
                put("interval", "UNUSED")
                put("fatigue", "UNUSED")
                put("report", "UNUSED")
                put("watch", "UNUSED")
            }
            putJsonObject("comparison") {
                put("precisionVersion", "simulator-1")
                put("recordIdentity", "logical-mapping")
            }
            putJsonObject("expected") {
                put("inputDigest", "0".repeat(64))
                putJsonArray("assertions") {
                    addJsonObject {
                        put("id", "distance")
                        put("feature", "tracking")
                        put("atMs", END_AT_MS)
                        put("target", "record")
                        put("path", "/distanceMeters")
                        put("operator", "equals")
                        put("value", 1700.0)
                    }
                }
            }
        }

    /** `course.sections` 같은 점 경로의 값을 바꾼 사본. [value]가 null이면 키를 지운다. */
    fun JsonObject.with(
        path: String,
        value: JsonElement?,
    ): JsonObject {
        val keys = path.split('.')
        return replace(this, keys, value)
    }

    fun JsonObject.withEvents(vararg events: JsonObject): JsonObject = with("events", buildJsonArray { events.forEach { add(it) } })

    private fun replace(
        obj: JsonObject,
        keys: List<String>,
        value: JsonElement?,
    ): JsonObject {
        val head = keys.first()
        val content = obj.toMutableMap()
        if (keys.size == 1) {
            if (value == null) content.remove(head) else content[head] = value
        } else {
            content[head] = replace(obj.getValue(head) as JsonObject, keys.drop(1), value)
        }
        return JsonObject(content)
    }

    fun JsonObject.events(): JsonArray = getValue("events") as JsonArray
}
