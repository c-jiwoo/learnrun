package com.learnrun.wear.connection

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMeasurementState
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class WearMessageRouterTest {
    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000616"))
    private val applier = WatchCommandApplier()
    private val measurement = FakeMeasurement()
    private val outbox = FakeOutbox()
    private var now = 1_000L
    private val router = WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, elapsedRealtimeNanos = { now })

    private fun command(
        seq: Long,
        type: WatchRunCommandType,
    ) = WatchRunCommand(runId, seq, type)

    @Test
    fun `적용한 명령만 센서를 조작하고 seq별로 답한다`() =
        runTest {
            router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))
            router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))
            router.onMessage(command(2, WatchRunCommandType.PAUSE))

            assertEquals(listOf("start", "pause"), measurement.calls)
            assertEquals(
                listOf(WatchCommandResult.APPLIED, WatchCommandResult.DUPLICATE, WatchCommandResult.APPLIED),
                outbox.sent.filterIsInstance<WatchCommandAck>().map { it.result },
            )
        }

    @Test
    fun `phone에 답을 보내지 못해도 명령은 적용하고 다음 명령을 계속 처리한다`() =
        runTest {
            outbox.failing = true
            router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))

            outbox.failing = false
            router.onMessage(command(2, WatchRunCommandType.FINISH))

            assertEquals(listOf("start", "end"), measurement.calls)
            assertEquals(WatchMeasurementState.FINISHED, applier.state)
            assertEquals(listOf(2L), outbox.sent.filterIsInstance<WatchCommandAck>().map { it.commandSeq })
        }

    @Test
    fun `센서 시작이 실패하면 시작을 되돌리고 거절로 답한다`() =
        runTest {
            measurement.failStart = true

            router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchMeasurementState.IDLE, applier.state)
            assertEquals(
                WatchCommandResult.REJECTED,
                outbox.sent
                    .filterIsInstance<WatchCommandAck>()
                    .single()
                    .result,
            )
        }

    @Test
    fun `시각 보정 요청에 받은 시각과 보내는 시각으로 답한다`() =
        runTest {
            router.onMessage(WatchClockPing(phoneSentNanos = 7))

            assertEquals(WatchClockPong(phoneSentNanos = 7, watchReceivedNanos = 1_000, watchSentNanos = 1_000), outbox.sent.single())
        }

    private class FakeMeasurement : WearMeasurement {
        val calls = mutableListOf<String>()
        var failStart = false

        override suspend fun start() {
            if (failStart) error("exercise unavailable")
            calls += "start"
        }

        override suspend fun pause() {
            calls += "pause"
        }

        override suspend fun resume() {
            calls += "resume"
        }

        override suspend fun end() {
            calls += "end"
        }
    }

    @Test
    fun `packet ACK는 답하지 않고 재전송 버퍼에 넘긴다`() =
        runTest {
            val acks = mutableListOf<WatchPacketAck>()
            val router = WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, { now }, onPacketAck = { acks += it })

            router.onMessage(WatchPacketAck(runId, 7))

            assertEquals(listOf(WatchPacketAck(runId, 7)), acks)
            assertEquals(emptyList<WatchMessage>(), outbox.sent)
        }

    private class FakeOutbox : WearPhoneOutbox {
        val sent = mutableListOf<WatchMessage>()
        var failing = false

        override suspend fun send(message: WatchMessage) {
            if (failing) error("phone not connected")
            sent += message
        }
    }
}
