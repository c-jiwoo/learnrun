package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.RunStartRequest
import java.time.Instant

/**
 * WATCH 달리기 준비값 전송 단위(013 data-model 3절, contracts/watch-transfer.md 1·2절).
 * 새 시작 모델을 만들지 않고 005가 넘긴 [request]·[snapshot]을 그대로 감싼다.
 *
 * phone은 보내기 전에, watch는 저장하기 전에 [validate]를 부른다. 실패하면 다른 시작 경로로 바꾸지 않고 거절한다.
 * watch가 실제로 시작할 때는 [validateForStart]로 시작일까지 확인한다.
 */
data class WatchPrepEnvelope(
    val request: RunStartRequest,
    val snapshot: RunStartSnapshot,
    // 전달 진단용이고 검증에 쓰지 않는다. 워치는 다른 번호의 준비값끼리 어느 쪽이 나중인지 가릴 때만 쓴다.
    val sentAt: Instant,
    override val protocolVersion: String = WatchProtocol.VERSION,
    val ownerId: Id? = null,
) : WatchMessage {
    fun validate(): DomainResult<WatchPrepEnvelope> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            val start = request.start
            check(start.mode == RunMode.WATCH, "request.start.mode", ValidationCodes.NOT_ALLOWED)
            check(start.kind !in NOT_FOR_WATCH, "request.start.kind", ValidationCodes.NOT_ALLOWED)
            required(start.runId, "request.start.runId")
            if (start.runId != null) check(start.runId == snapshot.runId, "snapshot.runId", ValidationCodes.MISMATCH)
            nested("snapshot", snapshot.validate())
            start.startSnapshot?.let {
                nested("request.start.startSnapshot", it.validate())
                check(
                    it.journeyId == snapshot.journeyId && it.journeyKind == snapshot.journeyKind &&
                        it.stageRuleVersion == snapshot.stageRuleVersion,
                    "snapshot.journeyKind",
                    ValidationCodes.MISMATCH,
                )
            }
        }

    /** [validate]에 더해 [startedAt]을 snapshot의 zoneId로 바꾼 날짜가 snapshot 날짜와 같은지 본다. 날짜를 다시 계산하지 않는다. */
    fun validateForStart(startedAt: Instant): DomainResult<WatchPrepEnvelope> =
        validate().flatMap {
            if (snapshot.validateAgainst(startedAt) is DomainResult.Success) {
                DomainResult.Success(it)
            } else {
                validationFailure(ValidationCodes.MISMATCH, "snapshot.localDate")
            }
        }

    companion object {
        // 첫 측정·재측정은 WATCH로 준비하지 않는다(005).
        private val NOT_FOR_WATCH = setOf(RunKind.ASSESSMENT)

        fun of(
            request: RunStartRequest,
            snapshot: RunStartSnapshot,
            sentAt: Instant,
        ): DomainResult<WatchPrepEnvelope> = WatchPrepEnvelope(request, snapshot, sentAt).validate()
    }
}

enum class WatchRecordAckResult {
    // 001에 저장했거나 이미 저장돼 있다. 워치는 원본을 지운다.
    SAVED,

    // 검증에 실패해 저장할 수 없다. 다시 보내도 같다.
    REJECTED,
}

/**
 * 워치가 끝낸 WATCH 기록 하나(013 data-model 11절, contracts/watch-transfer.md 3절).
 * 005가 준 `runId`와 004 snapshot을 [prep]에 그대로 싣고, 워치가 기록한 tracking을 함께 보낸다. 013은 ID·snapshot을 만들지 않는다.
 */
data class WatchRunRecord(
    val prep: WatchPrepEnvelope,
    val startedAt: Instant,
    val tracking: Tracking,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage {
    val runId: RunId get() = prep.snapshot.runId

    /** 준비값 검증에 더해 시작일이 snapshot 날짜와 같고 tracking이 끝났는지 본다. */
    fun validate(): DomainResult<WatchRunRecord> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            nested("prep", prep.validateForStart(startedAt))
            required(tracking.endedAt, "tracking.endedAt")
            nested("tracking", tracking.validate())
        }
}

/**
 * 큰 기록을 나눈 조각(contracts/watch-transfer.md 4절). Data Layer 메시지 한 건은 약 100KB까지라 [WatchRunRecord]를 직렬화한 바이트를
 * [count]개로 나눠 보내고, phone은 같은 [runId]의 조각이 모두 모이면 조립한다. [data]는 Base64다.
 */
data class WatchRunRecordPart(
    val runId: RunId,
    val index: Int,
    val count: Int,
    val data: String,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/** phone이 001에 저장한 뒤 보내는 응답. [WatchRecordAckResult.SAVED]를 받은 뒤에만 워치가 원본을 지운다. 같은 runId를 다시 받아도 SAVED다. */
data class WatchRunRecordAck(
    val runId: RunId,
    val result: WatchRecordAckResult,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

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
