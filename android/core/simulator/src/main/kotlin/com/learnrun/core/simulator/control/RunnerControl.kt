package com.learnrun.core.simulator.control

import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.FatigueCurve
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScheduledEvent

enum class OutageKind { GPS, WATCH }

/** 웹 입력 명령(web-protocol 3절). [atMs]가 null이면 다음 입력 경계에 적용한다. */
sealed interface ControlCommand {
    /** [value]가 null이면 자동 값으로 돌아간다. fault면 정상 범위 밖 값도 받는다. */
    data class Override(
        val field: OverrideField,
        val value: Double?,
        val fault: Boolean = false,
    ) : ControlCommand

    data class Fatigue(
        val curve: FatigueCurve,
    ) : ControlCommand

    data class MovementChange(
        val state: Movement,
        val walkPaceSecPerKm: Double?,
        val walkCadenceSpm: Double?,
    ) : ControlCommand

    data class Outage(
        val kind: OutageKind,
        val outageId: String,
        val atMs: Long?,
        val durationMs: Long,
    ) : ControlCommand

    data class Restore(
        val outageId: String,
    ) : ControlCommand

    data class Battery(
        val target: BatteryTarget,
        val percent: Int,
        val atMs: Long?,
        val durationMs: Long?,
    ) : ControlCommand
}

enum class ControlErrorCode { INVALID_VALUE, PAST_TIME, OUT_OF_RANGE, UNKNOWN_OUTAGE, EXECUTION_ENDED }

data class ControlError(
    val path: String,
    val code: ControlErrorCode,
    val message: String,
)

/**
 * 실행 중 입력 명령을 시나리오 이벤트로 바꿔 [InputGenerator]에 넣는다(T059, web-protocol 3절).
 *
 * - 명령 전체를 먼저 검증하고, 오류가 하나라도 있으면 아무것도 적용하지 않는다. 정지 중이어도 잘못된 명령은 바로 거절한다.
 * - 즉시 명령은 다음 입력 경계에 적용한다. 같은 시각에 이미 예약된 이벤트가 있으면 그 뒤 order를 쓴다.
 * - 정지 중 명령은 QUEUED로 받아 두고, [resume] 때 시간이 가기 전에 접수 순서대로 적용한다.
 * - [applied]는 실제로 넣은 이벤트 목록이다. 내보내기(T063)는 이 목록만 쓰고 거절·미적용 명령은 넣지 않는다.
 *
 * 스레드 안전하지 않다. 호출하는 쪽이 입력 생성과 같은 스레드에서 부른다.
 */
