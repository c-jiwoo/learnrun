package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchPrepSender
import com.learnrun.core.domain.watch.WatchProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** 전송 완료가 아니라 워치의 영구 보관 ACK까지 확인한다. 실패·취소 후 재시도할 runId는 호출자가 유지한다. */
class PhoneWatchPrepSender(
    private val outbox: WatchMessageOutbox,
    private val inbox: WatchMessageInbox,
    private val clock: Clock,
    // 준비 전달의 초기 대기값이다. 실제 기기 지연을 보고 조정할 수 있게 주입한다(측정 시작 10초와는 별개).
    private val timeout: Duration = Duration.ofSeconds(10),
    private val accountId: (() -> com.learnrun.core.domain.model.Id?)? = null,
) : WatchPrepSender {
    private val mutex = Mutex()

    init {
        require(!timeout.isNegative && !timeout.isZero)
    }

    override suspend fun send(
        request: RunStartRequest,
        snapshot: RunStartSnapshot,
    ): DomainResult<Unit> =
        mutex.withLock {
            val owner = accountId?.invoke()
            if (accountId != null && owner == null) return@withLock DomainResult.Failure(DomainError.Unauthenticated)
            val envelope = WatchPrepEnvelope(request, snapshot, clock.now(), ownerId = owner)
            val validated = envelope.validateForStart(clock.now())
            if (validated is DomainResult.Failure) return@withLock validated
            if (request.policyInput != NoPolicyInput) return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "request.policyInput")
            try {
                withTimeoutOrNull(timeout.toMillis()) {
                    coroutineScope {
                        val registered = CompletableDeferred<Unit>()
                        // 즉시 ACK가 와도 놓치지 않도록 전송보다 먼저 수신을 연다.
                        val ack =
                            async(start = CoroutineStart.UNDISPATCHED) {
                                inbox.messages { registered.complete(Unit) }.filterIsInstance<WatchPrepAck>().first {
                                    it.runId == snapshot.runId && WatchProtocol.isCompatible(it.protocolVersion)
                                }
                            }
                        try {
                            registered.await()
                            when (val sent = outbox.send(envelope)) {
                                is DomainResult.Failure -> {
                                    sent
                                }

                                is DomainResult.Success -> {
                                    ack.await()
                                    DomainResult.Success(Unit)
                                }
                            }
                        } finally {
                            ack.cancel()
                        }
                    }
                } ?: DomainResult.Failure(DomainError.Offline)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 수신 종료·통신 예외도 성공으로 보지 않는다. 호출자가 같은 준비값으로 다시 시도할 수 있다.
                DomainResult.Failure(DomainError.Unavailable())
            }
        }
}
