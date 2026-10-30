package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
                    } else if (prior != null && prior.snapshot.runId != envelope.snapshot.runId && prior.sentAt > envelope.sentAt) {
                        // 늦게 도착한 옛 준비값이 휴대폰이 나중에 보낸 준비값을 덮지 않게 한다. 두 시각 모두 휴대폰 시계 값이다.
                        validationFailure(ValidationCodes.ORDER, "sentAt")
                    } else {
                        // 중복도 다시 영구 저장한 뒤 ACK한다. 이전 쓰기 실패의 메모리 값으로 성공 처리하지 않는다.
                        store.write(envelope).map { WatchPrepAck(envelope.snapshot.runId) }
                    }
                }
            }
        }

    /**
     * [runId] 준비값을 다른 경로(휴대폰+워치 측정)에서 썼으면 지운다. 같은 번호로 워치만 기록을 또 만들지 않게 한다.
     * 저장값이 다른 runId면 그대로 둔다.
     */
    suspend fun discard(runId: RunId): DomainResult<Unit> =
        mutex.withLock {
            store.read().flatMap { saved ->
                if (saved?.snapshot?.runId == runId) store.clear() else DomainResult.Success(Unit)
            }
        }

    /** 시작 화면에서 저장값을 읽을 때도 날짜를 검사한다. 날짜·runId를 새로 만들지 않는다. */
    suspend fun loadForStart(): DomainResult<WatchPrepEnvelope> =
        mutex.withLock {
            store.read().flatMap { saved ->
                saved?.validateForStart(clock.now()) ?: validationFailure(ValidationCodes.REQUIRED, "watchPrep")
            }
        }
}
