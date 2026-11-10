package com.learnrun.core.simulator.scenario

import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.course.CourseValidator
import com.learnrun.core.simulator.input.InputGenerator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * 조작 이력을 합친 새 scenario revision을 만든다(T063, scenario-format "이벤트와 종료").
 *
 * 원본 JSON은 그대로 두고 events에 실제 적용한 명령만 적용 시각·order로 끼워 넣는다. 거절·미적용 명령과 배속·정지는 넣지 않는다.
 * 앱에서 러너 기본값을 고쳐 실행했으면 [runner]로 runner를, 준비한 코스로 실행했으면 [course]로 course를 바꾼다.
 * 입력이 바뀌므로 expected.inputDigest는 내보낸 시나리오로 다시 생성해 계산한다. assertion은 원본 그대로 둔다.
 * 지금 계정 상태에서 `outcome` 비율로 종료 시각·이벤트를 다시 정해 실행했으면 [timing]으로 그 시나리오를 넘긴다.
 * endAtMs와 events는 [timing] 값으로 바꾸고, 원래 끝 시각에 보던 assertion은 새 끝 시각으로 옮긴다([OutcomeScaling]과 같다).
 * 이때 `outcome`은 빼서 내보낸 파일을 그 값 그대로 재생한다. 코스 바퀴 수도 바뀌었으므로 [course]로 실행한 코스를 넘긴다.
 */
object ScenarioExporter {
    sealed interface Result {
        data class Exported(
            val json: JsonObject,
            val scenario: Scenario,
        ) : Result

        /** 합친 결과가 계약을 어긴다. 조작 검증과 parser가 어긋난 것이라 버그다. */
        data class Invalid(
            val errors: List<ScenarioError>,
        ) : Result
    }

    fun export(
        source: JsonObject,
        applied: List<RunnerControl.Applied>,
        watchEnabled: Boolean,
        runner: VirtualRunner? = null,
        course: VirtualCourse? = null,
        timing: Scenario? = null,
    ): Result {
        val sourceEvents = timing?.events?.map(::eventJson) ?: (source["events"] as JsonArray).map { it.jsonObject }
        val ids = sourceEvents.mapTo(mutableSetOf()) { it.getValue("eventId").jsonPrimitive.content }
        val added = applied.map { eventJson(it.event.copy(eventId = uniqueId(it.event.eventId, ids))) }
        val events =
            (sourceEvents + added).sortedWith(
                compareBy<JsonObject> { it.getValue("atMs").jsonPrimitive.long }.thenBy { it.getValue("order").jsonPrimitive.int },
            )
        val revision = source.getValue("revision").jsonPrimitive.int + 1
        val changes =
            mapOf("revision" to JsonPrimitive(revision), "events" to JsonArray(events)) +
                listOfNotNull(
                    runner?.let { "runner" to runnerJson(it) },
                    course?.let { "course" to CourseValidator.toJson(it) },
                    timing?.let { "endAtMs" to JsonPrimitive(it.endAtMs) },
                    timing?.let { "expected" to timedExpected(source, it.endAtMs) },
                )
        // 비율로 다시 정한 실행은 결과가 이미 그 계정 목표에 맞춰져 있다. outcome을 남기면 다시 읽을 때 시나리오 초기 상태 목표로
        // 또 맞춰질 수 있어 빼고, 내보낸 파일은 적힌 값 그대로 재생한다.
        val draft = JsonObject(source + changes).let { if (timing != null) JsonObject(it - "outcome") else it }

        val parsed = ScenarioParser.parse(CanonicalJson.write(draft))
        if (parsed is ScenarioParseResult.Invalid) return Result.Invalid(parsed.errors)
        val scenario = (parsed as ScenarioParseResult.Valid).scenario
        val digest = InputGenerator.digest(InputGenerator(scenario, watchEnabled).generateAll().flatMap { it.envelopes })
        val expected = JsonObject(draft.getValue("expected").jsonObject + ("inputDigest" to JsonPrimitive(digest)))
        val json = JsonObject(draft + ("expected" to expected))
        return Result.Exported(json, scenario.copy(expected = scenario.expected.copy(inputDigest = digest)))
    }

    // 원래 끝 시각의 assertion은 새 끝 시각으로, 새 끝 시각을 넘는 assertion은 끝 시각으로 옮긴다.
    private fun timedExpected(
        source: JsonObject,
        endAtMs: Long,
    ): JsonObject {
        val expected = source.getValue("expected").jsonObject
        val oldEnd = source.getValue("endAtMs").jsonPrimitive.long
        val assertions =
            (expected.getValue("assertions") as JsonArray).map { element ->
                val assertion = element.jsonObject
                val at = assertion.getValue("atMs").jsonPrimitive.long
                val moved = if (at == oldEnd) endAtMs else minOf(at, endAtMs)
                JsonObject(assertion + ("atMs" to JsonPrimitive(moved)))
            }
        return JsonObject(expected + ("assertions" to JsonArray(assertions)))
    }

    private fun uniqueId(
        id: String,
        ids: MutableSet<String>,
    ): String {
        var candidate = id
        var suffix = 1
        while (!ids.add(candidate)) candidate = "$id-${suffix++}"
        return candidate
    }

    fun eventJson(event: ScheduledEvent): JsonObject {
        val entries =
            mutableMapOf<String, JsonElement>(
                "eventId" to JsonPrimitive(event.eventId),
                "atMs" to JsonPrimitive(event.atMs),
                "order" to JsonPrimitive(event.order),
                "kind" to JsonPrimitive(kind(event.payload)),
            )
        event.durationMs?.let { entries["durationMs"] = JsonPrimitive(it) }
        entries["payload"] = payloadJson(event.payload)
        return JsonObject(entries)
    }

