package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneId
import java.util.UUID

/** 전송·보관·ACK를 실제 codec으로 왕복시킨다. 센서나 Data Layer 라디오만 대역으로 바꾼다. */
class WatchPrepTransferTest {
    @Test fun `요청에 붙은 여정과 준비 완료 여정이 다르면 보완하지 않고 거절한다`() {
        val snapshot =
            envelope.snapshot.copy(
                journeyId = envelope.snapshot.ladderId,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                stageRuleVersion = "stage-2.0.0",
            )
        val wrong =
            envelope.copy(
                snapshot = snapshot,
                request = envelope.request.copy(start = envelope.request.start.copy(startSnapshot = envelope.snapshot)),
            )
        assertTrue(wrong.validate() is DomainResult.Failure)
        assertTrue(snapshot.copy(journeyKind = null).validate() is DomainResult.Failure)
    }

    @Test fun `여정과 규칙 버전 및 늘리기 줄이기 목표가 준비값 왕복에서 보존된다`() {
        val journey = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND
        for ((kind, goal) in listOf(
            journey to
                com.learnrun.core.domain.model.Goal(
                    com.learnrun.core.domain.model.Axis.DURATION,
                    durationMs = 1_800_000,
                    distanceMeters = 3970.0,
                ),
            com.learnrun.core.domain.model.stage.JourneyKind.REDUCE to
                com.learnrun.core.domain.model.Goal(
                    com.learnrun.core.domain.model.Axis.DISTANCE,
                    distanceMeters = 5000.0,
                    targetTimeMs = 1_800_000,
                ),
        )) {
            val snapshot =
                envelope.snapshot.copy(
                    axis = goal.axis,
                    journeyId = envelope.snapshot.ladderId,
                    journeyKind = kind,
                    stageRuleVersion = "stage-2.0.0",
                    preparedGoalSnapshot =
                        envelope.request.start.goalSnapshot!!
                            .copy(goal = goal),
                )
            val full =
                envelope.copy(
                    snapshot = snapshot,
                    request =
                        envelope.request.copy(
                            start =
                                envelope.request.start.copy(
                                    goalSnapshot = snapshot.preparedGoalSnapshot,
                                    startSnapshot = snapshot,
                                ),
                        ),
                )
            assertEquals(full, roundTrip(full))
        }
    }

    @Test fun `여정 필드가 없는 이전 준비값은 null이고 잘못된 여정 종류는 거절한다`() {
        val bytes = requireNotNull(WatchMessageCodec.encode(envelope)).decodeToString()
        val legacy = bytes.replace(Regex(",?\"(?:journeyId|journeyKind|stageRuleVersion)\":(?:null|\"[^\"]*\")"), "")
        val decoded = WatchMessageCodec.decode(legacy.toByteArray()) as WatchPrepEnvelope
        assertNull(decoded.snapshot.journeyId)
        assertNull(decoded.snapshot.journeyKind)
        val invalid = bytes.replace("\"axis\":", "\"journeyKind\":\"UNKNOWN\",\"axis\":")
        assertNull(WatchMessageCodec.decode(invalid.toByteArray()))
    }

    private val prep = WatchScenarios.watchPrep()
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val envelope = WatchPrepEnvelope(prep.request, prep.snapshot, clock.now())

