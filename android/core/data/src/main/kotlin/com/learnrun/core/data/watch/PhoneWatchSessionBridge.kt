package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.core.domain.watch.WatchClock
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchCommandSequencer
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPaceCue
import com.learnrun.core.domain.watch.WatchPaceCues
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchStartDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Year
import java.util.logging.Logger

/** phone이 워치에 메시지를 보내는 통로. 실제 구현은 Data Layer 송신이고, 테스트는 대역을 쓴다. */
fun interface WatchMessageOutbox {
    suspend fun send(message: WatchMessage): DomainResult<Unit>
}

/**
 * PHONE_WATCH 달리기의 006 수명주기와 워치 명령을 잇는다(013 T018, contracts/watch-live.md 2·3절).
 *
 * - [confirm]: 006이 기록을 만들기 전에 runId를 발급하고 시각 보정과 시작 명령을 보내 [timeout] 안에 확인을 기다린다.
 *   확인되면 같은 runId로 실시간 수신을 연다. 확인이 없으면 늦게 시작한 워치를 멈추도록 종료 명령을 보내고,
 *   방식만 PHONE(위치는 프로필 기본값, 없으면 주머니)으로 바꾼 요청을 돌려준다(FR-012).
 * - [start]: 확인한 run의 일시정지·재개·종료를 워치에 보낸다. 페이스 음성 안내가 재생되면 같은 때 진동 신호([WatchPaceCue])를 보낸다.
 *   종료하면 실시간 수신을 닫는다. 연결이 끊겨도 006 세션은 이어지고, 워치는 측정을 계속해 다시 연결되면 재전송한다(US3·US5).
 *   끊김 안내는 006이 워치 값이 끊긴 시간으로 한 번 띄운다(`RunSessionSnapshot.watchDisconnected`).
 * - [abort]: 확인 뒤 기록을 만들지 못했거나 [confirm]이 취소됐을 때, 또는 이전 실행에서 남은 run을 닫을 때 워치를 멈춘다.
 * - [reattach]: 앱을 다시 띄워 이어 달리는 run에 시각 보정을 새로 하고 수신을 연다. 보정에 실패해도 종료 명령은 보낸다.
 * - 시각 보정값을 정해 수신을 열 때마다 [onClockSynced]로 알린다. 늦게 온 재전송 샘플의 시각 변환에 쓴다(US3).
 * - 이전 실행의 run에 보내는 명령은 단조 시각(ms)보다 큰 번호를 쓴다. 이 실행의 번호가 다시 1부터 시작하면 워치가 거절해서다.
 */