class RunnerControl(
    private val scenario: Scenario,
    private val generator: InputGenerator,
) {
    enum class Status { QUEUED, APPLIED, REJECTED }

    data class Result(
        val receivedOrdinal: Long,
        val command: ControlCommand,
        val status: Status,
        val appliedAtMs: Long? = null,
        val appliedOrder: Int? = null,
        val errors: List<ControlError> = emptyList(),
        /** 호출하는 쪽이 붙인 값(웹 requestId 등). 대기했다가 나중에 오는 결과를 짝짓는 데 쓴다. */
        val tag: Any? = null,
    )

    data class Applied(
        val receivedOrdinal: Long,
        val command: ControlCommand,
        val event: ScheduledEvent,
    )

    var paused = false

    private var received = 0L
    private var closed = false
    private val queue = mutableListOf<Triple<Long, ControlCommand, Any?>>()
    private val _applied = mutableListOf<Applied>()
    val applied: List<Applied> get() = _applied

    // 시각별 다음 order. 시나리오 이벤트와 이미 넣은 명령 뒤에 붙인다.
    private val nextOrder =
        scenario.events
            .groupBy { it.atMs }
            .mapValuesTo(mutableMapOf()) { (_, events) -> events.maxOf { it.order } + 1 }

    // 끊김 id → 시작 시각. 복구는 다음 경계까지 시작하는 끊김만 받는다. 내보낸 파일에서도 복구가 시작보다 뒤에 놓여야 한다.
    private val outageStarts =
        scenario.events
            .mapNotNull {
                when (val payload = it.payload) {
                    is EventPayload.GpsOutage -> payload.outageId to it.atMs
                    is EventPayload.WatchDisconnect -> payload.outageId to it.atMs
                    else -> null
                }
            }.toMap(mutableMapOf())

    fun submit(
        command: ControlCommand,
        tag: Any? = null,
    ): Result {
        val ordinal = ++received
        val boundary = generator.nextTickMs()
        if (closed || boundary == null) return ended(ordinal, command, tag)
        val errors = validate(command, boundary)
        return when {
            errors.isNotEmpty() -> Result(ordinal, command, Status.REJECTED, errors = errors, tag = tag)
            paused -> Result(ordinal, command, Status.QUEUED, tag = tag).also { queue += Triple(ordinal, command, tag) }
            else -> apply(ordinal, command, boundary, tag)
        }
    }

    /** 재생을 다시 시작하고 대기 명령을 접수 순서대로 적용한다. 시간은 아직 가지 않았다. */
    fun resume(): List<Result> {
        paused = false
        val pending = queue.toList()
        queue.clear()
        return pending.map { (ordinal, command, tag) ->
            val boundary = generator.nextTickMs()
            if (closed || boundary == null) return@map ended(ordinal, command, tag)
            val errors = validate(command, boundary)
            if (errors.isEmpty()) {
                apply(
                    ordinal,
                    command,
                    boundary,
                    tag,
                )
            } else {
                Result(ordinal, command, Status.REJECTED, errors = errors, tag = tag)
            }
        }
    }

    /** 실행 종료. 남은 대기 명령을 EXECUTION_ENDED로 마감하고 이후 명령도 거절한다. */
    fun close(): List<Result> {
        closed = true
        val pending = queue.map { (ordinal, command, tag) -> ended(ordinal, command, tag) }
        queue.clear()
        return pending
    }

    private fun ended(
        ordinal: Long,
        command: ControlCommand,
        tag: Any?,
    ) = Result(
        ordinal,
        command,
        Status.REJECTED,
        errors = listOf(ControlError("$", ControlErrorCode.EXECUTION_ENDED, "실행이 끝났다")),
        tag = tag,
    )

    private fun apply(
        ordinal: Long,
        command: ControlCommand,
        boundary: Long,
        tag: Any?,
    ): Result {
        val (atMs, durationMs, payload) =
            when (command) {
                is ControlCommand.Override -> {
                    Triple(boundary, null, EventPayload.RunnerOverride(command.field, command.value, command.fault))
                }

                is ControlCommand.Fatigue -> {
                    Triple(boundary, null, EventPayload.FatigueCurveChange(command.curve))
                }

                is ControlCommand.MovementChange -> {
                    Triple(boundary, null, EventPayload.MovementChange(command.state, command.walkPaceSecPerKm, command.walkCadenceSpm))
                }

                is ControlCommand.Outage -> {
                    outageStarts[command.outageId] = command.atMs ?: boundary
                    val payload =
                        when (command.kind) {
                            OutageKind.GPS -> EventPayload.GpsOutage(command.outageId)
                            OutageKind.WATCH -> EventPayload.WatchDisconnect(command.outageId)
                        }
                    Triple(command.atMs ?: boundary, command.durationMs, payload)
                }

                is ControlCommand.Restore -> {
                    Triple(boundary, null, EventPayload.OutageEnd(command.outageId))
                }

                is ControlCommand.Battery -> {
                    Triple(command.atMs ?: boundary, command.durationMs, EventPayload.Battery(command.target, command.percent))
                }
            }
        val order = nextOrder[atMs] ?: 0
        nextOrder[atMs] = order + 1
        val event = ScheduledEvent("control-$ordinal", atMs, order, durationMs, payload)
        generator.addEvent(event)
        _applied += Applied(ordinal, command, event)
        return Result(ordinal, command, Status.APPLIED, appliedAtMs = atMs, appliedOrder = order, tag = tag)
    }

    private fun validate(
        command: ControlCommand,
        boundary: Long,
    ): List<ControlError> {
        val errors = mutableListOf<ControlError>()

        fun error(
            path: String,
            code: ControlErrorCode,
            message: String,
        ) {
            errors += ControlError(path, code, message)
        }

        fun positive(
            path: String,
            value: Double?,
        ) {
            if (value != null && !(value.isFinite() && value > 0.0)) error(path, ControlErrorCode.OUT_OF_RANGE, "양수여야 한다")
        }

        fun heartRate(
            path: String,
            value: Double,
        ) {
            if (value > scenario.runner.maxHeartRateBpm) {
                error(path, ControlErrorCode.OUT_OF_RANGE, "심박은 maxHeartRateBpm(${scenario.runner.maxHeartRateBpm}) 이하여야 한다")
            }
        }

        // 예약 시각과 지속 구간이 [다음 경계, endAtMs] 안에 있어야 한다.
        fun window(
            atMs: Long?,
            durationMs: Long?,
        ) {
            val start = atMs ?: boundary
            durationMs?.let { if (it <= 0) error("$.payload.durationMs", ControlErrorCode.OUT_OF_RANGE, "양수여야 한다") }
            when {
                start < boundary -> {
                    error("$.payload.atMs", ControlErrorCode.PAST_TIME, "이미 지난 시각($start < $boundary)이다")
                }

                start > scenario.endAtMs -> {
                    error("$.payload.atMs", ControlErrorCode.OUT_OF_RANGE, "atMs는 endAtMs(${scenario.endAtMs}) 이하다")
                }

                durationMs != null && durationMs > 0 && start + durationMs > scenario.endAtMs -> {
                    error("$.payload.durationMs", ControlErrorCode.OUT_OF_RANGE, "지속 구간 끝이 endAtMs(${scenario.endAtMs})를 넘는다")
                }
            }
        }

        when (command) {
            is ControlCommand.Override -> {
                val value = command.value
                if (value != null && !value.isFinite()) {
                    error("$.payload.value", ControlErrorCode.INVALID_VALUE, "유한한 숫자여야 한다")
                } else if (value != null && !command.fault) {
                    if (value <= 0.0) error("$.payload.value", ControlErrorCode.OUT_OF_RANGE, "정상 값은 양수다. 오류 값은 fault=true로 지정한다")
                    if (command.field == OverrideField.HEART_RATE) heartRate("$.payload.value", value)
                }
            }

            is ControlCommand.Fatigue -> {
                val curve = command.curve
                if (curve.startAtMs < 0) error("$.payload.curve.startAtMs", ControlErrorCode.OUT_OF_RANGE, "0 이상이어야 한다")
                if (curve.durationMs <= 0) error("$.payload.curve.durationMs", ControlErrorCode.OUT_OF_RANGE, "양수여야 한다")
                positive("$.payload.curve.endPaceSecPerKm", curve.endPaceSecPerKm)
                positive("$.payload.curve.endHeartRateBpm", curve.endHeartRateBpm)
                positive("$.payload.curve.endCadenceSpm", curve.endCadenceSpm)
                heartRate("$.payload.curve.endHeartRateBpm", curve.endHeartRateBpm)
                if (curve.startAtMs + curve.durationMs > scenario.endAtMs) {
                    error(
                        "$.payload.curve.durationMs",
                        ControlErrorCode.OUT_OF_RANGE,
                        "startAtMs + durationMs가 endAtMs(${scenario.endAtMs})를 넘는다",
                    )
                }
                if (curve.enabled && curve.startAtMs < boundary) {
                    error(
                        "$.payload.curve.startAtMs",
                        ControlErrorCode.PAST_TIME,
                        "이미 지난 시각(${curve.startAtMs} < $boundary)부터 곡선을 시작할 수 없다",
                    )
                }
            }

            is ControlCommand.MovementChange -> {
                positive("$.payload.walkPaceSecPerKm", command.walkPaceSecPerKm)
                positive("$.payload.walkCadenceSpm", command.walkCadenceSpm)
            }

            is ControlCommand.Outage -> {
                if (command.outageId.isBlank()) error("$.payload.outageId", ControlErrorCode.INVALID_VALUE, "비어 있으면 안 된다")
                if (command.outageId in outageStarts) {
                    error("$.payload.outageId", ControlErrorCode.INVALID_VALUE, "outageId '${command.outageId}'가 이미 있다")
                }
                window(command.atMs, command.durationMs)
            }

            is ControlCommand.Restore -> {
                if ((outageStarts[command.outageId] ?: Long.MAX_VALUE) > boundary) {
                    error("$.payload.outageId", ControlErrorCode.UNKNOWN_OUTAGE, "다음 경계($boundary)까지 시작하는 끊김 '${command.outageId}'가 없다")
                }
            }

            is ControlCommand.Battery -> {
                if (command.percent !in 0..100) error("$.payload.percent", ControlErrorCode.OUT_OF_RANGE, "0~100이다")
                window(command.atMs, command.durationMs)
            }
        }
        return errors
    }
}
