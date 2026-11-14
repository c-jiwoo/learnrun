package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.util.logging.Logger

/** 성공은 메모리 반영이 아니라 프로세스 재시작 후에도 읽을 수 있는 저장 완료를 뜻한다. */
interface WatchPrepStore {
    suspend fun read(): DomainResult<WatchPrepEnvelope?>

    suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit>

    /** 계정 삭제 때 준비값을 지운다. 없어도 성공이다(013 T047). */
    suspend fun clear(): DomainResult<Unit>
}

/** 워치의 준비값 보관 경계. 실제 WATCH 추적 엔진·GPS 시작은 담당하지 않는다. */
class WatchPrepReceiver(
    private val store: WatchPrepStore,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    /** 다른 달리기 방식으로 출발하면 이전 WATCH 준비를 다시 사용하지 않는다. 실제 달리기 기록은 지우지 않는다. */
    suspend fun invalidate(): DomainResult<Unit> = mutex.withLock { store.clear() }

    /**
     * 휴대폰의 준비 취소(S15P31E104-598). [runId]가 있으면 보관한 준비가 그 기록일 때만, 없으면 무엇이든 지운다.
     * 지웠으면 true, 지울 것이 없거나 다른 기록이면 false다.
     */
    suspend fun cancel(runId: RunId?): DomainResult<Boolean> =
        mutex.withLock {
            val stored =
                when (val read = store.read()) {
                    is DomainResult.Failure -> return@withLock read
                    is DomainResult.Success -> read.value
                } ?: return@withLock DomainResult.Success(false)
            if (runId != null && stored.snapshot.runId != runId) return@withLock DomainResult.Success(false)
            when (val cleared = store.clear()) {
                is DomainResult.Failure -> cleared
                is DomainResult.Success -> DomainResult.Success(true)
            }
        }

    /**
     * phone 계정이 [owner]로 바뀌었을 때 다른 계정이 보낸 준비값을 지운다(S15P31E104-415). 지웠으면 true다.
     * 로그아웃(null)이면 주인과 관계없이 지운다. 주인을 모르는 이전 버전 준비값도 지운다. 같은 계정이면 다시 보내면 된다.
     */
    suspend fun dropUnlessOwnedBy(owner: Id?): DomainResult<Boolean> =
        mutex.withLock {
            store.read().flatMap { saved ->
                if (saved == null || (owner != null && saved.ownerId == owner)) {
                    DomainResult.Success(false)
                } else {
                    store.clear().map { true }
                }
            }
        }

    suspend fun receive(envelope: WatchPrepEnvelope): DomainResult<WatchPrepAck> =
        mutex.withLock {
            val valid = envelope.validateForStart(clock.now())
            if (valid is DomainResult.Failure) return@withLock valid
            when (val stored = store.read()) {
                is DomainResult.Failure -> {
                    stored
                }

                is DomainResult.Success -> {
                    val prior = stored.value
                    if (prior?.snapshot?.runId == envelope.snapshot.runId &&
                        (prior.request != envelope.request || prior.snapshot != envelope.snapshot)
                    ) {
                        validationFailure(ValidationCodes.MISMATCH, "request.start.runId")
                    } else if (prior != null && isLateDelivery(prior, envelope)) {
                        logger.warning(
                            "늦게 도착한 옛 워치 준비값 거절 runId=${envelope.snapshot.runId} storedRunId=${prior.snapshot.runId} " +
                                "earlierBySeconds=${Duration.between(envelope.sentAt, prior.sentAt).seconds}",
                        )
                        validationFailure(ValidationCodes.ORDER, "sentAt")
                    } else {
                        // 중복도 다시 영구 저장한 뒤 ACK한다. 이전 쓰기 실패의 메모리 값으로 성공 처리하지 않는다.
                        store.write(envelope).map { WatchPrepAck(envelope.snapshot.runId) }
                    }
                }
            }
        }

    /**
     * 늦게 도착한 옛 준비값이 휴대폰이 나중에 보낸 준비값을 덮지 않게 한다. 두 시각 모두 보낸 휴대폰 시계 값이다.
     * 저장값이 이미 시작할 수 없거나(날짜 지남) 보낸 시각 차이가 [LATE_DELIVERY_WINDOW]보다 크면 시계 차이나 다른 휴대폰으로 보고
     * 새로 받은 값을 받아들인다. Data Layer 메시지는 쌓아 두지 않으므로 몇 분 넘게 늦게 오는 일은 드물다.
     */
    private fun isLateDelivery(
        prior: WatchPrepEnvelope,
        incoming: WatchPrepEnvelope,
    ): Boolean {
        if (prior.snapshot.runId == incoming.snapshot.runId || !prior.sentAt.isAfter(incoming.sentAt)) return false
        if (prior.validateForStart(clock.now()) is DomainResult.Failure) return false
        return Duration.between(incoming.sentAt, prior.sentAt) <= LATE_DELIVERY_WINDOW
    }

    /** 시작 화면에서 저장값을 읽을 때도 날짜를 검사한다. 날짜·runId를 새로 만들지 않는다. */
    suspend fun loadForStart(): DomainResult<WatchPrepEnvelope> =
        mutex.withLock {
            store.read().flatMap { saved ->
                saved?.validateForStart(clock.now()) ?: validationFailure(ValidationCodes.REQUIRED, "watchPrep")
            }
        }

    private companion object {
        // 늦게 도착한 것으로 볼 보낸 시각 차이(초안 값). 넘으면 휴대폰 시계 차이나 다른 휴대폰으로 본다.
        val LATE_DELIVERY_WINDOW: Duration = Duration.ofMinutes(5)
        val logger: Logger = Logger.getLogger(WatchPrepReceiver::class.java.name)
    }
}
