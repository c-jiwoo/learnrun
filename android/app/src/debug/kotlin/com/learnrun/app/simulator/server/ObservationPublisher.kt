package com.learnrun.app.simulator.server

import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.simulator.event.EventSchedule
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.input.InputTick
import com.learnrun.core.simulator.input.InputValue
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 화면에 보이는 재생 상태. 앱 달리기 상태와 따로다. */
data class PlaybackView(
    val state: String,
    val speed: Int,
    val virtualAtMs: Long,
)

/**
 * 앱→웹 관찰 이벤트 발행(T048, web-protocol 5절). 세션이 넘긴 값을 [ObservationStream]에 순서대로 쌓는다.
 *
 * - input.batch: 입력 시각마다 공급한 입력. 측정·도착 시각, null 누락과 사유, fault를 그대로 둔다.
 * - source.changed: 예약 이벤트 시작·만료와 그때의 GPS·워치·배터리 상태.
 * - engine.changed: 앱 엔진 snapshot(RunSessionSnapshot)의 관찰 값. 공급한 입력과 구분한다.
 * - run.event: 엔진 이벤트와 저장된 달리기 명령의 결과.
 * - coaching.decision: 음성 큐가 말했거나 건너뛴 결과. 실제 발화 여부를 따로 둔다.
 * - command.result: 웹 조작 명령의 응답(T061).
 * - execution.finished: 완료·중단·실패와 마지막 sequence.
 * 같은 가상 시각 안의 순서는 order로 매긴다.
 */
