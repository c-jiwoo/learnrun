package com.learnrun.core.fixtures.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRunCommand
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * phone↔watch Data Layer 대역. 연결·해제, 메시지 유실, ACK 응답을 테스트에서 직접 정한다.
 *
 * - 끊긴 동안 보내면 [DomainError.Offline]이고 아무 데도 남지 않는다. 재전송은 보내는 쪽 책임이다.
 * - [dropNextToWatch]로 정한 수만큼은 보낸 쪽에 성공을 돌려주지만 워치에 닿지 않는다(ACK timeout 재현).
 * - [autoAck]가 켜져 있으면 워치가 준비값·run 명령·계정 삭제마다 ACK를 phone에 보낸다.
 *   이미 적용한 `(runId, commandSeq)` 명령은 DUPLICATE로 응답한다.
 * - 워치 쪽 검증은 흉내 내지 않는다. protocol version이 맞지 않거나 계약을 어긴 메시지도 받은 그대로 ACK한다.
 *   검증 실패를 REJECTED로 응답하는 동작은 US2 수신 adapter 테스트에서 필요할 때 더한다.
 */
class FakeWatchDataLayer(
    connected: Boolean = true,
) {
    private val connectedState = MutableStateFlow(connected)
    private val watchInbox = mutableListOf<WatchMessage>()
    private val phoneInbox = mutableListOf<WatchMessage>()
    private val phoneFlow = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 256)
    private val appliedCommands = mutableSetOf<Pair<RunId, Long>>()
    private var dropToWatch = 0

    var autoAck = true

    val connected: StateFlow<Boolean> = connectedState.asStateFlow()

    val receivedByWatch: List<WatchMessage> get() = watchInbox.toList()

    val receivedByPhone: List<WatchMessage> get() = phoneInbox.toList()

    /** phone이 받은 메시지 Flow. 구독한 뒤 도착한 것만 받는다. 지난 메시지는 [receivedByPhone]으로 본다. */
    fun phoneMessages(): Flow<WatchMessage> = phoneFlow.asSharedFlow()

    fun connect() {
        connectedState.value = true
    }

    fun disconnect() {
        connectedState.value = false
    }

    fun dropNextToWatch(count: Int) {
        dropToWatch += count
    }

    fun sendToWatch(message: WatchMessage): DomainResult<Unit> {
        if (!connectedState.value) return DomainResult.Failure(DomainError.Offline)
        if (dropToWatch > 0) {
            dropToWatch--
            return DomainResult.Success(Unit)
        }
        watchInbox += message
        val ack = ackFor(message)
        if (autoAck && ack != null) deliverToPhone(ack)
        return DomainResult.Success(Unit)
    }

    fun sendToPhone(message: WatchMessage): DomainResult<Unit> {
        if (!connectedState.value) return DomainResult.Failure(DomainError.Offline)
        deliverToPhone(message)
        return DomainResult.Success(Unit)
    }

    private fun deliverToPhone(message: WatchMessage) {
        phoneInbox += message
        phoneFlow.tryEmit(message)
    }

    private fun ackFor(message: WatchMessage): WatchMessage? =
        when (message) {
            is WatchPrepEnvelope -> WatchPrepAck(message.snapshot.runId)
            is WatchRunCommand -> commandAck(message)
            is DeleteAccountData -> AccountDeletionAck(message.deletionRequestId)
            else -> null
        }

    private fun commandAck(command: WatchRunCommand): WatchCommandAck {
        val applied = appliedCommands.add(command.runId to command.commandSeq)
        val result = if (applied) WatchCommandResult.APPLIED else WatchCommandResult.DUPLICATE
        return WatchCommandAck(command.runId, command.commandSeq, result)
    }
}
