package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import java.time.Instant

enum class WatchDeletionState {
    PENDING,
    ACKNOWLEDGED,
}

/**
 * 워치 데이터 삭제 tombstone(013 data-model 6절). 사용자 데이터와 분리된 기기 저장소에 둬서 계정 데이터를 지워도 남는다.
 * `runId`, 계정 식별자, 심박·체중은 넣지 않는다. ACK를 받으면 [acknowledge]로 바꾸고, 그 뒤에만 지운다.
 */
data class PendingWatchDeletion(
    val deletionRequestId: Id,
    val targetNodeId: String,
    val state: WatchDeletionState,
    val nextAttemptAt: Instant,
    val protocolVersion: String = WatchProtocol.VERSION,
) {
    fun command(): DeleteAccountData = DeleteAccountData(deletionRequestId, protocolVersion)

    fun validate(): DomainResult<PendingWatchDeletion> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            check(targetNodeId.isNotBlank(), "targetNodeId", ValidationCodes.REQUIRED)
        }

    /** 같은 요청의 ACK면 ACKNOWLEDGED로 바꾼다. 이미 ACKNOWLEDGED면 그대로 성공한다. */
    fun acknowledge(ack: AccountDeletionAck): DomainResult<PendingWatchDeletion> =
        if (ack.deletionRequestId != deletionRequestId) {
            validationFailure(ValidationCodes.MISMATCH, "deletionRequestId")
        } else {
            DomainResult.Success(copy(state = WatchDeletionState.ACKNOWLEDGED))
        }

    /** 전송 실패나 워치 오프라인이면 같은 ID로 다시 보낼 시각을 정한다. ACK 뒤에는 바꾸지 않는다. */
    fun reschedule(at: Instant): DomainResult<PendingWatchDeletion> =
        if (state == WatchDeletionState.PENDING) {
            DomainResult.Success(copy(nextAttemptAt = at))
        } else {
            validationFailure(ValidationCodes.INVALID_TRANSITION, "state")
        }

    companion object {
        fun create(
            deletionRequestId: Id,
            targetNodeId: String,
            now: Instant,
        ): DomainResult<PendingWatchDeletion> =
            PendingWatchDeletion(
                deletionRequestId = deletionRequestId,
                targetNodeId = targetNodeId,
                state = WatchDeletionState.PENDING,
                nextAttemptAt = now,
            ).validate()
    }
}
