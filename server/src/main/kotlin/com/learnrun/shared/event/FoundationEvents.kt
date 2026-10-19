package com.learnrun.shared.event

import com.fasterxml.jackson.annotation.JsonValue
import com.learnrun.consent.ConsentKind
import org.springframework.context.ApplicationEvent
import java.time.Instant
import java.util.UUID

/*
 * 서버 도메인 이벤트(android-interfaces 1.1.0 "서버 도메인 이벤트").
 * - 발행: 해당 변경을 저장하는 트랜잭션 안에서 ApplicationEventPublisher로 낸다.
 * - 소비: @TransactionalEventListener(phase = AFTER_COMMIT)로만 받는다. 롤백되면 전달되지 않는다.
 * - 같은 mutationId 재전송(DUPLICATE)은 다시 발행하지 않는다.
 * 이벤트에는 id·시각·분류만 담는다. 건강 수치·개인정보는 넣지 않는다.
 */

enum class RunSection(
    @get:JsonValue val wire: String,
) {
    START("start"),
    TRACKING("tracking"),
    REPORT("report"),
    JUDGEMENT("judgement"),
    ;

    companion object {
        fun fromWire(value: String): RunSection = entries.firstOrNull { it.wire == value } ?: throw IllegalArgumentException(value)
    }
}

/** `POST /me/runs:sync` 항목 커밋 뒤. 소비: 004·010·011·012. */
class RunAreaApplied(
    source: Any,
    val userId: UUID,
    val runId: UUID,
    val section: RunSection,
    val revision: Long,
) : ApplicationEvent(source) {
    override fun toString(): String = "RunAreaApplied(userId=$userId, runId=$runId, section=$section, revision=$revision)"
}

/** 동의 철회 커밋 뒤(재동의 거절로 철회 처리된 경우 포함). 소비: 010·011. */
class ConsentWithdrawn(
    source: Any,
    val userId: UUID,
    val consentId: UUID,
    val kind: ConsentKind,
    val withdrawnAt: Instant,
) : ApplicationEvent(source) {
    override fun toString(): String = "ConsentWithdrawn(userId=$userId, consentId=$consentId, kind=$kind, withdrawnAt=$withdrawnAt)"
}

/** `DELETE /me` 커밋 뒤. 소비: 010·011·012. */
class AccountDeletionRequested(
    source: Any,
    val userId: UUID,
    val requestedAt: Instant,
) : ApplicationEvent(source) {
    override fun toString(): String = "AccountDeletionRequested(userId=$userId, requestedAt=$requestedAt)"
}
