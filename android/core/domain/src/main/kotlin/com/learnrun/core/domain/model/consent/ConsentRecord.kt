package com.learnrun.core.domain.model.consent

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import java.time.Instant

enum class ConsentKind {
    AI_FEEDBACK,
    TRAINING,
}

/**
 * 동의 기록(data-model 14절). 재동의는 새 id다.
 * withdrawnAt은 서버가 인정한 효력 시각, withdrawalObservedAt은 사용자가 철회한 기기 시각이다.
 */
data class ConsentRecord(
    val id: Id,
    val userId: Id,
    val kind: ConsentKind,
    val textVersion: String,
    val agreedAt: Instant,
    val withdrawnAt: Instant?,
    val withdrawalObservedAt: Instant?,
    val serverReceivedAt: Instant,
) {
    /** 서버 반영 전이라도 기기에서 철회했으면 철회로 본다(보수적 차단). */
    val withdrawn: Boolean get() = withdrawnAt != null || withdrawalObservedAt != null

    /** offline 철회가 아직 서버에 반영되지 않았다. */
    val withdrawalAwaitingSync: Boolean get() = withdrawnAt == null && withdrawalObservedAt != null

    fun validate(): DomainResult<ConsentRecord> =
        validated {
            notBefore(agreedAt, withdrawnAt, "withdrawnAt")
            notBefore(agreedAt, withdrawalObservedAt, "withdrawalObservedAt")
        }
}