class ObservationPublisher(
    private val scenario: Scenario,
    simulationId: String,
    private val playback: () -> PlaybackView,
    private val runSnapshot: () -> RunSessionSnapshot?,
    sink: (ObservationEvent) -> Unit,
) {
    private val lock = Any()
    private var lastAtMs = -1L
    private var order = 0
    private var truePosition: JsonElement = JsonNull
    private var errorPosition: JsonElement = JsonNull
    private var sources: JsonElement = JsonNull
    private val suppliedRoute = mutableListOf<JsonElement>()

    val stream = ObservationStream(simulationId, snapshotState = ::snapshot, sink = sink)

    fun inputs(tick: InputTick) {
        synchronized(lock) {
            tick.occurrences.forEach { publish("source.changed", it.atMs, occurrence(it)) }
            tick.envelopes
                .firstOrNull { it.value is InputValue.Location }
                ?.let { location ->
                    val value = location.value as InputValue.Location
                    errorPosition = latLon(value.lat, value.lon)
                    suppliedRoute.add(JsonArray(listOf(JsonPrimitive(tick.atMs), JsonPrimitive(value.lat), JsonPrimitive(value.lon))))
                } ?: run {
                // GPS 공백은 경로를 잇지 않도록 null 점으로 남긴다.
                suppliedRoute.add(JsonArray(listOf(JsonPrimitive(tick.atMs), JsonNull, JsonNull)))
            }
            publish(
                "input.batch",
                tick.atMs,
                JsonObject(mapOf("inputs" to JsonArray(tick.envelopes.map { InputGenerator.normalized(it) }))),
            )
        }
    }

    /** 생성기의 실제 코스 위치. 오차 위치와 따로 둔다. */
    fun truePosition(
        lat: Double,
        lon: Double,
    ) = synchronized(lock) { truePosition = latLon(lat, lon) }

    fun sourceState(state: JsonObject) = synchronized(lock) { sources = state }

    fun engine(
        atMs: Long,
        snapshot: RunSessionSnapshot,
    ) = synchronized(lock) { publish("engine.changed", atMs, engineJson(snapshot)) }

    fun runEvent(
        atMs: Long,
        event: RunEvent,
    ) = synchronized(lock) {
        publish(
            "run.event",
            atMs,
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive(event::class.simpleName),
                    "detail" to JsonPrimitive(event.toString()),
                ),
            ),
        )
    }

    fun command(
        atMs: Long,
        action: String,
        result: Result<Unit>,
    ) = synchronized(lock) {
        publish(
            "run.event",
            atMs,
            JsonObject(
                mapOf(
                    "type" to JsonPrimitive("RunCommand"),
                    "action" to JsonPrimitive(action),
                    "succeeded" to JsonPrimitive(result.isSuccess),
                    "error" to (result.exceptionOrNull()?.message?.let(::JsonPrimitive) ?: JsonNull),
                ),
            ),
        )
    }

    /** 웹 조작 명령의 응답(command.result). 대기했다가 나중에 적용한 결과도 같은 requestId로 따로 쌓는다. */
    fun commandResult(
        atMs: Long,
        payload: JsonObject,
    ) = synchronized(lock) { publish(COMMAND_RESULT, atMs, payload) }

    fun coaching(
        atMs: Long,
        result: GuidanceResult,
    ) = synchronized(lock) {
        val payload =
            when (result) {
                is GuidanceResult.Spoken -> mapOf("outcome" to JsonPrimitive("SPOKEN"), "text" to JsonPrimitive(result.text))
                is GuidanceResult.Skipped -> mapOf("outcome" to JsonPrimitive("SKIPPED"), "reason" to JsonPrimitive(result.reason.name))
            }
        publish("coaching.decision", atMs, JsonObject(payload + ("ticket" to JsonPrimitive(result.ticket.id))))
    }

    fun finished(
        atMs: Long,
        state: String,
        message: String?,
    ) = synchronized(lock) {
        publish(
            "execution.finished",
            atMs,
            JsonObject(
                mapOf(
                    "state" to JsonPrimitive(state),
                    "finalSequence" to JsonPrimitive(stream.lastSequence + 1),
                    "message" to (message?.let(::JsonPrimitive) ?: JsonNull),
                ),
            ),
        )
    }

    private fun publish(
        type: String,
        atMs: Long,
        payload: JsonElement,
    ) {
        if (atMs != lastAtMs) {
            lastAtMs = atMs
            order = 0
        }
        stream.publish(type, atMs, order++, payload)
    }

    /** 웹이 화면 기준으로 쓰는 지금 상태(web-protocol 5절 snapshot). */
    private fun snapshot(): JsonObject {
        val view = playback()
        return JsonObject(
            mapOf(
                "scenario" to
                    JsonObject(
                        mapOf(
                            "scenarioId" to JsonPrimitive(scenario.scenarioId),
                            "name" to JsonPrimitive(scenario.name),
                            "seed" to JsonPrimitive(scenario.seed.toString()),
                            "appVersion" to JsonPrimitive(scenario.baseline.appVersion),
                            "endAtMs" to JsonPrimitive(scenario.endAtMs),
                        ),
                    ),
                "playback" to
                    JsonObject(
                        mapOf(
                            "state" to JsonPrimitive(view.state),
                            "speed" to JsonPrimitive(view.speed),
                            "virtualAtMs" to JsonPrimitive(view.virtualAtMs),
                        ),
                    ),
                "run" to (runSnapshot()?.let(::engineJson) ?: JsonNull),
                "capabilities" to
                    JsonObject(
                        scenario.capabilities
                            .map { (feature, capability) ->
                                feature.wireName to JsonPrimitive(capability.name)
                            }.toMap(),
                    ),
                "course" to courseJson(),
                "position" to JsonObject(mapOf("true" to truePosition, "error" to errorPosition)),
                "suppliedRoute" to JsonArray(suppliedRoute.toList()),
                "sources" to sources,
            ),
        )
    }

    private fun courseJson(): JsonObject {
        val course = scenario.course
        return JsonObject(
            mapOf(
                "courseId" to JsonPrimitive(course.courseId),
                "name" to JsonPrimitive(course.name),
                "totalDistanceMeters" to JsonPrimitive(course.totalDistanceMeters),
                "repeatCount" to JsonPrimitive(course.repeatCount),
                "points" to
                    JsonArray(
                        course.points.map {
                            JsonArray(
                                listOf(JsonPrimitive(it.lat), JsonPrimitive(it.lon), JsonPrimitive(it.altitudeMeters)),
                            )
                        },
                    ),
                "sections" to
                    JsonArray(
                        course.sections.map {
                            JsonObject(
                                mapOf(
                                    "sectionId" to JsonPrimitive(it.sectionId),
                                    "fromMeters" to JsonPrimitive(it.fromMeters),
                                    "toMeters" to JsonPrimitive(it.toMeters),
                                    "gpsOutage" to JsonPrimitive(it.gpsOutage),
                                ),
                            )
                        },
                    ),
            ),
        )
    }

    private fun occurrence(occurrence: EventSchedule.Occurrence): JsonObject =
        JsonObject(
            mapOf(
                "eventId" to JsonPrimitive(occurrence.event.eventId),
                "kind" to JsonPrimitive(occurrence.kind.name),
                "payload" to JsonPrimitive(occurrence.event.payload.toString()),
            ),
        )

    private fun engineJson(snapshot: RunSessionSnapshot): JsonObject =
        JsonObject(
            mapOf(
                "runState" to JsonPrimitive(snapshot.state.name),
                "pauseKind" to (snapshot.pauseKind?.name?.let(::JsonPrimitive) ?: JsonNull),
                "signalLost" to JsonPrimitive(snapshot.signalLost),
                "elapsedMs" to JsonPrimitive(snapshot.elapsedMs),
                "movingMs" to JsonPrimitive(snapshot.movingMs),
                "distanceMeters" to JsonPrimitive(snapshot.distanceMeters),
                "currentPaceSecPerKm" to (snapshot.currentPaceSecPerKm?.let(::JsonPrimitive) ?: JsonNull),
                "paceState" to (snapshot.paceState?.name?.let(::JsonPrimitive) ?: JsonNull),
                "cadenceSpm" to (snapshot.cadenceSpm?.let(::JsonPrimitive) ?: JsonNull),
                "heartRateBpm" to (snapshot.heartRateBpm?.let(::JsonPrimitive) ?: JsonNull),
                "currentSplitIndex" to JsonPrimitive(snapshot.currentSplitIndex),
                "goalCompleted" to JsonPrimitive(snapshot.goalCompleted),
                "policy" to (snapshot.policyView?.let { JsonPrimitive(it.toString()) } ?: JsonNull),
            ),
        )

    companion object {
        const val COMMAND_RESULT = "command.result"
    }

    private fun latLon(
        lat: Double,
        lon: Double,
    ) = JsonArray(listOf(JsonPrimitive(lat), JsonPrimitive(lon)))
}