class PhoneWatchSessionBridge(
    private val outbox: WatchMessageOutbox,
    private val inbox: WatchMessageInbox,
    private val live: WatchLiveDataSource,
    private val profiles: ProfileRepository,
    private val ids: IdGenerator,
    private val elapsedRealtimeNanos: () -> Long,
    private val timeout: Duration = WatchMeasurementStarter.START_TIMEOUT,
    private val onClockSynced: (RunId, WatchClockSync) -> Unit = { _, _ -> },
    private val clock: Clock = SystemClock,
) : WatchMeasurementStarter {
    private val sequencer = WatchCommandSequencer()
    private var sessionReader: RunSessionReader? = null

    @Volatile
    private var displayClock: Pair<RunId, WatchClockSync>? = null

    private val measuring = MutableStateFlow<RunId?>(null)

    /** 지금 워치와 함께 측정 중인 run. 없으면 null이다. US5 [WatchAvailabilityObserver]가 측정 중에만 연결 상태를 폴링한다. */
    val activeRun: StateFlow<RunId?> = measuring.asStateFlow()

    private var watchRun: RunId?
        get() = measuring.value
        set(value) {
            measuring.value = value
        }

    // 일시정지를 워치에 보냈을 때만 재개를 보낸다.
    @Volatile
    private var watchPaused = false

    override suspend fun confirm(request: RunStartRequest): WatchStartDecision {
        val runId = request.start.runId ?: ids.newId()
        val withId = request.copy(start = request.start.copy(runId = runId))
        val clock =
            try {
                withTimeoutOrNull(timeout.toMillis()) { handshake(runId) }
            } catch (e: CancellationException) {
                // 시작 화면을 떠나 확인이 취소돼도 워치가 측정을 시작했을 수 있다.
                withContext(NonCancellable) { abort(runId) }
                throw e
            }
        if (clock != null) {
            displayClock = runId to clock
            live.open(runId, clock)
            onClockSynced(runId, clock)
            watchRun = runId
            watchPaused = false
            return WatchStartDecision(withId, fellBack = false)
        }
        // 확인은 못 받았지만 워치가 늦게 측정을 시작했을 수 있다. 시작한 적 없으면 워치가 거절한다.
        outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.FINISH))
        val position = profiles.observe().first().defaultPhonePosition ?: PhonePosition.POCKET
        val phone = withId.start.copy(mode = RunMode.PHONE, phonePosition = position)
        return WatchStartDecision(withId.copy(start = phone), fellBack = true)
    }

    override suspend fun abort(runId: RunId) {
        if (watchRun != runId) sequencer.raiseTo(runId, elapsedMillis())
        outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.FINISH))
        live.close(runId)
        if (watchRun == runId) {
            displayClock = null
            watchRun = null
            watchPaused = false
        }
    }

    override suspend fun reattach(runId: RunId) {
        displayClock = null
        sequencer.raiseTo(runId, elapsedMillis())
        watchRun = runId
        watchPaused = false
        // 워치가 아직 측정 중이면 시작 명령 없이 수신만 다시 연다. 보정하지 못하면 샘플은 받지 않고 종료 명령만 보낸다.
        val clock = withTimeoutOrNull(timeout.toMillis()) { syncClock() }
        if (clock != null && watchRun == runId) {
            displayClock = runId to clock
            live.open(runId, clock)
            onClockSynced(runId, clock)
        }
        // 다시 붙는 동안 종료 의도가 이미 나왔어도 측정을 다시 이어 가지 않는다.
        val snapshot = sessionReader?.snapshot?.value
        if (watchRun == runId && snapshot?.runId == runId && snapshot.state == RunSessionState.FINISHING) {
            outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.FINISH))
        }
    }

    /** app 시작 때 한 번 부른다. 006 이벤트를 보고 확인한 run의 명령을 워치에 보낸다. */
    fun start(
        reader: RunSessionReader,
        scope: CoroutineScope,
    ) {
        sessionReader = reader
        PhoneWatchDisplayPublisher(outbox, elapsedRealtimeNanos) { runId ->
            displayClock?.takeIf { it.first == runId }?.second
        }.start(reader, activeRun, scope)
        reader.events
            .onEach { event ->
                val runId = watchRun ?: return@onEach
                when (event) {
                    is RunEvent.Paused -> {
                        watchPaused = true
                        outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.PAUSE))
                    }

                    RunEvent.Resumed -> {
                        if (watchPaused) {
                            watchPaused = false
                            outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.RESUME))
                        }
                    }

                    is RunEvent.Finishing -> {
                        displayClock = null
                        // 저장 성공과 무관하게 획득부터 멈춘다. 수신·재전송 버퍼는 확정까지 유지하고 ACK는 저장소가 맡는다.
                        outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.FINISH))
                    }

                    is RunEvent.PaceCueSpoken -> {
                        watchPaceCue(event.phraseKey, runId, reader.snapshot.value)?.let { outbox.sendQuietly(it) }
                    }

                    is RunEvent.Finished -> {
                        if (event.runId == runId) {
                            displayClock = null
                            outbox.sendQuietly(sequencer.next(runId, WatchRunCommandType.FINISH))
                            live.close(runId)
                            watchRun = null
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }.launchIn(scope)
    }

    // 시각 보정을 먼저 하고 시작 명령의 확인을 기다린다. 응답을 놓치지 않게 보내기 전에 구독한다.
    private suspend fun handshake(runId: RunId): WatchClockSync? =
        try {
            coroutineScope {
                val sync = syncClock() ?: return@coroutineScope null
                val start =
                    sequencer.next(runId, WatchRunCommandType.START_MEASUREMENT).copy(
                        maxHeartRateBpm = maxHeartRateForDisplay(),
                    )
                val registered = CompletableDeferred<Unit>()
                val ack =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        inbox
                            .messages { registered.complete(Unit) }
                            .filterIsInstance<WatchCommandAck>()
                            .first { it.runId == runId && it.commandSeq == start.commandSeq }
                    }
                registered.await()
                if (outbox.send(start) is DomainResult.Failure) return@coroutineScope null.also { ack.cancel() }
                sync.takeIf { ack.await().result != WatchCommandResult.REJECTED }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 수신 Flow가 끝나거나 실패하면(연결 끊김) 확인하지 못한 것으로 본다.
            null
        }

    /** 표시 기준을 읽지 못해도 정상 워치의 측정을 막지 않는다. 사용자 취소는 계속 전파한다. */
    private suspend fun maxHeartRateForDisplay(): Int? =
        try {
            val profile = profiles.observe().first()
            val year = Year.from(clock.now().atZone(clock.zoneId())).value
            HeartRatePolicy.maxHeartRate(profile.birthYear, year).maxHeartRate.takeIf { it > 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            logger.warning("워치 표시용 최대 심박 계산 실패: ${error.javaClass.simpleName}")
            null
        }

    private suspend fun syncClock(): WatchClockSync? =
        try {
            coroutineScope {
                val registered = CompletableDeferred<Unit>()
                val sentAt = CompletableDeferred<Long>()
                val pong =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        inbox
                            .messages {
                                registered.complete(
                                    Unit,
                                )
                            }.filterIsInstance<WatchClockPong>()
                            .first { it.phoneSentNanos == sentAt.await() }
                    }
                registered.await()
                // OS 리스너 등록 지연은 통신 왕복 시간에 포함하지 않는다.
                val pingAt = elapsedRealtimeNanos()
                sentAt.complete(pingAt)
                if (outbox.send(WatchClockPing(pingAt)) is DomainResult.Failure) return@coroutineScope null.also { pong.cancel() }
                val answer = pong.await()
                WatchClock.sync(pingAt, answer.watchReceivedNanos, answer.watchSentNanos, elapsedRealtimeNanos())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private fun elapsedMillis(): Long = elapsedRealtimeNanos() / NANOS_PER_MILLI

    private suspend fun WatchMessageOutbox.sendQuietly(message: WatchMessage) {
        try {
            send(message)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Unit
        }
    }

    private companion object {
        val logger: Logger = Logger.getLogger(PhoneWatchSessionBridge::class.java.name)
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/**
 * 휴대폰이 재생한 페이스 음성 안내([phraseKey])를 워치 진동 신호로 바꾼다(S15P31E104-622).
 * 워치와 함께 측정 중인 휴대폰+워치 run([watchRun])이고 워치 값이 끊기지 않았을 때만 보낸다.
 * 빠름·느림·범위 안 외의 안내는 보내지 않는다([WatchPaceCues]). 반복 제한은 음성 판정을 그대로 따른다.
 */
internal fun watchPaceCue(
    phraseKey: String,
    watchRun: RunId?,
    snapshot: RunSessionSnapshot?,
): WatchPaceCue? {
    val kind = WatchPaceCues.fromPhrase(phraseKey) ?: return null
    if (watchRun == null || snapshot == null || snapshot.runId != watchRun) return null
    if (snapshot.mode != RunMode.PHONE_WATCH || snapshot.watchDisconnected) return null
    return WatchPaceCue(watchRun, kind)
}
