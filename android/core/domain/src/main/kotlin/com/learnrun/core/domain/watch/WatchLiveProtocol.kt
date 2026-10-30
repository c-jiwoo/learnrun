package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.WatchLiveSample

/**
 * phone이 PHONE_WATCH 수명주기 명령에 붙이는 순서 번호(contracts/watch-live.md 2절). run마다 1부터 늘어난다.
 * 재전송은 같은 명령 객체를 다시 보내고 새 번호를 받지 않는다.
 * 앱을 다시 띄워 이전 실행의 run에 명령을 보낼 때는 [raiseTo]로 번호를 올린다. 워치는 지난 번호를 거절하기 때문이다.
 */
class WatchCommandSequencer {
    private val last = mutableMapOf<RunId, Long>()

    /** 다음 번호가 [atLeast]보다 크도록 올린다. 이미 더 크면 그대로 둔다. */
    @Synchronized
    fun raiseTo(
        runId: RunId,
        atLeast: Long,
    ) {
        if ((last[runId] ?: 0L) < atLeast) last[runId] = atLeast
    }

    @Synchronized
    fun next(
        runId: RunId,
        type: WatchRunCommandType,
    ): WatchRunCommand {
        val seq = (last[runId] ?: 0L) + 1
        last[runId] = seq
        return WatchRunCommand(runId, seq, type)
    }
}

enum class WatchMeasurementState {
    IDLE,
    MEASURING,
    PAUSED,
    FINISHED,
}

/**
 * 워치가 phone 명령을 적용하는 규칙. 같은 `(runId, commandSeq)`는 다시 적용하지 않고 DUPLICATE로 답한다.
 * 이미 지난 번호가 늦게 오거나 지금 상태에 맞지 않는 명령은 상태를 바꾸지 않고 REJECTED다.
 * 새 run의 시작은 측정 중인 run이 없을 때만 받는다.
 */
class WatchCommandApplier {
    var state: WatchMeasurementState = WatchMeasurementState.IDLE
        private set
    var runId: RunId? = null
        private set
    private var lastSeq = 0L
    private val answered = mutableMapOf<Long, WatchCommandResult>()

    /** 센서 시작이 실패해 방금 적용한 시작을 되돌린다. phone은 확인을 못 받아 PHONE으로 바꾼다. */
    @Synchronized
    fun abortStart(command: WatchRunCommand) {
        if (command.runId != runId || command.type != WatchRunCommandType.START_MEASUREMENT) return
        answered.remove(command.commandSeq)
        state = WatchMeasurementState.IDLE
        runId = null
        lastSeq = 0
    }

    @Synchronized
    fun apply(command: WatchRunCommand): WatchCommandAck {
        val result = resultOf(command)
        return WatchCommandAck(command.runId, command.commandSeq, result)
    }

    private fun resultOf(command: WatchRunCommand): WatchCommandResult {
        if (command.validate() is DomainResult.Failure) return WatchCommandResult.REJECTED
        val sameRun = command.runId == runId
        if (sameRun && command.commandSeq in answered) return WatchCommandResult.DUPLICATE
        val next = nextState(command, sameRun) ?: return WatchCommandResult.REJECTED
        if (!sameRun) {
            runId = command.runId
            lastSeq = 0
            answered.clear()
        }
        state = next
        lastSeq = command.commandSeq
        answered[command.commandSeq] = WatchCommandResult.APPLIED
        return WatchCommandResult.APPLIED
    }

    private fun nextState(
        command: WatchRunCommand,
        sameRun: Boolean,
    ): WatchMeasurementState? {
        if (command.type == WatchRunCommandType.START_MEASUREMENT) {
            val idle = state == WatchMeasurementState.IDLE || state == WatchMeasurementState.FINISHED
            return WatchMeasurementState.MEASURING.takeIf { idle && (!sameRun || command.commandSeq > lastSeq) }
        }
        if (!sameRun || command.commandSeq <= lastSeq) return null
        return when (command.type) {
            WatchRunCommandType.PAUSE -> {
                WatchMeasurementState.PAUSED.takeIf { state == WatchMeasurementState.MEASURING }
            }

            WatchRunCommandType.RESUME -> {
                WatchMeasurementState.MEASURING.takeIf { state == WatchMeasurementState.PAUSED }
            }

            WatchRunCommandType.FINISH -> {
                WatchMeasurementState.FINISHED.takeIf {
                    state == WatchMeasurementState.MEASURING || state == WatchMeasurementState.PAUSED
                }
            }

            WatchRunCommandType.START_MEASUREMENT -> {
                null
            }
        }
    }
}

/** 워치 시각에서 [offsetNanos]를 빼면 phone 단조 시각이다. run 동안 고정한다(contracts/watch-live.md 3절). */
data class WatchClockSync(
    val offsetNanos: Long,
    val roundTripNanos: Long,
) {
    fun toPhoneNanos(watchNanos: Long): Long = watchNanos - offsetNanos
}

