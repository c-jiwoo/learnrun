package com.learnrun.app.simulator

import com.learnrun.core.domain.tracking.RunSample
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant

/**
 * 비교·assertion용 결과 JSON. 최상위 키는 assertion target(record·transition·fatigue·report·coaching)과 비교 전용 항목(inputDigest·samples·voiceLogs)이다.
 * - record: 종료 확정한 001 TrackingDto 그대로.
 * - coaching: phraseKey → 요청한 가상 시각(ms) 배열. 실제 발화(voiceLogs)와 따로다.
 * - transition: 엔진 이벤트 종류 → 가상 시각(ms) 배열. events는 같은 이벤트의 전체 내용(비교용)이다.
 * 실제 실행 시각·실행 ID는 넣지 않는다. 기록 안의 runId는 ResultComparator의 runMapping으로 논리 ID로 바꿔 비교한다.
 */
fun SimulationResult.toJson(startedAt: Instant): JsonObject =
    JsonObject(
        mapOf(
            "inputDigest" to JsonPrimitive(inputDigest),
            "record" to (finished?.let { Json.parseToJsonElement(it) } ?: JsonNull),
            "coaching" to
                JsonObject(
                    coaching
                        .groupBy { it.phraseKey }
                        .toSortedMap()
                        .mapValues { (_, decisions) -> JsonArray(decisions.map { JsonPrimitive(it.atMs) }) },
                ),
            "transition" to
                JsonObject(
                    events
                        .groupBy { (_, event) -> event::class.simpleName ?: "Unknown" }
                        .toSortedMap()
                        .mapValues { (_, list) -> JsonArray(list.map { (atMs, _) -> JsonPrimitive(atMs) }) },
                ),
            "events" to
                JsonArray(
                    events.map { (atMs, event) ->
                        JsonObject(
                            mapOf(
                                "atMs" to JsonPrimitive(atMs),
                                "type" to JsonPrimitive(event::class.simpleName),
                                "detail" to JsonPrimitive(event.toString()),
                            ),
                        )
                    },
                ),
            "fatigue" to
                JsonArray(
                    fatigue.map {
                        JsonObject(
                            mapOf(
                                "atMs" to JsonPrimitive(it.atMs),
                                "kind" to JsonPrimitive(it.kind),
                                "causes" to JsonArray(it.causes.map(::JsonPrimitive)),
                                "closed" to JsonPrimitive(it.closed),
                            ),
                        )
                    },
                ),
            "report" to JsonNull,
            "samples" to JsonArray(samples.map { it.toJson(startedAt) }),
            "voiceLogs" to
                JsonArray(
                    voiceLogs.map {
                        JsonObject(
                            mapOf(
                                "atMs" to JsonPrimitive(it.atMs),
                                "phraseKey" to JsonPrimitive(it.phraseKey),
                                "text" to JsonPrimitive(it.text),
                            ),
                        )
                    },
                ),
        ),
    )

private fun RunSample.toJson(startedAt: Instant): JsonElement =
    JsonObject(
        mapOf(
            "atMs" to JsonPrimitive(Duration.between(startedAt, at).toMillis()),
            "elapsedMs" to JsonPrimitive(elapsedMs),
            "movingMs" to JsonPrimitive(movingMs),
            "distanceMeters" to JsonPrimitive(distanceMeters),
            "speedMps" to number(speedMps),
            "paceSecPerKm" to number(paceSecPerKm),
            "cadenceSpm" to number(cadenceSpm),
            "cadenceSource" to text(cadenceSource),
            "heartRateBpm" to number(heartRateBpm),
            "altitudeMeters" to number(altitudeMeters),
            "excluded" to JsonPrimitive(excluded),
            "excludedReason" to text(excludedReason),
            "policyTag" to text(policyTag),
            "paceState" to text(paceState),
            "liveGap" to text(liveGap),
        ),
    )

private fun number(value: Number?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

private fun text(value: Any?): JsonElement = value?.let { JsonPrimitive(it.toString()) } ?: JsonNull
