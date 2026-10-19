package com.learnrun.consent

import com.learnrun.shared.error.ApiException
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.event.ConsentWithdrawn
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.shared.sync.MutationLedger
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw`(openapi, data-model 14절).
 * 기록·철회는 멱등 확인 → 변경 → changeSeq 발급 → (철회면) ConsentWithdrawn 발행을 한 트랜잭션으로 한다.
 */
@Service
class ConsentService(
    private val records: ConsentRecordRepository,
    private val documents: ConsentDocumentService,
    private val policy: ConsentPolicyService,
    private val ledger: MutationLedger,
    private val changeLog: ChangeLogService,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun view(userId: UUID): ConsentView {
        val history = records.findAll(userId)
        return ConsentView(history, policy.effective(history))
    }

    /** 현재 문구에만 동의할 수 있다. 같은 종류·버전의 활성 행이 이미 있으면 새로 만들지 않고 그 행을 준다. */
    @Transactional
    fun record(
        userId: UUID,
        request: ConsentCreate,
    ): ConsentRecord =
        ledger
            .execute(userId, request.mutationId, SCOPE_CREATE, request, ConsentRecord::class.java) {
                val current = documents.currentVersion(request.kind)
                if (current == null || current.textVersion != request.textVersion) {
                    throw ConflictException(
                        ErrorCodes.CONSENT_VERSION_CHANGED,
                        "동의 문구가 바뀌었어요. 새 문구를 확인하고 다시 동의해 주세요.",
                        mapOf("kind" to request.kind.name, "currentTextVersion" to current?.textVersion),
                    )
                }
                records.findActive(userId, request.kind, request.textVersion) ?: insert(userId, request, current)
            }.response

    /**
     * 철회 효력 시각은 기기 시각과 서버 수신 시각 중 이른 쪽이고 동의 시각보다 앞서지 않는다.
     * 기기 시각이 앞서 있어도 허용 기간이 늘지 않게 한다(openapi withdrawConsent). 이미 철회된 행은 그대로 준다.
     */
    @Transactional
    fun withdraw(
        userId: UUID,
        consentId: UUID,
        request: ConsentWithdraw,
    ): ConsentRecord =
        ledger
            .execute(
                userId,
                request.mutationId,
                SCOPE_WITHDRAW,
                WithdrawPayload(consentId, request.observedAt),
                ConsentRecord::class.java,
            ) {
                val record = records.findOwnedForUpdate(userId, consentId) ?: throw notFound()
                if (record.withdrawnAt != null) return@execute record
                val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
                // PostgreSQL timestamptz 정밀도(µs)에 맞춰 응답과 저장 값이 같게 한다.
                val observedAt = request.observedAt.truncatedTo(ChronoUnit.MICROS)
                val withdrawnAt = maxOf(minOf(observedAt, now), record.agreedAt)
                records.markWithdrawn(consentId, withdrawnAt, observedAt)
                changeLog.append(userId, ChangeEntityType.CONSENT, consentId, REVISION_WITHDRAWN, now)
                // 소비자(010·011)는 AFTER_COMMIT으로만 받는다.
                events.publishEvent(ConsentWithdrawn(this, userId, consentId, record.kind, withdrawnAt))
                record.copy(withdrawnAt = withdrawnAt, withdrawalObservedAt = observedAt)
            }.response

    private fun insert(
        userId: UUID,
        request: ConsentCreate,
        document: ConsentDocument,
    ): ConsentRecord {
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        // ConsentCreate에 클라이언트 id가 없어 서버가 id를 정한다.
        val record =
            ConsentRecord(UUID.randomUUID(), request.kind, request.textVersion, agreedAt(userId, request, document, now), null, null, now)
        records.insert(userId, record)
        changeLog.append(userId, ChangeEntityType.CONSENT, record.id, REVISION_CREATED, now)
        return record
    }

    /**
     * offline 동의도 동의한 뒤 시작한 run부터 쓰도록 기기 시각을 인정한다(FR-016). 철회처럼 서버 시각을 넘지 않는다.
     * 문구 발효 전이나 같은 종류의 이전 동의보다 앞서면 효력 계산(가장 늦은 동의 행)이 뒤집혀 그 시각으로 맞춘다.
     */
    private fun agreedAt(
        userId: UUID,
        request: ConsentCreate,
        document: ConsentDocument,
        now: Instant,
    ): Instant {
        // PostgreSQL timestamptz 정밀도(µs)에 맞춰 응답과 저장 값이 같게 한다.
        val observed = request.agreedObservedAt?.truncatedTo(ChronoUnit.MICROS) ?: return now
        val previous = records.findAll(userId).filter { it.kind == request.kind }.maxOfOrNull { it.agreedAt }
        return listOfNotNull(minOf(observed, now), document.effectiveAt, previous).max()
    }

    private fun notFound() = ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "동의 기록을 찾을 수 없어요.")

    private data class WithdrawPayload(
        val consentId: UUID,
        val observedAt: Instant,
    )

    private companion object {
        const val SCOPE_CREATE = "consents:create"
        const val SCOPE_WITHDRAW = "consents:withdraw"

        // consent_records에는 revision 열이 없다. 행은 생성과 철회 두 번만 바뀐다.
        const val REVISION_CREATED = 1L
        const val REVISION_WITHDRAWN = 2L
    }
}