/**
 * phone이 한 run의 종료 기록에 빠짐없이 반영한 마지막 packet seq(013 US3, T022). 워치는 [throughSeq]까지 버퍼에서 지운다.
 * 누적 ACK라 중간 ACK를 잃어도 다음 ACK가 앞의 것을 대신한다.
 */
data class WatchPacketAck(
    val runId: RunId,
    val throughSeq: Long,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/**
 * phone이 run별로 받은 packet seq를 모아 누적 ACK 값을 정한다. seq는 0부터 시작한다.
 * 비어 있는 seq가 있으면 그 앞까지만 ACK해 워치가 빠진 packet을 다시 보내게 한다.
 */
class WatchAckTracker {
    private val received = mutableMapOf<RunId, MutableSet<Long>>()
    private val through = mutableMapOf<RunId, Long>()

    /** 받은 seq를 더하고, 누적 ACK 값이 올라갔으면 새 값을 돌려준다. */
    @Synchronized
    fun record(
        runId: RunId,
        seq: Long,
    ): Long? {
        val seen = received.getOrPut(runId) { mutableSetOf() }
        val before = through[runId] ?: -1L
        if (seq <= before) return null
        seen += seq
        var next = before
        while (seen.remove(next + 1)) next++
        if (next == before) return null
        through[runId] = next
        return next
    }

    @Synchronized
    fun throughSeq(runId: RunId): Long? = through[runId]

    /** 앱을 다시 띄웠을 때 전에 보낸 ACK 값부터 이어 센다. 이미 더 큰 값이 있으면 그대로 둔다. */
    @Synchronized
    fun restore(
        runId: RunId,
        throughSeq: Long,
    ) {
        if ((through[runId] ?: -1L) >= throughSeq) return
        through[runId] = throughSeq
        received[runId]?.removeAll { it <= throughSeq }
    }
}

/** phone이 시각 보정을 위해 보내는 요청. [phoneSentNanos]는 phone 단조 시각이다. */
data class WatchClockPing(
    val phoneSentNanos: Long,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/** 워치의 시각 보정 응답. phone은 받은 시각을 더해 [WatchClock.sync]로 offset을 구한다. */
data class WatchClockPong(
    val phoneSentNanos: Long,
    val watchReceivedNanos: Long,
    val watchSentNanos: Long,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

object WatchClock {
    /** phone 송신·워치 수신·워치 송신·phone 수신 단조 시각으로 offset을 구한다. 편도 지연은 왕복의 절반으로 본다. */
    fun sync(
        phoneSentNanos: Long,
        watchReceivedNanos: Long,
        watchSentNanos: Long,
        phoneReceivedNanos: Long,
    ): WatchClockSync =
        WatchClockSync(
            offsetNanos = ((watchReceivedNanos - phoneSentNanos) + (watchSentNanos - phoneReceivedNanos)) / 2,
            roundTripNanos = (phoneReceivedNanos - phoneSentNanos) - (watchSentNanos - watchReceivedNanos),
        )
}

/**
 * phone이 한 run의 실시간 packet을 006 [WatchLiveSample]로 바꾼다(contracts/watch-live.md 1·4절).
 *
 * - 다른 run, 이미 받은 seq, protocol major가 다르거나 seq·시각이 음수인 packet은 버린다.
 * - 늦게 도착한 앞 seq도 받는다. 시각은 packet의 워치 시각에서 구하므로 순서와 무관하다.
 * - 0 이하 심박은 측정 실패로 보고 null로 낸다. 양수 범위 밖·센서 신뢰 불가 값은 trusted=false로 남긴다.
 * - [close] 뒤에는 아무것도 내지 않는다. 시작 확인이 없어 PHONE으로 바꾼 run의 늦은 샘플을 막는다.
 */
class WatchLiveReceiver(
    private val runId: RunId,
    private val clock: WatchClockSync,
) {
    private val seen = mutableSetOf<Long>()

    var closed: Boolean = false
        private set

    @Synchronized
    fun receive(packet: WatchLivePacket): WatchLiveSample? {
        if (closed || packet.runId != runId || !wellFormed(packet) || !seen.add(packet.seq)) return null
        return WatchLiveSample(
            elapsedRealtimeNanos = clock.toPhoneNanos(packet.watchElapsedRealtimeNanos),
            cadenceSpm = packet.cadenceSpm,
            heartRateBpm = packet.heartRateBpm?.takeIf { it > 0 },
            trusted = HeartRatePolicy.isTrusted(packet.heartRateBpm, sensorTrusted = packet.trusted),
        )
    }

    @Synchronized
    fun close() {
        closed = true
    }

    // 심박 측정 실패도 packet seq·케이던스는 받아야 하므로 심박 하한은 여기서 검사하지 않는다.
    private fun wellFormed(packet: WatchLivePacket): Boolean =
        WatchProtocol.isCompatible(packet.protocolVersion) &&
            packet.seq >= 0 &&
            packet.watchElapsedRealtimeNanos >= 0 &&
            (packet.cadenceSpm == null || packet.cadenceSpm >= 0)
}
