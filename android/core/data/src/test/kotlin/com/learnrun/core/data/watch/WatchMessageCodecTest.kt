package com.learnrun.core.data.watch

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
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.core.fixtures.watch.WatchScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class WatchMessageCodecTest {
    @Test
    fun `표시 snapshot은 결측과 단위를 보존하고 비정상 값은 거절한다`() {
        val display =
            WatchRunDisplaySnapshot(
                runId,
                10,
                1_000_000_000,
                RunSessionState.PAUSED,
                60_000,
                200.0,
                310.5,
                PaceState.IN_RANGE,
                172.5,
                120_000,
                null,
                false,
                0.25,
                false,
            )
        assertEquals(display, WatchMessageCodec.decode(WatchMessageCodec.encode(display)!!))
        val missing = display.copy(currentPaceSecPerKm = null, paceState = null, cadenceSpm = null, goalProgress = null)
        assertEquals(missing, WatchMessageCodec.decode(WatchMessageCodec.encode(missing)!!))
        assertNull(WatchMessageCodec.encode(display.copy(distanceMeters = Double.NaN)))
        assertNull(WatchMessageCodec.encode(display.copy(goalProgress = 1.1)))
        val encoded = WatchMessageCodec.encode(display)!!.decodeToString()
        for (invalid in listOf(
            encoded.replace("\"seq\":10", "\"seq\":0"),
            encoded.replace("PAUSED", "FINISHING"),
            encoded.replace("\"elapsedMs\":60000", "\"elapsedMs\":-1"),
            encoded.replace("\"protocolVersion\":\"${WatchProtocol.VERSION}\"", "\"protocolVersion\":\"9.0\""),
        )) {
            assertNull(WatchMessageCodec.decode(invalid.toByteArray()))
        }
    }

    @Test
    fun `모르는 메시지 종류는 예외 없이 버린다`() {
        // 이전 앱이 보낸, 지금은 없앤 accountState·prep 같은 종류도 같다. 수신 루프가 죽지 않게 null로 끝난다.
        assertNull(WatchMessageCodec.decode("""{"type":"futureMessage","ownerId":"x","protocolVersion":"1.0"}""".toByteArray()))
        assertNull(WatchMessageCodec.decode("""{"type":"accountState","ownerId":"not-a-uuid","protocolVersion":"1.0"}""".toByteArray()))
        assertNull(WatchMessageCodec.decode("""{"type":"prepCancel","protocolVersion":"1.3"}""".toByteArray()))
    }

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000217"))

    @Test
    fun `선택적 최대 심박은 왕복하고 구버전 명령은 최대값 없이 읽힌다`() {
        val command = WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT, maxHeartRateBpm = 195)
        assertEquals(command, WatchMessageCodec.decode(WatchMessageCodec.encode(command)!!))
        val legacy = """{"type":"runCommand","runId":"$runId","commandSeq":1,"command":"START_MEASUREMENT","protocolVersion":"1.0"}"""
        assertEquals(
            WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT, "1.0"),
            WatchMessageCodec.decode(legacy.toByteArray()),
        )
    }

    @Test
    fun `실시간 메시지는 보낸 그대로 읽힌다`() {
        val messages =
            listOf(
                WatchRunCommand(runId, 3, WatchRunCommandType.PAUSE),
                WatchCommandAck(runId, 3, WatchCommandResult.DUPLICATE),
                WatchClockPing(10_000_000_000L),
                WatchPacketAck(runId, 41),
                WatchClockPong(10_000_000_000L, 13_100_000_000L, 13_200_000_000L),
                WatchLivePacket(runId, 7, 123_456_789L, cadenceSpm = 172.5, heartRateBpm = 0, trusted = false),
                WatchLivePacket(runId, 8, 223_456_789L, cadenceSpm = null, heartRateBpm = null, trusted = true),
            )

        messages.forEach { message ->
            assertEquals(message, WatchMessageCodec.decode(WatchMessageCodec.encode(message)!!))
        }
    }

    @Test
    fun `모르는 필드는 무시한다`() {
        val bytes = """{"type":"clockPing","phoneSentNanos":5,"protocolVersion":"1.1","extra":true}""".toByteArray()

        assertEquals(WatchClockPing(5, "1.1"), WatchMessageCodec.decode(bytes))
    }

    @Test
    fun `모르는 종류나 깨진 바이트는 null이다`() {
        assertNull(WatchMessageCodec.decode("""{"type":"unknown","protocolVersion":"1.0"}""".toByteArray()))
        assertNull(WatchMessageCodec.decode("not json".toByteArray()))
        assertNull(
            WatchMessageCodec.decode(
                """{"type":"runCommand","runId":"bad","commandSeq":1,"command":"PAUSE","protocolVersion":"1.0"}""".toByteArray(),
            ),
        )
    }

    @Test
    fun `계정 삭제 요청과 ACK는 runId 없이 왕복하고 version은 받은 그대로 남는다`() {
        val id = WatchScenarios.DELETION_ID
        val command = DeleteAccountData(id)
        val ack = AccountDeletionAck(id)

        assertEquals(command, WatchMessageCodec.decode(WatchMessageCodec.encode(command)!!))
        assertEquals(ack, WatchMessageCodec.decode(WatchMessageCodec.encode(ack)!!))
        assertFalse(WatchMessageCodec.encode(command)!!.decodeToString().contains("runId"))
        val old = """{"type":"deleteAccount","deletionRequestId":"$id","protocolVersion":"2.0"}""".toByteArray()
        assertEquals(DeleteAccountData(id, "2.0"), WatchMessageCodec.decode(old))
    }
}
