package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPaceCue
import com.learnrun.core.domain.watch.WatchPaceCueKind
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.DateTimeException
import java.util.UUID

/**
 * PHONE_WATCH 실시간 메시지를 Data Layer로 보낼 바이트로 바꾼다(013 T017). phone과 워치가 같은 코드를 쓴다.
 *
 * - JSON에 `type`으로 종류를 남긴다. 모르는 종류·깨진 바이트는 [decode]가 null로 돌려주고 받는 쪽이 버린다.
 * - 모르는 필드는 무시해 [com.learnrun.core.domain.watch.WatchProtocol] minor 개정을 서로 읽을 수 있게 한다.
 * - 계정 삭제 요청·ACK(contracts/watch-transfer.md 6절)와 페이스 안내 진동([WatchPaceCue])도 같은 통로를 쓴다.
 * - "워치만" 러닝을 없애면서(S15P31E104-622) 준비값·준비 취소·계정 상태·종료 기록 종류를 지웠다. 이전 앱이 보내면 모르는 종류로 버린다.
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
        } catch (_: DateTimeException) {
            null
        } catch (_: NoSuchElementException) {
            null
        } catch (_: IllegalStateException) {
            // JsonPrimitive.boolean·jsonObject·jsonArray는 타입이 다르면 IllegalStateException을 던진다.
            null
        }

    @Serializable
    private sealed interface WireMessage {
        val protocolVersion: String

        @Serializable
        @SerialName("runDisplay")
        data class RunDisplay(
            val runId: String,
            val seq: Long,
            val watchGeneratedAtNanos: Long,
            val state: RunSessionState,
            val elapsedMs: Long,
            val distanceMeters: Double,
            val currentPaceSecPerKm: Double?,
            val paceState: PaceState?,
            val cadenceSpm: Double?,
            val remainingMs: Long?,
            val remainingMeters: Double?,
            val goalCompleted: Boolean,
            val goalProgress: Double?,
            val signalLost: Boolean,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("runCommand")
        data class RunCommand(
            val runId: String,
            val commandSeq: Long,
            val command: WatchRunCommandType,
            override val protocolVersion: String,
            val maxHeartRateBpm: Int? = null,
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
        @SerialName("deleteAccount")
        data class DeleteAccount(
            val deletionRequestId: String,
            override val protocolVersion: String,
        ) : WireMessage

        @Serializable
        @SerialName("accountDeletionAck")
        data class DeletionAck(
            val deletionRequestId: String,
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

        @Serializable
        @SerialName("paceCue")
        data class PaceCue(
            val runId: String,
            val kind: WatchPaceCueKind,
            override val protocolVersion: String,
        ) : WireMessage
    }

    private fun WatchMessage.toWire(): WireMessage? =
        when (this) {
            is WatchRunDisplaySnapshot -> {
                if (validate() is DomainResult.Failure) {
                    null
                } else {
                    WireMessage.RunDisplay(
                        runId.toString(),
                        seq,
                        watchGeneratedAtNanos,
                        state,
                        elapsedMs,
                        distanceMeters,
                        currentPaceSecPerKm,
                        paceState,
                        cadenceSpm,
                        remainingMs,
                        remainingMeters,
                        goalCompleted,
                        goalProgress,
                        signalLost,
                        protocolVersion,
                    )
                }
            }

            is WatchRunCommand -> {
                WireMessage.RunCommand(runId.toString(), commandSeq, type, protocolVersion, maxHeartRateBpm)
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

            is DeleteAccountData -> {
                WireMessage.DeleteAccount(deletionRequestId.toString(), protocolVersion)
            }

            is AccountDeletionAck -> {
                WireMessage.DeletionAck(deletionRequestId.toString(), protocolVersion)
            }

            is WatchPaceCue -> {
                WireMessage.PaceCue(runId.toString(), kind, protocolVersion)
            }

            else -> {
                null
            }
        }

    private fun WireMessage.toDomain(): WatchMessage =
        when (this) {
            is WireMessage.RunDisplay -> {
                WatchRunDisplaySnapshot(
                    id(runId),
                    seq,
                    watchGeneratedAtNanos,
                    state,
                    elapsedMs,
                    distanceMeters,
                    currentPaceSecPerKm,
                    paceState,
                    cadenceSpm,
                    remainingMs,
                    remainingMeters,
                    goalCompleted,
                    goalProgress,
                    signalLost,
                    protocolVersion,
                ).also { require(it.validate() is DomainResult.Success) }
            }

            is WireMessage.RunCommand -> {
                WatchRunCommand(id(runId), commandSeq, command, protocolVersion, maxHeartRateBpm)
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

            is WireMessage.DeleteAccount -> {
                DeleteAccountData(id(deletionRequestId), protocolVersion)
            }

            is WireMessage.DeletionAck -> {
                AccountDeletionAck(id(deletionRequestId), protocolVersion)
            }

            is WireMessage.LivePacket -> {
                WatchLivePacket(id(runId), seq, watchElapsedRealtimeNanos, cadenceSpm, heartRateBpm, trusted, protocolVersion)
            }

            is WireMessage.PaceCue -> {
                WatchPaceCue(id(runId), kind, protocolVersion)
            }
        }

    private fun id(value: String) = Id(UUID.fromString(value))
}
