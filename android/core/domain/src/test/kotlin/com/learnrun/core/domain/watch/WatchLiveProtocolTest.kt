package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.WatchLiveSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class WatchLiveProtocolTest {
    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000213"))
    private val otherRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000313"))
    private val second = 1_000_000_000L

    @Nested
    inner class CommandSequence {
        @Test
        fun `phone은 run마다 1부터 늘어나는 commandSeq를 붙인다`() {
            val sequencer = WatchCommandSequencer()

            val start = sequencer.next(runId, WatchRunCommandType.START_MEASUREMENT)
            val pause = sequencer.next(runId, WatchRunCommandType.PAUSE)
            val other = sequencer.next(otherRun, WatchRunCommandType.START_MEASUREMENT)

            assertEquals(listOf(1L, 2L, 1L), listOf(start.commandSeq, pause.commandSeq, other.commandSeq))
            assertEquals(WatchRunCommandType.PAUSE, pause.type)
        }
    }

    @Nested
    inner class CommandApply {
        private val applier = WatchCommandApplier()

        private fun command(
            seq: Long,
            type: WatchRunCommandType,
            run: Id = runId,
        ) = WatchRunCommand(run, seq, type)

        @Test
        fun `시작·일시정지·재개·종료를 차례로 적용한다`() {
            val results =
                listOf(
                    WatchRunCommandType.START_MEASUREMENT,
                    WatchRunCommandType.PAUSE,
                    WatchRunCommandType.RESUME,
                    WatchRunCommandType.FINISH,
                ).mapIndexed { index, type -> applier.apply(command(index + 1L, type)).result }

            assertEquals(List(4) { WatchCommandResult.APPLIED }, results)
            assertEquals(WatchMeasurementState.FINISHED, applier.state)
        }

        @Test
        fun `같은 seq를 다시 받으면 다시 적용하지 않고 DUPLICATE로 답한다`() {
            applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT))
            applier.apply(command(2, WatchRunCommandType.PAUSE))

            val again = applier.apply(command(2, WatchRunCommandType.PAUSE))

            assertEquals(WatchCommandResult.DUPLICATE, again.result)
            assertEquals(2L, again.commandSeq)
            assertEquals(WatchMeasurementState.PAUSED, applier.state)
        }

        @Test
        fun `모르는 run의 명령이나 지금 상태에 맞지 않는 명령은 거절한다`() {
            assertEquals(WatchCommandResult.REJECTED, applier.apply(command(1, WatchRunCommandType.PAUSE)).result)

            applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.REJECTED, applier.apply(command(2, WatchRunCommandType.RESUME)).result)
            assertEquals(WatchCommandResult.REJECTED, applier.apply(command(3, WatchRunCommandType.PAUSE, otherRun)).result)
            assertEquals(WatchMeasurementState.MEASURING, applier.state)
        }

        @Test
        fun `이미 지난 seq가 늦게 오면 순서를 되돌리지 않고 거절한다`() {
            applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT))
            applier.apply(command(3, WatchRunCommandType.PAUSE))

            assertEquals(WatchCommandResult.REJECTED, applier.apply(command(2, WatchRunCommandType.RESUME)).result)
            assertEquals(WatchMeasurementState.PAUSED, applier.state)
        }

        @Test
        fun `새 run의 시작은 이전 run이 끝났을 때 받는다`() {
            applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT))
            applier.apply(command(2, WatchRunCommandType.FINISH))

            val next = applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT, otherRun))

            assertEquals(WatchCommandResult.APPLIED, next.result)
            assertEquals(otherRun, applier.runId)
        }

        @Test
        fun `센서 시작이 실패해 되돌리면 같은 시작을 다시 받을 수 있다`() {
            val start = command(1, WatchRunCommandType.START_MEASUREMENT)
            applier.apply(start)

            applier.abortStart(start)

            assertEquals(WatchMeasurementState.IDLE, applier.state)
            assertEquals(WatchCommandResult.APPLIED, applier.apply(start).result)
        }

        @Test
        fun `protocol major가 다르면 거절한다`() {
            val result = applier.apply(command(1, WatchRunCommandType.START_MEASUREMENT).copy(protocolVersion = "2.0"))

            assertEquals(WatchCommandResult.REJECTED, result.result)
        }
    }

    @Nested
    inner class StartAck {
        private val sentAt = 100 * second
        private val timer = WatchStartAckTimer(runId, commandSeq = 1, sentAtNanos = sentAt)

        @Test
        fun `기본 대기 시간은 10초다`() {
            assertEquals(Duration.ofSeconds(10), WatchStartAckTimer.DEFAULT_TIMEOUT)
        }

        @Test
        fun `10초 안에 시작 ACK가 오면 전환하지 않는다`() {
            assertTrue(timer.onAck(WatchCommandAck(runId, 1, WatchCommandResult.APPLIED), atNanos = sentAt + 9 * second))

            assertFalse(timer.shouldFallBack(nowNanos = sentAt + 20 * second))
        }

        @Test
        fun `중복 응답도 시작 확인으로 본다`() {
            assertTrue(timer.onAck(WatchCommandAck(runId, 1, WatchCommandResult.DUPLICATE), atNanos = sentAt + second))
        }

        @Test
        fun `10초가 지나도록 ACK가 없으면 한 번만 전환한다`() {
            assertFalse(timer.shouldFallBack(nowNanos = sentAt + 9 * second))
            assertTrue(timer.shouldFallBack(nowNanos = sentAt + 10 * second))
            assertFalse(timer.shouldFallBack(nowNanos = sentAt + 11 * second))
        }

        @Test
        fun `전환한 뒤 늦게 온 ACK는 받지 않는다`() {
            timer.shouldFallBack(nowNanos = sentAt + 10 * second)

            assertFalse(timer.onAck(WatchCommandAck(runId, 1, WatchCommandResult.APPLIED), atNanos = sentAt + 12 * second))
        }

        @Test
        fun `다른 명령이나 거절 응답은 시작 확인이 아니다`() {
            assertFalse(timer.onAck(WatchCommandAck(runId, 2, WatchCommandResult.APPLIED), atNanos = sentAt + second))
            assertFalse(timer.onAck(WatchCommandAck(otherRun, 1, WatchCommandResult.APPLIED), atNanos = sentAt + second))
            assertFalse(timer.onAck(WatchCommandAck(runId, 1, WatchCommandResult.REJECTED), atNanos = sentAt + second))
        }
    }

    @Nested
    inner class ClockOffset {
        @Test
        fun `왕복 지연을 반으로 나눠 워치가 phone보다 앞선 시간을 구한다`() {
            // phone 10s에 보냄 → 워치 시계 13.1s에 받음 → 13.2s에 답함 → phone 10.4s에 받음. 편도 0.15s.
            val sync =
                WatchClock.sync(
                    phoneSentNanos = 10 * second,
                    watchReceivedNanos = 13_100_000_000L,
                    watchSentNanos = 13_200_000_000L,
                    phoneReceivedNanos = 10_400_000_000L,
                )

            assertEquals(2_950_000_000L, sync.offsetNanos)
            assertEquals(300_000_000L, sync.roundTripNanos)
        }

        @Test
        fun `워치 시각에서 offset을 빼 phone 시각으로 바꾼다`() {
            val sync = WatchClockSync(offsetNanos = 3 * second, roundTripNanos = 0)

            assertEquals(7 * second, sync.toPhoneNanos(10 * second))
        }
    }

    @Nested
    inner class LivePackets {
        private val receiver = WatchLiveReceiver(runId, WatchClockSync(offsetNanos = 3 * second, roundTripNanos = 0))

        private fun packet(
            seq: Long,
            watchNanos: Long = 100 * second + seq * second,
            heartRate: Int? = 140,
            cadence: Double? = 170.0,
            trusted: Boolean = true,
            run: Id = runId,
        ) = WatchLivePacket(run, seq, watchNanos, cadence, heartRate, trusted)

        @Test
        fun `phone 시각으로 바꾼 샘플을 낸다`() {
            assertEquals(WatchLiveSample(98 * second, 170.0, 140, trusted = true), receiver.receive(packet(1)))
        }

        @Test
        fun `같은 seq는 한 번만 내고 늦게 온 앞 seq도 받는다`() {
            val first = receiver.receive(packet(2))
            val duplicate = receiver.receive(packet(2))
            val late = receiver.receive(packet(1))

            assertEquals(99 * second, first?.elapsedRealtimeNanos)
            assertNull(duplicate)
            assertEquals(98 * second, late?.elapsedRealtimeNanos)
        }

        @Test
        fun `다른 run의 packet은 버린다`() {
            assertNull(receiver.receive(packet(1, run = otherRun)))
        }

        @Test
        fun `범위 밖 심박은 지우지 않고 신뢰 못 함으로 낸다`() {
            val sample = receiver.receive(packet(1, heartRate = 250))

            assertEquals(250, sample?.heartRateBpm)
            assertEquals(false, sample?.trusted)
        }

        @Test
        fun `워치가 신뢰 못 함으로 보낸 값은 그대로 신뢰 못 함이다`() {
            assertEquals(false, receiver.receive(packet(1, trusted = false))?.trusted)
        }

        @Test
        fun `전환으로 닫은 뒤 도착한 packet은 버린다`() {
            receiver.close()

            assertNull(receiver.receive(packet(1)))
            assertTrue(receiver.closed)
        }

        @Test
        fun `심박 0도 지우지 않고 신뢰 못 함으로 낸다`() {
            val sample = receiver.receive(packet(1, heartRate = 0))

            assertEquals(0, sample?.heartRateBpm)
            assertEquals(false, sample?.trusted)
        }

        @Test
        fun `protocol이 다르거나 seq·시각이 음수인 packet은 버린다`() {
            assertNull(receiver.receive(packet(1).copy(protocolVersion = "2.0")))
            assertNull(receiver.receive(packet(-1)))
            assertNull(receiver.receive(packet(2, watchNanos = -1)))
        }
    }
}
