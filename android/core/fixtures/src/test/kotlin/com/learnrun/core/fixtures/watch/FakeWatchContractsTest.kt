package com.learnrun.core.fixtures.watch

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.PendingWatchDeletion
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchDeletionState
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneId
import java.util.UUID

class FakeWatchContractsTest {
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))

    private fun validation(result: DomainResult<*>): DomainError.Validation? = result.errorOrNull() as? DomainError.Validation

    @Nested
    inner class StatusProvider {
        @Test
        fun `초기 상태를 먼저 보내고 바뀐 상태를 순서대로 보낸다`() =
            runTest {
                val provider = FakeWatchStatusProvider(WatchStatus.NOT_PAIRED)

                provider.observe().test {
                    assertEquals(WatchStatus.NOT_PAIRED, awaitItem())
                    WatchScenarios.CONNECT_FLOW.drop(1).forEach { provider.emit(it) }
                    assertEquals(WatchStatus.NO_PERMISSION, awaitItem())
                    assertEquals(WatchStatus.CONNECTED, awaitItem())
                }
            }

        @Test
        fun `네 상태를 모두 거치는 전환을 순서대로 받는다`() =
            runTest {
                val provider = FakeWatchStatusProvider()
                val transitions = WatchScenarios.CONNECT_FLOW + WatchScenarios.DISCONNECT_FLOW.drop(1)

                provider.observe().test {
                    assertEquals(WatchStatus.NOT_PAIRED, awaitItem())
                    transitions.drop(1).forEach {
                        provider.emit(it)
                        assertEquals(it, awaitItem())
                    }
                    assertEquals(WatchStatus.CONNECTED, provider.current)
                }
                assertEquals(WatchStatus.entries.toSet(), transitions.toSet())
            }

        @Test
        fun `늦게 구독해도 최신 상태를 받는다`() =
            runTest {
                val provider = FakeWatchStatusProvider()
                WatchScenarios.DISCONNECT_FLOW.forEach { provider.emit(it) }

                provider.observe().test {
                    assertEquals(WatchScenarios.DISCONNECT_FLOW.last(), awaitItem())
                }
            }

        @Test
        fun `기본 초기 상태는 미연결이고 연결됨에서만 워치 방식을 쓸 수 있다`() {
            assertEquals(WatchStatus.NOT_PAIRED, FakeWatchStatusProvider().current)
            assertEquals(listOf(WatchStatus.CONNECTED), WatchStatus.entries.filter { it.canUseWatchModes })
        }
    }

    @Nested
    inner class PrepSender {
        private val sender = FakeWatchPrepSender(clock)

        @Test
        fun `받은 요청과 snapshot을 호출 순서대로 남기고 같은 runId를 유지한다`() =
            runTest {
                val first = WatchScenarios.watchPrep()
                val second = WatchScenarios.watchPrep(runId = WatchScenarios.OTHER_RUN_ID)

                assertTrue(sender.send(first.request, first.snapshot) is DomainResult.Success)
                assertTrue(sender.send(second.request, second.snapshot) is DomainResult.Success)

                assertEquals(listOf(first, second), sender.calls)
                sender.calls.forEach { assertEquals(it.request.start.runId, it.snapshot.runId) }
                assertEquals(listOf(WatchScenarios.RUN_ID, WatchScenarios.OTHER_RUN_ID), sender.calls.map { it.snapshot.runId })
            }

        @Test
        fun `다음 결과를 실패로 정하면 그 호출만 실패하고 이후는 성공한다`() =
            runTest {
                val prep = WatchScenarios.watchPrep()
                sender.enqueueResult(DomainResult.Failure(DomainError.Offline))

                assertEquals(DomainError.Offline, sender.send(prep.request, prep.snapshot).errorOrNull())
                assertTrue(sender.send(prep.request, prep.snapshot) is DomainResult.Success)
                assertEquals(2, sender.calls.size)
            }

        @Test
        fun `runId가 없으면 보완하지 않고 REQUIRED로 막는다`() =
            runTest {
                val prep = WatchScenarios.missingRunId()

                val error = validation(sender.send(prep.request, prep.snapshot))

                assertEquals(ValidationCodes.REQUIRED, error?.code)
                assertEquals("request.start.runId", error?.field)
            }

        @Test
        fun `요청과 snapshot의 runId가 다르면 MISMATCH로 막는다`() =
            runTest {
                val prep = WatchScenarios.mismatchedRunId()

                val error = validation(sender.send(prep.request, prep.snapshot))

                assertEquals(ValidationCodes.MISMATCH, error?.code)
                assertEquals("snapshot.runId", error?.field)
            }

        @Test
        fun `실패 결과를 정해 둬도 계약 위반은 Validation으로 먼저 막는다`() =
            runTest {
                val prep = WatchScenarios.missingRunId()
                sender.enqueueResult(DomainResult.Failure(DomainError.Offline))

                assertEquals(ValidationCodes.REQUIRED, validation(sender.send(prep.request, prep.snapshot))?.code)
                val valid = WatchScenarios.watchPrep()
                assertEquals(DomainError.Offline, sender.send(valid.request, valid.snapshot).errorOrNull())
            }
    }

    @Nested
    inner class PrepEnvelope {
        @Test
        fun `WATCH가 아닌 방식과 측정 종류는 NOT_ALLOWED다`() {
            val phoneWatch = WatchScenarios.phoneWatchPrep()
            val assessment = WatchScenarios.assessmentPrep()

            val modeError = validation(WatchPrepEnvelope.of(phoneWatch.request, phoneWatch.snapshot, clock.now()))
            val kindError = validation(WatchPrepEnvelope.of(assessment.request, assessment.snapshot, clock.now()))

            assertEquals(ValidationCodes.NOT_ALLOWED to "request.start.mode", modeError?.code to modeError?.field)
            assertEquals(ValidationCodes.NOT_ALLOWED to "request.start.kind", kindError?.code to kindError?.field)
        }

        @Test
        fun `워치 시작일이 snapshot 날짜와 다르면 시작을 막는다`() {
            val prep = WatchScenarios.watchPrep()
            val envelope = WatchPrepEnvelope.of(prep.request, prep.snapshot, clock.now()).getOrNull()!!

            assertTrue(envelope.validateForStart(WatchScenarios.STARTED_AT.plus(Duration.ofMinutes(10))) is DomainResult.Success)
            val error = validation(envelope.validateForStart(WatchScenarios.STARTED_AT.plus(Duration.ofDays(1))))
            assertEquals(ValidationCodes.MISMATCH to "snapshot.localDate", error?.code to error?.field)
        }

        @Test
        fun `호환되지 않는 protocol version은 거절한다`() {
            val prep = WatchScenarios.watchPrep()

            val error = validation(WatchPrepEnvelope(prep.request, prep.snapshot, clock.now(), protocolVersion = "2.0").validate())

            assertEquals(ValidationCodes.NOT_ALLOWED to "protocolVersion", error?.code to error?.field)
        }
    }

    @Nested
    inner class Protocol {
        @Test
        fun `major가 같으면 호환되고 형식이 틀리면 INVALID_FORMAT이다`() {
            assertTrue(WatchProtocol.isCompatible(WatchProtocol.VERSION))
            assertTrue(WatchProtocol.isCompatible("1.7"))
            assertFalse(WatchProtocol.isCompatible("2.0"))
            assertFalse(WatchProtocol.isCompatible("v1"))

            val error = validation(WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.PAUSE, protocolVersion = "v1").validate())
            assertEquals(ValidationCodes.INVALID_FORMAT, error?.code)
        }

        @Test
        fun `run 명령 seq는 1부터다`() {
            val ok = WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.START_MEASUREMENT)
            val zero = ok.copy(commandSeq = 0)

            assertTrue(ok.validate() is DomainResult.Success)
            assertEquals(ValidationCodes.OUT_OF_RANGE to "commandSeq", validation(zero.validate())?.let { it.code to it.field })
        }

        @Test
        fun `live packet은 범위 밖 심박을 지우지 않고 음수 값만 거절한다`() {
            val packets = WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 3)
            val untrusted = packets.first().copy(heartRateBpm = 240, trusted = false)

            assertTrue(packets.all { it.validate() is DomainResult.Success })
            assertEquals(listOf(0L, 1L, 2L), packets.map { it.seq })
            assertTrue(untrusted.validate() is DomainResult.Success)
            assertEquals("cadenceSpm", validation(packets.first().copy(cadenceSpm = -1.0).validate())?.field)
            assertEquals("seq", validation(packets.first().copy(seq = -1).validate())?.field)
        }

        @Test
        fun `계정 삭제 tombstone은 같은 요청의 ACK에서만 끝나고 ACK 뒤에는 다시 예약하지 않는다`() {
            val id = WatchScenarios.DELETION_ID
            val pending = PendingWatchDeletion.create(id, WatchScenarios.NODE_ID, clock.now()).getOrNull()!!
            val other = Id(UUID.fromString("9b2f0c1e-1111-4a2b-8c3d-000000000013"))

            assertEquals(DeleteAccountData(id), pending.command())
            assertEquals(ValidationCodes.MISMATCH, validation(pending.acknowledge(AccountDeletionAck(other)))?.code)
            val done = pending.acknowledge(AccountDeletionAck(id)).getOrNull()!!
            assertEquals(WatchDeletionState.ACKNOWLEDGED, done.state)
            assertEquals(done, done.acknowledge(AccountDeletionAck(id)).getOrNull())
            assertEquals(ValidationCodes.INVALID_TRANSITION, validation(done.reschedule(clock.now()))?.code)
            assertEquals(ValidationCodes.REQUIRED, validation(PendingWatchDeletion.create(id, " ", clock.now()))?.code)
        }
    }

    @Nested
    inner class DataLayer {
        private val layer = FakeWatchDataLayer()

        @Test
        fun `연결이 끊기면 보내지 못하고 Offline이다`() {
            layer.disconnect()

            val result = layer.sendToWatch(WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(DomainError.Offline, result.errorOrNull())
            assertTrue(layer.receivedByWatch.isEmpty())
        }

        @Test
        fun `연결되면 워치가 받고 명령마다 ACK를 phone에 돌려준다`() {
            val prep = WatchScenarios.watchPrep()
            val envelope = WatchPrepEnvelope.of(prep.request, prep.snapshot, clock.now()).getOrNull()!!
            val command = WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.START_MEASUREMENT)

            layer.sendToWatch(envelope)
            layer.sendToWatch(command)

            assertEquals(listOf(envelope, command), layer.receivedByWatch)
            assertEquals(
                listOf(WatchPrepAck(WatchScenarios.RUN_ID), WatchCommandAck(WatchScenarios.RUN_ID, 1, WatchCommandResult.APPLIED)),
                layer.receivedByPhone,
            )
        }

        @Test
        fun `같은 seq 명령을 다시 받으면 DUPLICATE로 ACK한다`() {
            val command = WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.PAUSE)

            layer.sendToWatch(command)
            layer.sendToWatch(command)

            assertEquals(
                listOf(WatchCommandResult.APPLIED, WatchCommandResult.DUPLICATE),
                layer.receivedByPhone.filterIsInstance<WatchCommandAck>().map { it.result },
            )
        }

        @Test
        fun `유실을 정하면 보낸 쪽은 성공하지만 ACK가 없고 다시 보내면 도착한다`() {
            val delete = DeleteAccountData(WatchScenarios.DELETION_ID)
            layer.dropNextToWatch(1)

            assertTrue(layer.sendToWatch(delete) is DomainResult.Success)
            assertTrue(layer.receivedByPhone.isEmpty())

            layer.sendToWatch(delete)
            layer.sendToWatch(delete)
            assertEquals(List(2) { AccountDeletionAck(WatchScenarios.DELETION_ID) }, layer.receivedByPhone)
        }

        @Test
        fun `ACK를 끄면 워치는 받지만 응답하지 않는다`() {
            layer.autoAck = false

            layer.sendToWatch(WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(1, layer.receivedByWatch.size)
            assertTrue(layer.receivedByPhone.isEmpty())
        }

        @Test
        fun `워치가 보낸 live packet은 연결됐을 때만 phone에 순서대로 도착한다`() =
            runTest {
                val packets = WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 4)

                layer.phoneMessages().test {
                    layer.sendToPhone(packets[0])
                    layer.disconnect()
                    assertEquals(DomainError.Offline, layer.sendToPhone(packets[1]).errorOrNull())
                    layer.connect()
                    packets.drop(1).forEach { layer.sendToPhone(it) }

                    assertEquals(packets, List(4) { awaitItem() as WatchLivePacket })
                }
            }
    }
}
