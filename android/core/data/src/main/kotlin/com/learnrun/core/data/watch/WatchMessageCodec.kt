package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * PHONE_WATCH 실시간 메시지를 Data Layer로 보낼 바이트로 바꾼다(013 T017). phone과 워치가 같은 코드를 쓴다.
 *
 * - JSON에 `type`으로 종류를 남긴다. 모르는 종류·깨진 바이트는 [decode]가 null로 돌려주고 받는 쪽이 버린다.
 * - 모르는 필드는 무시해 [com.learnrun.core.domain.watch.WatchProtocol] minor 개정을 서로 읽을 수 있게 한다.
 * - 준비 전달·종료 기록·계정 삭제는 US6·Polish에서 같은 형식으로 더한다. 지금은 [encode]가 null을 돌려준다.
 */
object WatchMessageCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            classDiscriminator = "type"
        }

    fun encode(message: WatchMessage): ByteArray? =
        message.toWire()?.let { json.encodeToString(WireMessage.serializer(), it).toByteArray() }

    fun decode(bytes: ByteArray): WatchMessage? =
        try {
            json.decodeFromString(WireMessage.serializer(), bytes.decodeToString()).toDomain()
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    @Serializable
    private sealed interface WireMessage {
        val protocolVersion: String

        @Serializable
        @SerialName("runCommand")
        data class RunCommand(
            val runId: String,
            val commandSeq: Long,
            val command: WatchRunCommandType,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("commandAck")
        data class CommandAck(
            val runId: String,
            val commandSeq: Long,
            val result: WatchCommandResult,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("clockPing")
        data class ClockPing(
            val phoneSentNanos: Long,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("clockPong")
        data class ClockPong(
            val phoneSentNanos: Long,
            val watchReceivedNanos: Long,
            val watchSentNanos: Long,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("packetAck")
        data class PacketAck(
            val runId: String,
            val throughSeq: Long,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("livePacket")
        data class LivePacket(
            val runId: String,
            val seq: Long,
            val watchElapsedRealtimeNanos: Long,
            val cadenceSpm: Double?,
            val heartRateBpm: Int?,
            val trusted: Boolean,
            override val protocolVersion: String,
        ) : WireMessage
    }

    private fun WatchMessage.toWire(): WireMessage? =
        when (this) {
            is WatchRunCommand -> {
                WireMessage.RunCommand(runId.toString(), commandSeq, type, protocolVersion)
            }

            is WatchCommandAck -> {
                WireMessage.CommandAck(runId.toString(), commandSeq, result, protocolVersion)
            }

            is WatchClockPing -> {
                WireMessage.ClockPing(phoneSentNanos, protocolVersion)
            }

            is WatchPacketAck -> {
                WireMessage.PacketAck(runId.toString(), throughSeq, protocolVersion)
            }

            is WatchClockPong -> {
                WireMessage.ClockPong(phoneSentNanos, watchReceivedNanos, watchSentNanos, protocolVersion)
            }

            is WatchLivePacket -> {
                WireMessage.LivePacket(
                    runId.toString(),
                    seq,
                    watchElapsedRealtimeNanos,
                    cadenceSpm,
                    heartRateBpm,
                    trusted,
                    protocolVersion,
                )
            }

            else -> {
                null
            }
        }

    private fun WireMessage.toDomain(): WatchMessage =
        when (this) {
            is WireMessage.RunCommand -> {
                WatchRunCommand(id(runId), commandSeq, command, protocolVersion)
            }

            is WireMessage.CommandAck -> {
                WatchCommandAck(id(runId), commandSeq, result, protocolVersion)
            }

            is WireMessage.ClockPing -> {
                WatchClockPing(phoneSentNanos, protocolVersion)
            }

            is WireMessage.ClockPong -> {
                WatchClockPong(phoneSentNanos, watchReceivedNanos, watchSentNanos, protocolVersion)
            }

            is WireMessage.PacketAck -> {
                WatchPacketAck(id(runId), throughSeq, protocolVersion)
            }

            is WireMessage.LivePacket -> {
                WatchLivePacket(id(runId), seq, watchElapsedRealtimeNanos, cadenceSpm, heartRateBpm, trusted, protocolVersion)
            }
        }

    private fun id(value: String) = Id(UUID.fromString(value))
}
