package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.data.watch.WatchPrepStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMeasurementState
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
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

    @Test fun `준비 보관 후에만 ACK하고 측정 센서는 시작하지 않는다`() =
        runTest {
            val store = PrepStore()
            val prep = WatchScenarios.watchPrep()
            val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)
            val receiver = WatchPrepReceiver(store, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")))
            var refreshes = 0
            val withPrep =
                WearMessageRouter(
                    applier,
                    measurement,
                    outbox,
                    WearClockSync { now },
                    { now },
                    prepReceiver = receiver,
                    onPrepStored = {
                        assertEquals(envelope, store.saved)
                        assertTrue(outbox.sent.isEmpty())
                        refreshes++
                    },
                )
            withPrep.onMessage(envelope)
            assertEquals(envelope, store.saved)
            assertEquals(listOf(WatchPrepAck(prep.snapshot.runId)), outbox.sent)
            assertTrue(measurement.calls.isEmpty())
            assertEquals(1, refreshes)
        }

    @Test fun `보관 실패는 ACK하지 않고 다음 메시지를 처리할 수 있다`() =
        runTest {
            val store = PrepStore().apply { fail = true }
            val prep = WatchScenarios.watchPrep()
            val receiver = WatchPrepReceiver(store, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")))
            val withPrep = WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, { now }, prepReceiver = receiver)
            var failed = false
            try {
                withPrep.onMessage(WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT))
            } catch (_: IllegalStateException) {
                failed = true
            }
            assertTrue(failed)
            assertTrue(outbox.sent.isEmpty())
            withPrep.onMessage(WatchClockPing(7))
            assertEquals(1, outbox.sent.size)
        }

    @Test
    fun `측정 중 준비는 저장하지 않고 화면 갱신과 ACK도 보내지 않는다`() =
        runTest {
            val store = PrepStore()
            val prep = WatchScenarios.watchPrep()
            var changed = false
            val receiver = WatchPrepReceiver(store, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")))
            val guarded =
                WearMessageRouter(
                    applier,
                    measurement,
                    outbox,
                    WearClockSync { now },
                    { now },
                    prepReceiver = receiver,
                    canReceivePrep = { false },
                    onPrepStored = { changed = true },
                )
            var rejected = false
            try {
                guarded.onMessage(WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT))
            } catch (_: IllegalStateException) {
                rejected = true
            }
            assertTrue(rejected)
            assertEquals(null, store.saved)
            assertTrue(outbox.sent.isEmpty())
            assertEquals(false, changed)
        }

    @Test
    fun `phone 계정 상태는 처리기로 넘기고 답하지 않는다`() =
        runTest {
            val received = mutableListOf<com.learnrun.core.domain.watch.WatchAccountState>()
            val accountRouter =
                WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, { now }, onAccountState = { received += it })
            val state =
                com.learnrun.core.domain.watch
                    .WatchAccountState(runId)

            accountRouter.onMessage(state)

            assertEquals(listOf(state), received)
            assertTrue(outbox.sent.isEmpty())
            assertTrue(measurement.calls.isEmpty())
        }

    @Test
    fun `ACK 전송 실패에도 저장한 준비를 열린 화면에 알린다`() =
        runTest {
            val store = PrepStore()
            val prep = WatchScenarios.watchPrep()
            var changes = 0
            outbox.failing = true
            val receiver = WatchPrepReceiver(store, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")))
            val receiverRouter =
                WearMessageRouter(
                    applier,
                    measurement,
                    outbox,
                    WearClockSync { now },
                    { now },
                    prepReceiver = receiver,
                    onPrepStored = { changes++ },
                )
            receiverRouter.onMessage(WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT))
            assertEquals(1, changes)
            assertTrue(store.saved != null)
        }

    private class PrepStore : WatchPrepStore {
        var saved: WatchPrepEnvelope? = null
        var fail = false

        override suspend fun read() = DomainResult.Success(saved)

        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
            if (fail) return DomainResult.Failure(DomainError.Unavailable())
            saved = envelope
            return DomainResult.Success(Unit)
        }

        override suspend fun clear(): DomainResult<Unit> {
            saved = null
            return DomainResult.Success(Unit)
        }
    }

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

    @Test
    fun `실패 원인이 달라도 시작 실패는 REJECTED이고 다음 시작을 다시 처리한다`() =
        runTest {
            for (failure in WearStartFailure.entries) {
                measurement.startError = WearStartException(failure, IllegalStateException())
                router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))
                assertEquals(WatchMeasurementState.IDLE, applier.state)
                assertEquals(
                    WatchCommandResult.REJECTED,
                    outbox.sent
                        .filterIsInstance<WatchCommandAck>()
                        .last()
                        .result,
                )
            }
            measurement.startError = null
            router.onMessage(command(2, WatchRunCommandType.START_MEASUREMENT))
            assertEquals(WatchMeasurementState.MEASURING, applier.state)
        }

    @Test
    fun `시작 ACK 송신 결과를 알리되 ACK 실패가 측정을 실패로 되돌리지 않는다`() =
        runTest {
            val delivery = mutableListOf<Boolean>()
            val replying =
                WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, { now }, onStartAckDelivered = {
                    delivery +=
                        it
                })
            outbox.failing = true
            replying.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))
            assertEquals(listOf(false), delivery)
            assertEquals(WatchMeasurementState.MEASURING, applier.state)
            outbox.failing = false
            replying.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT))
            assertEquals(listOf(false, true), delivery)
            assertEquals(listOf("start"), measurement.calls)
        }

    private class FakeMeasurement : WearMeasurement {
        var startError: Exception? = null
        val calls = mutableListOf<String>()
        val maximums = mutableListOf<Int?>()
        var failStart = false

        override suspend fun start(maxHeartRateBpm: Int?) {
            maximums += maxHeartRateBpm
            start()
        }

        override suspend fun start() {
            startError?.let { throw it }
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
    fun `양수 아닌 최대 심박 명령은 거절하고 측정을 시작하지 않는다`() =
        runTest {
            router.onMessage(command(1, WatchRunCommandType.START_MEASUREMENT).copy(maxHeartRateBpm = 0))
            assertTrue(measurement.maximums.isEmpty())
            assertTrue(measurement.calls.isEmpty())
            assertEquals(
                WatchCommandResult.REJECTED,
                outbox.sent
                    .filterIsInstance<WatchCommandAck>()
                    .single()
                    .result,
            )
        }

    @Test
    fun `시작 명령의 최대 심박은 한 번 전달하고 중복 명령은 덮어쓰지 않는다`() =
        runTest {
            val first = command(1, WatchRunCommandType.START_MEASUREMENT).copy(maxHeartRateBpm = 195)
            router.onMessage(first)
            router.onMessage(first.copy(maxHeartRateBpm = 180))
            assertEquals(listOf(195), measurement.maximums)
            router.onMessage(command(2, WatchRunCommandType.FINISH))
            router.onMessage(command(3, WatchRunCommandType.START_MEASUREMENT))
            assertEquals(listOf(195, null), measurement.maximums)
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

    @Test
    fun `계정 삭제 요청은 handler가 돌려준 ACK만 답하고 센서는 건드리지 않는다`() =
        runTest {
            val handled = mutableListOf<DeleteAccountData>()
            val command = DeleteAccountData(WatchScenarios.DELETION_ID)
            val acking =
                WearMessageRouter(applier, measurement, outbox, WearClockSync { now }, { now }, onDeleteAccount = { request ->
                    handled += request
                    AccountDeletionAck(request.deletionRequestId)
                })

            acking.onMessage(command)
            acking.onMessage(command)
            router.onMessage(command)

            assertEquals(listOf(command, command), handled)
            assertEquals(List(2) { AccountDeletionAck(WatchScenarios.DELETION_ID) }, outbox.sent)
            assertTrue(measurement.calls.isEmpty())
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