    @Test fun `준비값 전체와 ACK가 왕복한다`() {
        val start =
            prep.request.start.copy(
                checkIn = CheckInInput(true, listOf("KNEE"), 3, clock.now()),
                weather = listOf(WeatherHour(clock.now(), 5.2, 90.0)),
                selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(1)),
                preparedPlanVersion = 42,
                startSnapshot = prep.snapshot.copy(preparedGoalSnapshot = prep.request.start.goalSnapshot),
            )
        val full = envelope.copy(request = prep.request.copy(start = start))
        assertEquals(full, roundTrip(full))
        assertEquals(WatchPrepAck(prep.snapshot.runId), roundTrip(WatchPrepAck(prep.snapshot.runId)))
        assertEquals(envelope, roundTrip(envelope))
        assertEquals(
            envelope.copy(request = prep.request.copy(start = start.copy(goalSnapshot = null))),
            roundTrip(envelope.copy(request = prep.request.copy(start = start.copy(goalSnapshot = null)))),
        )
    }

    @Test fun `깨진 날짜나 누락된 준비 필드는 예외 대신 거절한다`() {
        val bytes = requireNotNull(WatchMessageCodec.encode(envelope)).decodeToString()
        assertNull(WatchMessageCodec.decode(bytes.replace(clock.now().toString(), "not-a-date").toByteArray()))
        assertNull(WatchMessageCodec.decode("""{"type":"prep","payload":{},"protocolVersion":"1.0"}""".toByteArray()))
    }

    @Test fun `타입이 다른 weightKg나 weather도 예외 대신 거절한다`() {
        val bytes = requireNotNull(WatchMessageCodec.encode(envelope)).decodeToString()
        assertNull(WatchMessageCodec.decode(bytes.replace(Regex("\"weightKg\":[0-9.]+"), "\"weightKg\":\"heavy\"").toByteArray()))
        assertNull(WatchMessageCodec.decode(bytes.replace(Regex("""\"weather\":\[[^\]]*]"""), "\"weather\":{}").toByteArray()))
    }

    @Test fun `전송 중 즉시 받은 보관 ACK도 성공한다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>()
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox { message ->
                        val stored = receiver.receive(roundTrip(message) as WatchPrepEnvelope)
                        inbox.emit(roundTrip((stored as DomainResult.Success).value))
                        DomainResult.Success(Unit)
                    },
                    inbox.asInbox(),
                    clock,
                )
            assertEquals(DomainResult.Success(Unit), sender.send(prep.request, prep.snapshot))
            assertEquals(envelope, store.saved)
        }

    @Test fun `로그인한 계정이 있으면 보낸 준비값에 ownerId가 실린다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000406"))
            val inbox = MutableSharedFlow<WatchMessage>()
            val sent = mutableListOf<WatchMessage>()
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox { message ->
                        sent += roundTrip(message)
                        inbox.emit(WatchPrepAck(prep.snapshot.runId))
                        DomainResult.Success(Unit)
                    },
                    inbox.asInbox(),
                    clock,
                    accountId = { owner },
                )
            assertEquals(DomainResult.Success(Unit), sender.send(prep.request, prep.snapshot))
            assertEquals(listOf<WatchMessage>(envelope.copy(ownerId = owner)), sent)
        }

    @Test fun `로그인한 계정이 없으면 보내지 않고 Unauthenticated로 실패한다`() =
        runTest {
            var sends = 0
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox {
                        sends++
                        DomainResult.Success(Unit)
                    },
                    MutableSharedFlow<WatchMessage>().asInbox(),
                    clock,
                    accountId = { null },
                )
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), sender.send(prep.request, prep.snapshot))
            assertEquals(0, sends)
        }

    @Test fun `메시지 전송만 완료되고 ACK가 없으면 실패한다`() =
        runTest {
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox { DomainResult.Success(Unit) },
                    MutableSharedFlow<WatchMessage>().asInbox(),
                    clock,
                    Duration.ofMillis(100),
                )
            assertEquals(DomainResult.Failure(DomainError.Offline), sender.send(prep.request, prep.snapshot))
        }

    @Test fun `다른 runId나 호환 안 되는 ACK로는 성공하지 않는다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>()
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox {
                        inbox.emit(WatchPrepAck(WatchScenarios.OTHER_RUN_ID))
                        inbox.emit(WatchPrepAck(prep.snapshot.runId, "2.0"))
                        DomainResult.Success(Unit)
                    },
                    inbox.asInbox(),
                    clock,
                    Duration.ofMillis(100),
                )
            val result = async { sender.send(prep.request, prep.snapshot) }
            runCurrent()
            assertFalse(result.isCompleted)
            advanceTimeBy(100)
            assertEquals(DomainResult.Failure(DomainError.Offline), result.await())
        }

    @Test fun `전송 오류를 유지하고 ACK 구독을 닫는다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>()
            val failed = DomainResult.Failure(DomainError.Unavailable())
            val sender = PhoneWatchPrepSender(WatchMessageOutbox { failed }, inbox.asInbox(), clock)
            assertEquals(failed, sender.send(prep.request, prep.snapshot))
            assertEquals(0, inbox.subscriptionCount.value)
        }

    @Test fun `취소를 실패 응답으로 숨기지 않고 수신도 취소한다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>()
            val sender = PhoneWatchPrepSender(WatchMessageOutbox { DomainResult.Success(Unit) }, inbox.asInbox(), clock)
            val job = launch { sender.send(prep.request, prep.snapshot) }
            runCurrent()
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
            assertEquals(0, inbox.subscriptionCount.value)
        }

    @Test fun `잘못된 요청은 전송하기 전에 거절한다`() =
        runTest {
            var sends = 0
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox {
                        sends++
                        DomainResult.Success(Unit)
                    },
                    MutableSharedFlow<WatchMessage>().asInbox(),
                    clock,
                )
            listOf(
                WatchScenarios.missingRunId(),
                WatchScenarios.mismatchedRunId(),
                WatchScenarios.phoneWatchPrep(),
            ).forEach {
                assertTrue(sender.send(it.request, it.snapshot) is DomainResult.Failure)
            }
            assertEquals(0, sends)
        }

    @Test fun `저장 완료 전에는 ACK가 없다`() =
        runTest {
            val store = MemoryStore()
            val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
            val receiver =
                WatchPrepReceiver(
                    object : WatchPrepStore by store {
                        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
                            ready.await()
                            return store.write(envelope)
                        }
                    },
                    clock,
                )
            val result = async { receiver.receive(envelope) }
            runCurrent()
            assertFalse(result.isCompleted)
            ready.complete(Unit)
            assertEquals(WatchPrepAck(prep.snapshot.runId), result.await().getOrNull())
        }

    @Test fun `보관 실패는 ACK가 아니고 같은 runId로 재시도할 수 있다`() =
        runTest {
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            store.failure = true
            assertTrue(receiver.receive(envelope) is DomainResult.Failure)
            store.failure = false
            assertEquals(WatchPrepAck(prep.snapshot.runId), receiver.receive(envelope).getOrNull())
            assertEquals(
                WatchPrepAck(prep.snapshot.runId),
                receiver.receive(envelope.copy(sentAt = clock.now().plusSeconds(1))).getOrNull(),
            )
            assertEquals(2, store.writes)
        }

    @Test fun `같은 runId의 다른 준비값은 덮어쓰지 않는다`() =
        runTest {
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            receiver.receive(envelope)
            val changed =
                envelope.copy(
                    request =
                        prep.request.copy(
                            start =
                                prep.request.start.copy(
                                    preparedPlanVersion =
                                        prep.request.start.preparedPlanVersion + 1,
                                ),
                        ),
                )
            assertTrue(receiver.receive(changed) is DomainResult.Failure)
            assertEquals(envelope, store.saved)
        }

    @Test fun `하루 지난 준비값은 시작 시 거절하고 날짜를 재발급하지 않는다`() =
        runTest {
            val store = MemoryStore()
            WatchPrepReceiver(store, clock).receive(envelope)
            val tomorrow = FixedClock(clock.now().plusSeconds(86_400), clock.zoneId())
            assertTrue(WatchPrepReceiver(store, tomorrow).loadForStart() is DomainResult.Failure)
            assertEquals(envelope, store.saved)
        }

    @Test fun `늦게 도착한 옛 준비값은 나중에 보낸 다른 번호의 준비값을 덮지 않는다`() =
        runTest {
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            val newer = WatchScenarios.watchPrep(WatchScenarios.OTHER_RUN_ID)
            val newerEnvelope = WatchPrepEnvelope(newer.request, newer.snapshot, clock.now())
            receiver.receive(newerEnvelope)

            val older = envelope.copy(sentAt = clock.now().minusSeconds(60))
            assertTrue(receiver.receive(older) is DomainResult.Failure)
            assertEquals(newerEnvelope, store.saved)

            // 나중에 보낸 다른 번호는 바꿔 저장한다.
            val latest = envelope.copy(sentAt = clock.now().plusSeconds(60))
            assertEquals(WatchPrepAck(prep.snapshot.runId), receiver.receive(latest).getOrNull())
            assertEquals(latest, store.saved)
        }

    @Test fun `보낸 시각 차이가 크거나 저장값이 이미 지난 날짜면 이른 시각의 준비값도 받는다`() =
        runTest {
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            val other = WatchScenarios.watchPrep(WatchScenarios.OTHER_RUN_ID)
            // 다른 휴대폰이나 시계 차이: 저장값보다 10분 이르게 찍혀 와도 덮는다.
            store.saved = WatchPrepEnvelope(other.request, other.snapshot, clock.now().plusSeconds(600))
            val skewed = envelope.copy(sentAt = clock.now())
            assertEquals(WatchPrepAck(prep.snapshot.runId), receiver.receive(skewed).getOrNull())
            assertEquals(skewed, store.saved)

            // 어제 준비값은 시작할 수 없으므로 보낸 시각이 늦어도 새 준비값을 막지 않는다.
            val yesterday = WatchScenarios.watchPrep(WatchScenarios.OTHER_RUN_ID, clock.now().minusSeconds(86_400))
            store.saved = WatchPrepEnvelope(yesterday.request, yesterday.snapshot, clock.now().plusSeconds(60))
            assertEquals(WatchPrepAck(prep.snapshot.runId), receiver.receive(envelope).getOrNull())
            assertEquals(envelope, store.saved)
        }

    private fun roundTrip(message: WatchMessage) =
        requireNotNull(WatchMessageCodec.decode(requireNotNull(WatchMessageCodec.encode(message))))

    private fun MutableSharedFlow<WatchMessage>.asInbox() =
        object : WatchMessageInbox {
            override fun messages() = this@asInbox
        }

    @Test fun `phone 계정이 바뀌면 다른 계정의 준비값만 지운다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            val other = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000416"))
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)

            assertEquals(DomainResult.Success(false), receiver.dropUnlessOwnedBy(owner))
            store.saved = envelope.copy(ownerId = owner)
            assertEquals(DomainResult.Success(false), receiver.dropUnlessOwnedBy(owner))
            assertEquals(envelope.copy(ownerId = owner), store.saved)

            assertEquals(DomainResult.Success(true), receiver.dropUnlessOwnedBy(other))
            assertNull(store.saved)

            // 로그아웃이나 주인을 모르는 이전 버전 준비값은 지운다.
            store.saved = envelope.copy(ownerId = owner)
            assertEquals(DomainResult.Success(true), receiver.dropUnlessOwnedBy(null))
            store.saved = envelope
            assertEquals(DomainResult.Success(true), receiver.dropUnlessOwnedBy(owner))
        }

    @Test fun `계정 상태 메시지는 로그인·로그아웃 모두 왕복한다`() {
        val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
        listOf(owner, null).forEach {
            val state =
                com.learnrun.core.domain.watch
                    .WatchAccountState(it)
            assertEquals(state, roundTrip(state))
        }
    }

    @Test fun `계정이 바뀌거나 워치가 다시 연결되면 지금 계정을 보낸다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            val accounts = kotlinx.coroutines.flow.MutableStateFlow<Id?>(owner)
            val connected = kotlinx.coroutines.flow.MutableStateFlow(false)
            val sent = mutableListOf<WatchMessage>()
            WatchAccountStateSender(
                outbox = {
                    sent += it
                    DomainResult.Success(Unit)
                },
                accounts = accounts,
                connected = connected,
            ).install(backgroundScope)
            runCurrent()
            // 끊겨 있으면 보내지 않는다.
            assertTrue(sent.isEmpty())

            connected.value = true
            runCurrent()
            accounts.value = null
            runCurrent()
            connected.value = false
            runCurrent()
            connected.value = true
            runCurrent()

            assertEquals(
                listOf(owner, null, null),
                sent.map { (it as com.learnrun.core.domain.watch.WatchAccountState).ownerId },
            )
        }

    @Test fun `토큰을 잠깐 못 읽어 계정이 비어 보여도 로그아웃을 보내지 않는다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            // Keystore 일시 오류로 시작할 때 토큰이 비어 있다. 다시 읽으면 남아 있으므로 로그아웃이 아니다.
            val accounts = kotlinx.coroutines.flow.MutableStateFlow<Id?>(null)
            val sent = mutableListOf<WatchMessage>()
            WatchAccountStateSender(
                outbox = {
                    sent += it
                    DomainResult.Success(Unit)
                },
                accounts = accounts,
                connected = kotlinx.coroutines.flow.MutableStateFlow(true),
                signedOut = { false },
            ).install(backgroundScope)
            runCurrent()
            assertTrue(sent.isEmpty())

            accounts.value = owner
            runCurrent()
            assertEquals(
                listOf<WatchMessage>(
                    com.learnrun.core.domain.watch
                        .WatchAccountState(owner),
                ),
                sent,
            )
        }

    @Test fun `연결된 채 계정 상태 보내기에 실패하면 간격을 두고 다시 보낸다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            var failures = 2
            val sent = mutableListOf<WatchMessage>()
            WatchAccountStateSender(
                outbox = {
                    if (failures-- > 0) {
                        DomainResult.Failure(DomainError.Offline)
                    } else {
                        sent += it
                        DomainResult.Success(Unit)
                    }
                },
                accounts = kotlinx.coroutines.flow.MutableStateFlow(owner),
                connected = kotlinx.coroutines.flow.MutableStateFlow(true),
            ).install(backgroundScope)
            runCurrent()
            assertTrue(sent.isEmpty())

            advanceTimeBy(2_001)
            assertTrue(sent.isEmpty())
            advanceTimeBy(5_001)

            assertEquals(
                listOf<WatchMessage>(
                    com.learnrun.core.domain.watch
                        .WatchAccountState(owner),
                ),
                sent,
            )
        }

    // S15P31E104-598: 휴대폰의 준비 취소. runId가 있으면 그 준비일 때만, 없으면 무엇이든 지운다.
    @Test fun `준비 취소는 보관한 준비가 없으면 false이고 runId 없이 오면 보관한 준비를 지운다`() =
        runTest {
            val store = MemoryStore()
            val receiver = WatchPrepReceiver(store, clock)
            assertEquals(DomainResult.Success(false), receiver.cancel(null))

            store.saved = envelope
            assertEquals(DomainResult.Success(true), receiver.cancel(null))
            assertNull(store.saved)
        }

    @Test fun `준비 취소는 다른 runId면 지우지 않고 같은 runId면 지운다`() =
        runTest {
            val store = MemoryStore().apply { saved = envelope }
            val receiver = WatchPrepReceiver(store, clock)

            assertEquals(DomainResult.Success(false), receiver.cancel(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000598"))))
            assertEquals(envelope, store.saved)

            assertEquals(DomainResult.Success(true), receiver.cancel(prep.snapshot.runId))
            assertNull(store.saved)
        }

    @Test fun `준비 취소 중 보관소를 읽거나 지우지 못하면 실패를 돌려준다`() =
        runTest {
            val unreadable =
                WatchPrepReceiver(
                    object : WatchPrepStore by MemoryStore() {
                        override suspend fun read(): DomainResult<WatchPrepEnvelope?> = DomainResult.Failure(DomainError.Unavailable())
                    },
                    clock,
                )
            assertTrue(unreadable.cancel(null) is DomainResult.Failure)

            val stuck = MemoryStore().apply { saved = envelope }
            val uncleared =
                WatchPrepReceiver(
                    object : WatchPrepStore by stuck {
                        override suspend fun clear(): DomainResult<Unit> = DomainResult.Failure(DomainError.Unavailable())
                    },
                    clock,
                )
            assertTrue(uncleared.cancel(null) is DomainResult.Failure)
            assertEquals(envelope, stuck.saved)
        }

    private class MemoryStore : WatchPrepStore {
        var saved: WatchPrepEnvelope? = null
        var failure = false
        var writes = 0

        override suspend fun read() = DomainResult.Success(saved)

        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
            if (failure) return DomainResult.Failure(DomainError.Unavailable())
            writes++
            saved = envelope
            return DomainResult.Success(Unit)
        }

        override suspend fun clear(): DomainResult<Unit> {
            saved = null
            return DomainResult.Success(Unit)
        }
    }
}