    private fun kind(payload: EventPayload): String =
        when (payload) {
            is EventPayload.RunnerOverride -> "RUNNER_OVERRIDE"
            is EventPayload.FatigueCurveChange -> "FATIGUE_CURVE"
            is EventPayload.MovementChange -> "MOVEMENT"
            is EventPayload.GpsOutage -> "GPS_OUTAGE"
            is EventPayload.WatchDisconnect -> "WATCH_DISCONNECT"
            is EventPayload.OutageEnd -> "OUTAGE_END"
            is EventPayload.Battery -> "BATTERY"
            is EventPayload.RunCommand -> "RUN_COMMAND"
        }

    private fun payloadJson(payload: EventPayload): JsonObject =
        when (payload) {
            is EventPayload.RunnerOverride -> {
                obj(
                    "field" to JsonPrimitive(fieldName(payload.field)),
                    "value" to (payload.value?.let(::JsonPrimitive) ?: JsonNull),
                    "fault" to JsonPrimitive(payload.fault),
                )
            }

            is EventPayload.FatigueCurveChange -> {
                obj("curve" to curveJson(payload.curve))
            }

            is EventPayload.MovementChange -> {
                val entries = mutableListOf<Pair<String, JsonElement>>("state" to JsonPrimitive(payload.state.name))
                payload.walkPaceSecPerKm?.let { entries += "walkPaceSecPerKm" to JsonPrimitive(it) }
                payload.walkCadenceSpm?.let { entries += "walkCadenceSpm" to JsonPrimitive(it) }
                obj(*entries.toTypedArray())
            }

            is EventPayload.GpsOutage -> {
                obj("outageId" to JsonPrimitive(payload.outageId))
            }

            is EventPayload.WatchDisconnect -> {
                obj("outageId" to JsonPrimitive(payload.outageId))
            }

            is EventPayload.OutageEnd -> {
                obj("outageId" to JsonPrimitive(payload.outageId))
            }

            is EventPayload.Battery -> {
                obj("target" to JsonPrimitive(payload.target.name), "percent" to JsonPrimitive(payload.percent))
            }

            is EventPayload.RunCommand -> {
                obj("action" to JsonPrimitive(payload.action.name))
            }
        }

    fun runnerJson(runner: VirtualRunner): JsonObject =
        obj(
            "fitness" to JsonPrimitive(runner.fitness.name),
            "basePaceSecPerKm" to JsonPrimitive(runner.basePaceSecPerKm),
            "baseHeartRateBpm" to JsonPrimitive(runner.baseHeartRateBpm),
            "maxHeartRateBpm" to JsonPrimitive(runner.maxHeartRateBpm),
            "baseCadenceSpm" to JsonPrimitive(runner.baseCadenceSpm),
            "movement" to JsonPrimitive(runner.movement.name),
            "walkPaceSecPerKm" to JsonPrimitive(runner.walkPaceSecPerKm),
            "walkCadenceSpm" to JsonPrimitive(runner.walkCadenceSpm),
            "overrides" to
                obj(
                    "pace" to (runner.overrides.paceSecPerKm?.let(::JsonPrimitive) ?: JsonNull),
                    "heartRate" to (runner.overrides.heartRateBpm?.let(::JsonPrimitive) ?: JsonNull),
                    "cadence" to (runner.overrides.cadenceSpm?.let(::JsonPrimitive) ?: JsonNull),
                ),
            "fatigueCurve" to curveJson(runner.fatigueCurve),
        )

    /** 시나리오 `outcome` 필드 값. 기본 시나리오 파일과 내보내기가 같은 모양으로 쓴다. */
    fun outcomeJson(outcome: ScenarioOutcome): JsonObject =
        obj(
            "lengthRatio" to (outcome.lengthRatio?.let(::JsonPrimitive) ?: JsonNull),
            "pace" to paceJson(outcome.pace),
            "swing" to (
                outcome.swing?.let {
                    obj(
                        "pace" to paceJson(it.pace),
                        "everyMeters" to JsonPrimitive(it.everyMeters),
                    )
                } ?: JsonNull
            ),
            "fatigue" to (
                outcome.fatigue?.let { obj("startRatio" to JsonPrimitive(it.startRatio), "endPace" to paceJson(it.endPace)) }
                    ?: JsonNull
            ),
        )

    private fun paceJson(pace: OutcomePace): JsonObject =
        obj("anchor" to JsonPrimitive(pace.anchor.name), "offsetRatio" to JsonPrimitive(pace.offsetRatio))

    private fun curveJson(curve: FatigueCurve): JsonObject =
        obj(
            "enabled" to JsonPrimitive(curve.enabled),
            "startAtMs" to JsonPrimitive(curve.startAtMs),
            "durationMs" to JsonPrimitive(curve.durationMs),
            "endPaceSecPerKm" to JsonPrimitive(curve.endPaceSecPerKm),
            "endHeartRateBpm" to JsonPrimitive(curve.endHeartRateBpm),
            "endCadenceSpm" to (curve.endCadenceSpm?.let(::JsonPrimitive) ?: JsonNull),
        )

    private fun fieldName(field: OverrideField): String =
        when (field) {
            OverrideField.PACE -> "pace"
            OverrideField.HEART_RATE -> "heartRate"
            OverrideField.CADENCE -> "cadence"
        }

    private fun obj(vararg entries: Pair<String, JsonElement>) = JsonObject(mapOf(*entries))
}
