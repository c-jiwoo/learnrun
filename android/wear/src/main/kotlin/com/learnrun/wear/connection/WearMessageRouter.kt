package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchAccountState
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchPrepCancel
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchRunRecordAck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.logging.Logger

/** 워치가 phone에 메시지를 보내는 통로. 실제 구현은 Data Layer 송신이다. */
fun interface WearPhoneOutbox {
    suspend fun send(message: WatchMessage)
}

/** 운동 측정 세션 조작. 실제 구현은 [com.learnrun.wear.sensor.WearExerciseSensor]다. */
interface WearMeasurement {
    suspend fun start()

    /** 최대 심박 기준은 표시용이며 측정 시작 조건에는 영향을 주지 않는다. */
    suspend fun start(maxHeartRateBpm: Int?) = start()

    suspend fun pause()

    suspend fun resume()

    suspend fun end()
}

/**
 * phone에서 온 명령과 시각 보정 요청을 처리한다(013 T016, contracts/watch-live.md 2·3절).
 *
 * - 명령은 [WatchCommandApplier]로 적용하고 APPLIED일 때만 센서를 조작한다. DUPLICATE·REJECTED는 센서를 건드리지 않는다.
 * - 처리 결과는 commandSeq별 ACK로 바로 답한다. 같은 명령이 다시 와도 같은 seq로 DUPLICATE를 답한다.
 * - 센서 시작이 실패하면 시작을 되돌리고 REJECTED로 답한다. phone은 확인을 못 받아 10초 뒤 PHONE으로 바꾼다.
 * - 시각 보정 요청에는 받은 시각을 남겨 바로 답한다.
 * - phone의 packet 누적 ACK는 [onPacketAck]으로 넘겨 재전송 버퍼를 비운다(US3). 기록 저장 ACK는 [onRecordAck]으로 넘긴다(US6).
 * - 계정 삭제 요청은 [onDeleteAccount]에 넘기고 돌려준 ACK만 답한다(T047). 연결되지 않았거나 지우지 못하면 답하지 않는다.
 * - phone 계정 상태는 [onAccountState]에 넘긴다. 답하지 않는다(S15P31E104-415).
 * - 메시지는 한 번에 하나씩 처리한다. 앞 명령의 센서 조작이 끝난 뒤 다음 명령을 적용한다.
 * - 답을 보내지 못해도(phone 연결 끊김) 명령은 적용한 채 다음 메시지로 넘어간다. 시작 확인을 못 받은 phone은
 *   10초 뒤 휴대폰만으로 바꾸고 종료 명령을 보낸다. 다른 명령의 재전송은 연결 끊김 처리(US5)에서 붙인다.
 */
class WearMessageRouter(
    private val applier: WatchCommandApplier,
    private val measurement: WearMeasurement,
    private val outbox: WearPhoneOutbox,
    private val clockSync: WearClockSync,
    private val elapsedRealtimeNanos: () -> Long,
    private val onPacketAck: (WatchPacketAck) -> Unit = {},
    private val prepReceiver: WatchPrepReceiver? = null,
    private val onRecordAck: suspend (WatchRunRecordAck) -> Unit = {},
    private val onDeleteAccount: suspend (DeleteAccountData) -> AccountDeletionAck? = { null },
    private val canReceivePrep: () -> Boolean = { true },
    private val onPrepStored: () -> Unit = {},
    private val onStartAckDelivered: (Boolean) -> Unit = {},
    private val onAccountState: suspend (WatchAccountState) -> Unit = {},
    // 휴대폰이 워치 연결을 끊어 "워치만" 준비를 거둔다(S15P31E104-598).
    private val onPrepCancel: suspend (WatchPrepCancel) -> Unit = {},
) {
    // 시작이 끝나기 전에 일시정지가 오는 식으로 명령이 겹치지 않게 적용과 센서 조작을 한 번에 하나씩 한다.
    private val mutex = Mutex()

    suspend fun onMessage(message: WatchMessage) {
        val receivedAt = elapsedRealtimeNanos()
        mutex.withLock {
            when (message) {
                is WatchPrepEnvelope -> {
                    check(canReceivePrep()) { "측정 중에는 새 워치 준비를 받지 않는다" }
                    val result = checkNotNull(prepReceiver) { "워치 준비 저장소가 연결되지 않았다" }.receive(message)
                    when (result) {
                        is DomainResult.Success -> {
                            onPrepStored()
                            reply(result.value)
                        }

                        is DomainResult.Failure -> {
                            error("워치 준비 보관 실패: ${result.error}")
                        }
                    }
                }

                is WatchRunCommand -> {
                    logger.info("워치 명령 수신 type=${message.type} seq=${message.commandSeq}")
                    val ack = handle(message)
                    logger.info("워치 명령 처리 type=${message.type} result=${ack.result}")
                    val delivered = reply(ack)
                    if (message.type == WatchRunCommandType.START_MEASUREMENT && ack.result != WatchCommandResult.REJECTED) {
                        onStartAckDelivered(delivered)
                    }
                }

                is WatchClockPing -> {
                    reply(clockSync.respond(message, receivedAt))
                }

                is WatchPacketAck -> {
                    onPacketAck(message)
                }

                is DeleteAccountData -> {
                    onDeleteAccount(message)?.let { reply(it) }
                }

                is WatchRunRecordAck -> {
                    onRecordAck(message)
                }

                is WatchAccountState -> {
                    onAccountState(message)
                }

                is WatchPrepCancel -> {
                    onPrepCancel(message)
                }

                else -> {
                    Unit
                }
            }
        }
    }

    private suspend fun handle(command: WatchRunCommand) =
        applier.apply(command).let { ack ->
            if (ack.result != WatchCommandResult.APPLIED) return@let ack
            try {
                measurement.run(command)
                ack
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                logger.warning("워치 명령 처리 실패 type=${command.type} cause=${error.javaClass.simpleName}")
                // 시작 실패는 되돌린다. 일시정지·재개·종료 실패는 phone 기록을 바꾸지 않으므로 적용한 것으로 답한다.
                if (command.type != WatchRunCommandType.START_MEASUREMENT) return@let ack
                applier.abortStart(command)
                ack.copy(result = WatchCommandResult.REJECTED)
            }
        }

    private suspend fun reply(message: WatchMessage): Boolean =
        try {
            outbox.send(message)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            logger.warning("워치 응답 전송 실패 type=${message.javaClass.simpleName} cause=${error.javaClass.simpleName}")
            false
        }

    private companion object {
        val logger: Logger = Logger.getLogger(WearMessageRouter::class.java.name)
    }

    private suspend fun WearMeasurement.run(command: WatchRunCommand) =
        when (command.type) {
            WatchRunCommandType.START_MEASUREMENT -> start(command.maxHeartRateBpm)
            WatchRunCommandType.PAUSE -> pause()
            WatchRunCommandType.RESUME -> resume()
            WatchRunCommandType.FINISH -> end()
        }
}
