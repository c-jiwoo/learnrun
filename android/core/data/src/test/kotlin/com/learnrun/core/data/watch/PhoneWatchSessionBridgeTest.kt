package com.learnrun.core.data.watch

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class PhoneWatchSessionBridgeTest {
    private val clock = FixedClock(Instant.parse("2026-10-23T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val ids = SeededIdGenerator(218)
    private val profiles = InMemoryProfileRepository(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000218")), clock, ids)
    private val watch = FakeWatch()
    private val live = WatchLiveDataSource(watch)

    private val synced = mutableListOf<RunId>()

    private fun TestScope.bridge(profileRepository: ProfileRepository = profiles) =
        PhoneWatchSessionBridge(
            watch,
            watch,
            live,
            profileRepository,
            ids,
            elapsedRealtimeNanos = { currentTime * 1_000_000 },
            onClockSynced = { runId, _ -> synced += runId },
            clock = clock,
        )

    private fun request(): RunStartRequest =
        RunStartRequest(
            TrackingStarts.maintenance25Min(startedAt = clock.now(), mode = RunMode.PHONE_WATCH).copy(runId = null, phonePosition = null),
        )

    private val sentCommands get() = watch.sent.filterIsInstance<WatchRunCommand>().map { it.type }

    @Test
    fun `프로필 조회 오류는 최대값만 비우고 워치 측정을 시작한다`() =
        runTest {
            val unavailable =
                object : ProfileRepository by profiles {
                    override fun observe(): Flow<UserProfile> = flow { error("profile unavailable") }
                }
            val decision = bridge(unavailable).confirm(request())
            assertFalse(decision.fellBack)
            assertEquals(RunMode.PHONE_WATCH, decision.request.start.mode)
            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT), sentCommands)
            val start = watch.sent.filterIsInstance<WatchRunCommand>().single()
            assertNull(start.maxHeartRateBpm)
        }

    @Test
    fun `빈 프로필 Flow도 최대값 없이 워치 측정을 시작한다`() =
        runTest {
            val empty =
                object : ProfileRepository by profiles {
                    override fun observe(): Flow<UserProfile> = emptyFlow()
                }
            assertFalse(bridge(empty).confirm(request()).fellBack)
            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT), sentCommands)
            val start = watch.sent.filterIsInstance<WatchRunCommand>().single()
            assertNull(start.maxHeartRateBpm)
        }

    @Test
    fun `표시 기준 조회 취소는 삼키지 않고 시작 명령을 보내지 않는다`() =
        runTest {
            val cancelled =
                object : ProfileRepository by profiles {
                    override fun observe(): Flow<UserProfile> = flow { throw CancellationException("profile cancelled") }
                }
            val starting = async { bridge(cancelled).confirm(request()) }
            var cancellation: CancellationException? = null
            try {
                starting.await()
            } catch (error: CancellationException) {
                cancellation = error
            }
            assertEquals("profile cancelled", cancellation?.message)
            assertTrue(starting.isCancelled)
            assertFalse(WatchRunCommandType.START_MEASUREMENT in sentCommands)
        }

    @Test
    fun `시작 명령은 프로필 생년으로 계산한 최대 심박만 전송한다`() =
        runTest {
            profiles.patch(ProfilePatch(birthYear = Patch.Set(1986)))
            assertFalse(bridge().confirm(request()).fellBack)
            val start = watch.sent.filterIsInstance<WatchRunCommand>().single()
            assertEquals(180, start.maxHeartRateBpm)
        }

    @Test
    fun `생년이 없으면 기존 기본 최대 심박 190을 전송한다`() =
        runTest {
            profiles.patch(ProfilePatch(birthYear = Patch.Set(null)))
            assertFalse(bridge().confirm(request()).fellBack)
            assertEquals(
                190,
                watch.sent
                    .filterIsInstance<WatchRunCommand>()
                    .single()
                    .maxHeartRateBpm,
            )
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `시각 보정과 측정 시작은 각각 수신 등록이 끝난 뒤 전송한다`() =
        runTest {
            val clockRegistered = CompletableDeferred<Unit>()
            val startRegistered = CompletableDeferred<Unit>()
            val registrations = ArrayDeque(listOf(clockRegistered, startRegistered))
            val delayedInbox =
                object : WatchMessageInbox {
                    override fun messages(): Flow<WatchMessage> = watch.messages()

                    override fun messages(onRegistered: () -> Unit): Flow<WatchMessage> =
                        flow {
                            registrations.removeFirst().await()
                            onRegistered()
                            emitAll(watch.messages())
                        }
                }
            val bridge = PhoneWatchSessionBridge(watch, delayedInbox, live, profiles, ids, { currentTime * 1_000_000 })
            val decision = async { bridge.confirm(request()) }

            runCurrent()
            assertTrue(watch.sent.isEmpty())
            advanceTimeBy(2_000)
            clockRegistered.complete(Unit)
            runCurrent()
            assertEquals(1, watch.sent.size)
            assertTrue(watch.sent.single() is WatchClockPing)
            assertEquals(2_000_000_000L, (watch.sent.single() as WatchClockPing).phoneSentNanos)
            startRegistered.complete(Unit)

            assertFalse(decision.await().fellBack)
            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT), sentCommands)
        }

    @Test
    fun `워치가 확인하면 runId를 발급해 그대로 시작하고 실시간 수신을 연다`() =
        runTest {
            val decision = bridge().confirm(request())

            assertFalse(decision.fellBack)
            assertEquals(RunMode.PHONE_WATCH, decision.request.start.mode)
            val runId = requireNotNull(decision.request.start.runId)
            assertTrue(watch.sent.first() is WatchClockPing)
            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT), sentCommands)
            assertEquals(listOf(runId), synced)
            live.samples(runId).test {
                watch.deliver(WatchLivePacket(runId, 0, 5_000_000_000L, 170.0, 140, trusted = true))
                assertEquals(140, awaitItem().heartRateBpm)
            }
        }

    @Test
    fun `005가 넣은 runId는 바꾸지 않는다`() =
        runTest {
            val given = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000318"))
            val requested = request().let { it.copy(start = it.start.copy(runId = given)) }

            assertEquals(
                given,
                bridge()
                    .confirm(requested)
                    .request.start.runId,
            )
        }

    @Test
    fun `10초 동안 확인이 없으면 프로필 위치로 휴대폰만 시작하고 워치에 종료를 보낸다`() =
        runTest {
            profiles.patch(ProfilePatch(defaultPhonePosition = Patch.Set(PhonePosition.ARMBAND)))
            watch.silent = true

            val decision = bridge().confirm(request())

            assertTrue(decision.fellBack)
            assertEquals(10_000L, currentTime)
            assertEquals(RunMode.PHONE, decision.request.start.mode)
            assertEquals(PhonePosition.ARMBAND, decision.request.start.phonePosition)
            assertEquals(WatchRunCommandType.FINISH, sentCommands.last())
            assertTrue(synced.isEmpty())
        }

    @Test
    fun `프로필 기본 위치가 없으면 주머니로 시작한다`() =
        runTest {
            watch.silent = true

            assertEquals(
                PhonePosition.POCKET,
                bridge()
                    .confirm(request())
                    .request.start.phonePosition,
            )
        }

    @Test
    fun `워치가 시작을 거절하면 기다리지 않고 휴대폰만으로 시작한다`() =
        runTest {
            watch.rejectStart = true

            val decision = bridge().confirm(request())

            assertTrue(decision.fellBack)
            assertTrue(currentTime < 10_000L)
        }

    @Test
    fun `보내기가 실패하면 휴대폰만으로 시작한다`() =
        runTest {
            watch.offline = true

            assertTrue(bridge().confirm(request()).fellBack)
        }

    @Test
    fun `전환한 run은 늦게 온 워치 샘플을 받지 않는다`() =
        runTest {
            watch.silent = true
            val runId =
                requireNotNull(
                    bridge()
                        .confirm(request())
                        .request.start.runId,
                )

            live.samples(runId).test {
                watch.deliver(WatchLivePacket(runId, 0, 5_000_000_000L, 170.0, 140, trusted = true))
                expectNoEvents()
            }
        }

    @Test
    fun `저장이 실패해 Finished가 없어도 종료 의도로 워치를 멈추고 받은 샘플은 유지한다`() =
        runTest {
            val reader = FakeReader()
            val bridge = bridge()
            bridge.start(reader, backgroundScope)
            val runId =
                requireNotNull(
                    bridge
                        .confirm(request())
                        .request.start.runId,
                )

            reader.emit(RunEvent.Finishing(FinishReason.USER))
            runCurrent()

            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT, WatchRunCommandType.FINISH), sentCommands)
            assertEquals(runId, bridge.activeRun.value)
            live.samples(runId).test {
                watch.deliver(WatchLivePacket(runId, 0, 5_000_000_000L, 170.0, 150, trusted = true))
                assertEquals(150, awaitItem().heartRateBpm)
                // 저장 재시도는 같은 종료 의도를 다시 보내도 수신 버퍼를 닫지 않는다.
                reader.emit(RunEvent.Finishing(FinishReason.USER))
                runCurrent()
                reader.emit(RunEvent.Finished(runId))
                awaitComplete()
            }
            val count = sentCommands.size
            reader.emit(RunEvent.Finished(runId))
            runCurrent()
            assertEquals(count, sentCommands.size)
            assertEquals(null, bridge.activeRun.value)
        }

    @Test
    fun `사용자 일시정지·재개·종료만 워치에 보내고 종료하면 수신을 닫는다`() =
        runTest {
            val reader = FakeReader()
            val bridge = bridge()
            bridge.start(reader, backgroundScope)
            val runId =
                requireNotNull(
                    bridge
                        .confirm(request())
                        .request.start.runId,
                )

            reader.emit(RunEvent.Paused(PauseKind.AUTO))
            reader.emit(RunEvent.Resumed)
            reader.emit(RunEvent.Paused(PauseKind.MANUAL))
            reader.emit(RunEvent.Resumed)
            reader.emit(RunEvent.Finished(runId))
            runCurrent()

            assertEquals(
                listOf(
                    WatchRunCommandType.START_MEASUREMENT,
                    WatchRunCommandType.PAUSE,
                    WatchRunCommandType.RESUME,
                    WatchRunCommandType.FINISH,
                ),
                sentCommands,
            )
            assertEquals(listOf(1L, 2L, 3L, 4L), watch.sent.filterIsInstance<WatchRunCommand>().map { it.commandSeq })
            live.samples(runId).test { awaitComplete() }
        }

    @Test
    fun `확인하지 않은 run의 이벤트는 워치에 보내지 않는다`() =
        runTest {
            val reader = FakeReader()
            bridge().start(reader, backgroundScope)

            reader.emit(RunEvent.Paused(PauseKind.MANUAL))
            runCurrent()

            assertTrue(watch.sent.isEmpty())
        }

    @Test
    fun `확인 뒤 기록을 만들지 못해 abort하면 워치에 종료를 보내고 수신을 닫는다`() =
        runTest {
            val bridge = bridge()
            val runId =
                requireNotNull(
                    bridge
                        .confirm(request())
                        .request.start.runId,
                )

            bridge.abort(runId)

            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT, WatchRunCommandType.FINISH), sentCommands)
            live.samples(runId).test { awaitComplete() }
        }

    @Test
    fun `확인이 취소되면 워치에 종료를 보낸다`() =
        runTest {
            watch.silent = true
            val bridge = bridge()
            val confirming = launch { bridge.confirm(request()) }
            advanceTimeBy(3_000)

            confirming.cancelAndJoin()

            assertEquals(listOf(WatchRunCommandType.FINISH), sentCommands)
        }

    @Test
    fun `앱을 다시 띄워 이어 달리면 시각 보정 뒤 수신을 열고 종료를 보낸다`() =
        runTest {
            val reader = FakeReader()
            val bridge = bridge()
            bridge.start(reader, backgroundScope)
            val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000418"))
            advanceTimeBy(60_000)

            bridge.reattach(runId)
            live.samples(runId).test {
                watch.deliver(WatchLivePacket(runId, 0, 70_000_000_000L, 170.0, 150, trusted = true))
                assertEquals(150, awaitItem().heartRateBpm)
            }
            reader.emit(RunEvent.Finished(runId))
            runCurrent()

            assertTrue(watch.sent.any { it is WatchClockPing })
            assertEquals(listOf(runId), synced)
            val finish = watch.sent.filterIsInstance<WatchRunCommand>().single()
            assertEquals(WatchRunCommandType.FINISH, finish.type)
            // 이 실행의 번호는 1부터지만 워치가 이전 실행에서 받은 번호보다 커야 한다.
            assertTrue(finish.commandSeq > 60_000)
        }

    @Test
    fun `다시 붙을 때 워치가 답하지 않아도 종료는 보낸다`() =
        runTest {
            watch.silent = true
            val reader = FakeReader()
            val bridge = bridge()
            bridge.start(reader, backgroundScope)
            val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000518"))

            bridge.reattach(runId)
            reader.emit(RunEvent.Finished(runId))
            runCurrent()

            assertEquals(listOf(WatchRunCommandType.FINISH), sentCommands)
        }

    /** phone 송신과 수신을 함께 흉내 내는 워치. 시각 보정에 답하고 명령은 실제 적용 규칙으로 ACK한다. */
    private class FakeWatch :
        WatchMessageOutbox,
        WatchMessageInbox {
        val sent = mutableListOf<WatchMessage>()
        var silent = false
        var rejectStart = false
        var offline = false
        private val applier = WatchCommandApplier()
        private val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 16)

        fun deliver(message: WatchMessage) {
            inbox.tryEmit(message)
        }

        override fun messages(): Flow<WatchMessage> = inbox

        override suspend fun send(message: WatchMessage): DomainResult<Unit> {
            if (offline) return DomainResult.Failure(DomainError.Offline)
            sent += message
            if (silent) return DomainResult.Success(Unit)
            when (message) {
                is WatchClockPing -> {
                    deliver(WatchClockPong(message.phoneSentNanos, message.phoneSentNanos + 3, message.phoneSentNanos + 4))
                }

                is WatchRunCommand -> {
                    val command = if (rejectStart) message.copy(protocolVersion = "9.0") else message
                    deliver(applier.apply(command).copy(runId = message.runId, commandSeq = message.commandSeq))
                }

                else -> {
                    Unit
                }
            }
            return DomainResult.Success(Unit)
        }
    }

    private class FakeReader : RunSessionReader {
        private val eventFlow = MutableSharedFlow<RunEvent>(extraBufferCapacity = 16)
        override val snapshot: StateFlow<RunSessionSnapshot?> = MutableStateFlow(null)
        override val events: SharedFlow<RunEvent> = eventFlow
        override val samples: SharedFlow<RunSample> = MutableSharedFlow()

        fun emit(event: RunEvent) {
            eventFlow.tryEmit(event)
        }
    }
}
