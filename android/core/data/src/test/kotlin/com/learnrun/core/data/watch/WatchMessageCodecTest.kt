package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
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
import com.learnrun.core.domain.watch.WatchPrepCancel
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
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
    fun `종료 기록과 저장 ACK가 왕복한다`() {
        val prep = WatchScenarios.watchPrep()
        val startedAt = WatchScenarios.STARTED_AT
        val tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(600),
                elapsedMs = 600_000,
                movingMs = 590_000,
                distanceMeters = 2_000.0,
                splits = listOf(Split(0, 1_000.0, 295_000, 295.0)),
                trackingEndReason = TrackingEndReason.USER,
                trackingRuleVersion = "tracking-1",
            )
        val record = WatchRunRecord(WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30)), startedAt, tracking)
        val ack = WatchRunRecordAck(record.runId, WatchRecordAckResult.SAVED)

        assertEquals(record, WatchMessageCodec.decode(WatchMessageCodec.encode(record)!!))
        assertEquals(ack, WatchMessageCodec.decode(WatchMessageCodec.encode(ack)!!))
    }

    @Test
    fun `준비값과 종료 기록의 ownerId는 있든 없든 왕복하고 필드가 없는 구버전은 소유자 없음으로 읽힌다`() {
        val prep = WatchScenarios.watchPrep()
        val startedAt = WatchScenarios.STARTED_AT
        val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000406"))
        val tracking = Tracking.empty().copy(endedAt = startedAt.plusSeconds(600), elapsedMs = 600_000, trackingRuleVersion = "tracking-1")
        listOf(owner, null).forEach { ownerId ->
            val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30), ownerId = ownerId)
            val record = WatchRunRecord(envelope, startedAt, tracking)
            assertEquals(envelope, WatchMessageCodec.decode(WatchMessageCodec.encode(envelope)!!))
            assertEquals(record, WatchMessageCodec.decode(WatchMessageCodec.encode(record)!!))
            // 워치는 받은 준비값을 같은 codec으로 보관했다가 기록에 실어 돌려보낸다.
            val stored = WatchMessageCodec.decode(WatchMessageCodec.encode(envelope)!!) as WatchPrepEnvelope
            val resent = WatchMessageCodec.decode(WatchMessageCodec.encode(WatchRunRecord(stored, startedAt, tracking))!!) as WatchRunRecord
            assertEquals(ownerId, resent.prep.ownerId)
        }

        val withOwner =
            WatchRunRecord(WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30), ownerId = owner), startedAt, tracking)
        val legacy = WatchMessageCodec.encode(withOwner)!!.decodeToString().replace("\"ownerId\":\"$owner\",", "")
        assertFalse(legacy.contains("ownerId"))
        assertEquals(withOwner.copy(prep = withOwner.prep.copy(ownerId = null)), WatchMessageCodec.decode(legacy.toByteArray()))
    }

    @Test
    fun `모르는 메시지 종류는 예외 없이 버린다`() {
        // 이전 워치 앱이 처음 보는 accountState를 받는 경우와 같다. 수신 루프가 죽지 않게 null로 끝난다.
        assertNull(WatchMessageCodec.decode("""{"type":"futureMessage","ownerId":"x","protocolVersion":"1.0"}""".toByteArray()))
        assertNull(WatchMessageCodec.decode("""{"type":"accountState","ownerId":"not-a-uuid","protocolVersion":"1.0"}""".toByteArray()))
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

    // S15P31E104-598: 준비 취소는 runId가 있든 없든 왕복한다.
    @Test
    fun `준비 취소는 runId가 있든 없든 왕복한다`() {
        val any = WatchPrepCancel()
        val one = WatchPrepCancel(WatchScenarios.RUN_ID)

        assertEquals(any, WatchMessageCodec.decode(WatchMessageCodec.encode(any)!!))
        assertEquals(one, WatchMessageCodec.decode(WatchMessageCodec.encode(one)!!))
    }
}
