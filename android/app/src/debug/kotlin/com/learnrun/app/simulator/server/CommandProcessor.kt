package com.learnrun.app.simulator.server

import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.core.simulator.control.ControlCommand
import com.learnrun.core.simulator.control.OutageKind
import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.course.CourseValidator
import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.FatigueCurve
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.ScenarioParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * 웹 조작 명령 처리기(T061, web-protocol 3·4절). 실행 하나에 하나씩 만든다.
 *
 * - 명령 형식(종류·필드·타입)을 먼저 모두 보고, 맞으면 입력 명령은 [RunnerControl]이 시각·범위를 검증해 적용한다. 오류가 하나라도 있으면 아무것도 적용하지 않는다.
 * - 모든 응답은 command.result로 관찰 스트림에 쌓는다. 웹은 끊겼다 붙어도 누적 로그에서 결과를 다시 본다.
 * - 정지 중 입력은 QUEUED로 응답하고, 재개 때 [resumed]가 접수 순서대로 적용한 최종 응답을 같은 requestId로 따로 보낸다.
 * - 실행이 끝나면 [ended]가 대기 요청을 REJECTED/EXECUTION_ENDED로 마감한다. 그 뒤 응답은 실행 로그가 닫혀 스트림에 쌓지 않는다([closed]).
 * - 처리는 모두 [onSession]으로 세션 스레드에서 한다. 입력 생성과 같은 스레드라 명령과 입력 경계가 섞이지 않는다.
 */
class CommandProcessor(
    private val simulationId: String,
    private val control: RunnerControl,
    private val playback: Playback,
    private val watchEnabled: Boolean,
    private val onSession: (() -> Unit) -> Unit,
    private val publish: (virtualAtMs: Long, payload: JsonObject) -> Unit,
) {
    /** 세션의 재생 제어. 재개는 대기 입력을 먼저 적용한 뒤([resumed]) 시간을 다시 흘린다. */
    interface Playback {
        val state: String
        val speed: Int
        val virtualAtMs: Long

        fun pause()

        fun resume()

        fun speed(speed: Int)
    }

    private class Request(
        val requestId: JsonElement,
        val ordinal: Long,
    )

    private var received = 0L

    /** [ended] 뒤면 true다. 응답을 스트림에 쌓지 않으므로 서버가 직접 보낸다. */
    @Volatile
    var closed = false
        private set

    /** 명령 하나를 처리하고 그 응답(command.result payload)을 돌려준다. 같은 응답을 스트림에도 쌓는다. */
    fun handle(message: JsonObject): JsonObject {
        lateinit var result: JsonObject
        onSession { result = process(message) }
        return result
    }

    /** 재개 직후, 시간이 가기 전에 부른다. 대기 입력을 접수 순서대로 적용하고 최종 응답을 쌓는다. */
    fun resumed() = control.resume().forEach(::report)

    /** 실행 종료. 대기 요청을 마감하고 이후 입력 명령도 거절한다. */
    fun ended() {
        control.close().forEach(::report)
        closed = true
    }

    private fun process(message: JsonObject): JsonObject {
        val request = Request(message["requestId"] as? JsonPrimitive ?: JsonNull, ++received)
        val type = (message["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if ((message["simulationId"] as? JsonPrimitive)?.contentOrNull != simulationId) {
            return reject(request, listOf(error("$.simulationId", STALE_EXECUTION, "지금 실행($simulationId)이 아니다")))
        }
        val payload = message["payload"] as? JsonObject ?: return reject(request, listOf(error("$.payload", INVALID_VALUE, "객체여야 한다")))
        return when {
            type.startsWith("playback.") -> playback(request, type, payload)

            // 코스 명령은 실행과 무관해 서버가 CourseCommands로 따로 보낸다.
            type.startsWith("course.") -> reject(request, listOf(error("$.simulationId", INVALID_VALUE, "코스 명령은 simulationId가 null이다")))

            else -> input(request, type, payload)
        }
    }

    private fun input(
        request: Request,
        type: String,
        payload: JsonObject,
    ): JsonObject {
        val reader = Reader(payload)
        val command = reader.command(type) ?: return reject(request, reader.errors.ifEmpty { listOf(unknown(type)) })
        if (reader.errors.isNotEmpty()) return reject(request, reader.errors)
        if (!watchEnabled && command.usesWatch()) {
            return reject(request, listOf(error("$.payload", FEATURE_UNAVAILABLE, "워치를 쓰지 않는 실행이다")))
        }
        when (playback.state) {
            in RUNNING -> Unit
            in ENDED -> return reject(request, listOf(error("$", EXECUTION_ENDED, "실행이 끝났다")))
            else -> return reject(request, listOf(error("$", INVALID_STATE, "${playback.state} 상태에서는 쓸 수 없다")))
        }
        // 정지는 여기서만 켜고, 끄는 것은 resumed()가 대기 명령을 적용하면서 한다. 재개 직후 들어온 명령이 대기 명령을 앞지르지 않는다.
        if (playback.state == PAUSED) control.paused = true
        return report(control.submit(command, request))
    }

    private fun playback(
        request: Request,
        type: String,
        payload: JsonObject,
    ): JsonObject {
        val reader = Reader(payload)
        val speed = if (type == "playback.speed") reader.long("speed") else null
        reader.finish()
        if (type !in PLAYBACK) return reject(request, listOf(unknown(type)))
        if (reader.errors.isNotEmpty()) return reject(request, reader.errors)
        if (speed != null && speed.toInt() !in ScenarioParser.SPEEDS) {
            return reject(request, listOf(error("$.payload.speed", OUT_OF_RANGE, "배속은 1, 10, 60 중 하나다")))
        }
        if (playback.state !in RUNNING) return reject(request, listOf(error("$", INVALID_STATE, "${playback.state} 상태에서는 쓸 수 없다")))
        val noChange =
            when (type) {
                "playback.pause" -> (playback.state == PAUSED).also { if (!it) playback.pause() }
                "playback.resume" -> (playback.state != PAUSED).also { if (!it) playback.resume() }
                else -> (playback.speed == speed!!.toInt()).also { if (!it) playback.speed(speed.toInt()) }
            }
        return publish(request, "APPLIED", null, null, noChange, emptyList())
    }

    private fun report(result: RunnerControl.Result): JsonObject {
        val request = result.tag as Request
        val errors = result.errors.map { Problem(it.path, it.code.name, it.message) }
        return publish(request, result.status.name, result.appliedAtMs, result.appliedOrder, false, errors)
    }

    private fun reject(
        request: Request,
        errors: List<Problem>,
    ) = publish(request, "REJECTED", null, null, false, errors)

    private fun publish(
        request: Request,
        status: String,
        appliedAtMs: Long?,
        appliedOrder: Int?,
        noChange: Boolean,
        errors: List<Problem>,
    ): JsonObject {
        val payload = commandResult(request.requestId, request.ordinal, status, appliedAtMs, appliedOrder, noChange, errors)
        if (!closed) publish(playback.virtualAtMs, payload)
        return payload
    }

    private fun ControlCommand.usesWatch(): Boolean =
        (this is ControlCommand.Outage && kind == OutageKind.WATCH) || (this is ControlCommand.Battery && target == BatteryTarget.WATCH)

    private fun unknown(type: String) = error("$.type", INVALID_VALUE, "알 수 없는 명령: $type")

    /** payload 형식 검사. 필드마다 오류를 모으고, 모르는 필드도 오류다. */
    private class Reader(
        private val payload: JsonObject,
        private val prefix: String = "$.payload",
    ) {
        val errors = mutableListOf<Problem>()
        private val read = mutableSetOf<String>()

        fun command(type: String): ControlCommand? {
            val command =
                when (type) {
                    "runner.override" -> override()
                    "runner.fatigue" -> fatigue()
                    "runner.movement" -> movement()
                    "source.outage" -> outage()
                    "source.restore" -> string("outageId")?.let { ControlCommand.Restore(it) }
                    "source.battery" -> battery()
                    else -> return null
                }
            finish()
            return command
        }

        fun finish() {
            (payload.keys - read).forEach { errors += error("$prefix.$it", INVALID_VALUE, "모르는 필드다") }
        }

        private fun override(): ControlCommand? {
            val field =
                enum(
                    "field",
                    mapOf(
                        "pace" to OverrideField.PACE,
                        "heartRate" to OverrideField.HEART_RATE,
                        "cadence" to OverrideField.CADENCE,
                    ),
                )
            val hasValue = present("value")
            val value = if (hasValue && payload["value"] !is JsonNull) double("value") else null
            val fault = if (payload.containsKey("fault")) boolean("fault") else false
            return if (field != null && hasValue && fault != null && (value != null || payload["value"] is JsonNull)) {
                ControlCommand.Override(field, value, fault)
            } else {
                null
            }
        }

        private fun fatigue(): ControlCommand? {
            val node = payload["curve"]
            read += "curve"
            if (node !is JsonObject) {
                errors += error("$prefix.curve", INVALID_VALUE, "객체여야 한다")
                return null
            }
            val curve = Reader(node, "$prefix.curve")
            val enabled = curve.boolean("enabled")
            val start = curve.long("startAtMs")
            val duration = curve.long("durationMs")
            val endPace = curve.double("endPaceSecPerKm")
            val endHr = curve.double("endHeartRateBpm")
            val hasCadence = curve.present("endCadenceSpm")
            val endCadence = if (hasCadence && node["endCadenceSpm"] !is JsonNull) curve.double("endCadenceSpm") else null
            curve.finish()
            errors += curve.errors
            return if (curve.errors.isEmpty() && enabled != null && start != null && duration != null && endPace != null && endHr != null) {
                ControlCommand.Fatigue(FatigueCurve(enabled, start, duration, endPace, endHr, endCadence))
            } else {
                null
            }
        }

        private fun movement(): ControlCommand? {
            val state = enum("state", Movement.entries.associateBy { it.name })
            val walkPace = optional("walkPaceSecPerKm") { double(it) }
            val walkCadence = optional("walkCadenceSpm") { double(it) }
            return state?.let { ControlCommand.MovementChange(it, walkPace, walkCadence) }
        }

        private fun outage(): ControlCommand? {
            val kind = enum("kind", OutageKind.entries.associateBy { it.name })
            val outageId = string("outageId")
            val atMs = optional("atMs") { long(it) }
            val duration = long("durationMs")
            return if (kind != null && outageId != null && duration != null) ControlCommand.Outage(kind, outageId, atMs, duration) else null
        }

        private fun battery(): ControlCommand? {
            val target = enum("target", BatteryTarget.entries.associateBy { it.name })
            val percent = long("percent")
            val atMs = optional("atMs") { long(it) }
            val duration = optional("durationMs") { long(it) }
            return if (target != null && percent != null) {
                ControlCommand.Battery(target, percent.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(), atMs, duration)
            } else {
                null
            }
        }

        private fun present(key: String): Boolean {
            read += key
            return payload.containsKey(key).also { if (!it) errors += error("$prefix.$key", INVALID_VALUE, "필수 필드다") }
        }

        private fun primitive(key: String): JsonPrimitive? {
            if (!present(key)) return null
            return payload[key] as? JsonPrimitive ?: null.also { errors += error("$prefix.$key", INVALID_VALUE, "값이어야 한다") }
        }

        private fun <T> optional(
            key: String,
            read: (String) -> T?,
        ): T? = if (payload.containsKey(key) && payload[key] !is JsonNull) read(key) else null.also { this.read += key }

        fun string(key: String): String? =
            primitive(key)?.takeIf { it.isString }?.content
                ?: null.also { if (payload[key] is JsonPrimitive) errors += error("$prefix.$key", INVALID_VALUE, "문자열이어야 한다") }

        fun double(key: String): Double? =
            primitive(key)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                ?: null.also { if (payload[key] is JsonPrimitive) errors += error("$prefix.$key", INVALID_VALUE, "유한한 숫자여야 한다") }

        fun long(key: String): Long? =
            primitive(key)?.takeIf { !it.isString }?.longOrNull
                ?: null.also { if (payload[key] is JsonPrimitive) errors += error("$prefix.$key", INVALID_VALUE, "정수여야 한다") }

        fun boolean(key: String): Boolean? =
            primitive(key)?.takeIf { !it.isString }?.booleanOrNull
                ?: null.also { if (payload[key] is JsonPrimitive) errors += error("$prefix.$key", INVALID_VALUE, "true 또는 false여야 한다") }

        private fun <E> enum(
            key: String,
            values: Map<String, E>,
        ): E? =
            string(key)?.let {
                values[it]
                    ?: null.also { _ -> errors += error("$prefix.$key", INVALID_VALUE, "${values.keys.joinToString()} 중 하나여야 한다: $it") }
            }
    }

    companion object {
        private const val PAUSED = "PAUSED"
        private val RUNNING = setOf("PLAYING", PAUSED)
        private val ENDED = setOf("COMPLETED", "STOPPED", "FAILED")
        private val PLAYBACK = setOf("playback.speed", "playback.pause", "playback.resume")

        // RunnerControl 밖에서 나는 오류 코드(web-protocol 3절).
        private const val INVALID_VALUE = "INVALID_VALUE"
        private const val INVALID_STATE = "INVALID_STATE"
        private const val OUT_OF_RANGE = "OUT_OF_RANGE"
        private const val FEATURE_UNAVAILABLE = "FEATURE_UNAVAILABLE"
        private const val STALE_EXECUTION = "STALE_EXECUTION"
        private const val EXECUTION_ENDED = "EXECUTION_ENDED"

        private fun error(
            path: String,
            code: String,
            message: String,
        ) = Problem(path, code, message)
    }
}

/** 응답 errors 한 항목. */
internal data class Problem(
    val path: String,
    val code: String,
    val message: String,
)

/** command.result payload(web-protocol 4절). */
internal fun commandResult(
    requestId: JsonElement,
    ordinal: Long,
    status: String,
    appliedAtMs: Long?,
    appliedOrder: Int?,
    noChange: Boolean,
    errors: List<Problem>,
    extra: Map<String, JsonElement> = emptyMap(),
): JsonObject =
    JsonObject(
        mapOf(
            "requestId" to requestId,
            "status" to JsonPrimitive(status),
            "receivedOrdinal" to JsonPrimitive(ordinal),
            "appliedAtMs" to (appliedAtMs?.let(::JsonPrimitive) ?: JsonNull),
            "appliedOrder" to (appliedOrder?.let(::JsonPrimitive) ?: JsonNull),
            "noChange" to JsonPrimitive(noChange),
            "errors" to
                JsonArray(
                    errors.map {
                        JsonObject(
                            mapOf(
                                "path" to JsonPrimitive(it.path),
                                "code" to JsonPrimitive(it.code),
                                "message" to JsonPrimitive(it.message),
                            ),
                        )
                    },
                ),
        ) + extra,
    )

/**
 * 코스 명령(T070, web-protocol 3절 course.save). 다음 실행에 쓸 코스를 준비하는 일이라 실행이 없어도 받고 simulationId는 null이다.
 * 코스 전체를 검증해 통과할 때만 원자적으로 저장하고, 지금 실행은 바꾸지 않는다. 응답은 실행 로그에 쌓지 않고 보낸 소켓에만 준다.
 * 저장하면 정규화한 코스(다시 계산한 거리·경고 포함)를 응답 `course`로 돌려준다.
 */
class CourseCommands(
    private val store: CourseStore,
) {
    private val received = AtomicLong()

    fun handle(message: JsonObject): JsonObject {
        val requestId = message["requestId"] as? JsonPrimitive ?: JsonNull
        val ordinal = received.incrementAndGet()

        fun reject(errors: List<Problem>) = commandResult(requestId, ordinal, "REJECTED", null, null, false, errors)

        val type = (message["type"] as? JsonPrimitive)?.contentOrNull
        if (type != SAVE) return reject(listOf(Problem("$.type", "INVALID_VALUE", "알 수 없는 코스 명령: $type")))
        if (message["simulationId"] != null && message["simulationId"] !is JsonNull) {
            return reject(listOf(Problem("$.simulationId", "INVALID_VALUE", "코스 명령은 simulationId가 null이다")))
        }
        val payload = message["payload"] as? JsonObject ?: return reject(listOf(Problem("$.payload", "INVALID_VALUE", "객체여야 한다")))
        val unknown = (payload.keys - "course").map { Problem("$.payload.$it", "INVALID_VALUE", "모르는 필드다") }
        val course = payload["course"] as? JsonObject
        if (course == null || unknown.isNotEmpty()) {
            return reject(unknown + listOfNotNull(Problem("$.payload.course", "INVALID_VALUE", "코스 객체가 필요하다").takeIf { course == null }))
        }
        return when (val saved = store.save(course)) {
            is CourseStore.SaveResult.Rejected -> {
                reject(saved.errors.map { Problem("$.payload.course" + it.path.removePrefix("$"), it.code.name, it.message) })
            }

            is CourseStore.SaveResult.Saved -> {
                commandResult(
                    requestId,
                    ordinal,
                    "APPLIED",
                    null,
                    null,
                    false,
                    emptyList(),
                    mapOf("course" to CourseValidator.toJson(saved.course, saved.warnings)),
                )
            }
        }
    }

    companion object {
        const val SAVE = "course.save"
    }
}
