package com.learnrun.consent

import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.run.RunEntityRepository
import com.learnrun.run.RunStart
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

/** 전송을 막은 이유. 010 `ConsentGate`가 [code]를 실패 사유(`CONSENT_*`)로 쓴다. */
enum class ConsentDenial {
    // 시작 snapshot에 그 용도의 동의 참조가 없다(시작 때 미동의).
    NONE_AT_START,

    // 이 계정의 서버 동의 이력에 없는 id다(ack 전 로컬 id, 다른 계정 id 포함).
    UNKNOWN,
    KIND_MISMATCH,
    AGREED_AFTER_START,

    // 시작 때 이미 새 문구가 발효돼 그 동의가 현재 버전이 아니었다.
    OUTDATED_AT_START,
    WITHDRAWN_BEFORE_START,
    WITHDRAWN,
    RECONSENT_REQUIRED,
    RUN_NOT_FOUND,
    ;

    val code: String get() = "CONSENT_$name"
}

data class ConsentDecision(
    val allowed: Boolean,
    val consentId: UUID?,
    val denial: ConsentDenial?,
)

/**
 * 동의 효력과 "이 run의 이 용도 전송 허용 여부"의 원본(research 7절, 010 research R2).
 * 앱이 보낸 값이 아니라 시작 snapshot의 동의 참조와 서버 이력만 본다. 판단만 하고 아무것도 바꾸지 않는다.
 * 허용 조건: 시작 때 이 계정의 같은 종류 동의였고(agreedAt ≤ startedAt, 그때 현재 문구, 그때 미철회),
 * 지금도 철회되지 않았으며, 지금 그 종류의 효력이 GRANTED다.
 */
@Service
class ConsentPolicyService(
    private val records: ConsentRecordRepository,
    private val documents: ConsentDocumentService,
    private val runs: RunEntityRepository,
    private val objectMapper: ObjectMapper,
) {
    /**
     * 종류별 현재 효력. 그 종류에서 가장 늦게 동의한 행 기준이다.
     * 철회됐으면 WITHDRAWN, 현재 문구 버전이면 GRANTED, 이전 버전이면 RECONSENT_REQUIRED(data-model 14절).
     */
    @Transactional(readOnly = true)
    fun effective(userId: UUID): List<EffectiveConsent> = effective(records.findAll(userId))

    fun effective(history: List<ConsentRecord>): List<EffectiveConsent> {
        val current = documents.current().associate { it.kind to it.textVersion }
        return ConsentKind.entries.map { kind ->
            val latest = history.filter { it.kind == kind }.maxWithOrNull(LATEST_FIRST)
            val status =
                when {
                    latest == null -> EffectiveStatus.NOT_GRANTED
                    latest.withdrawnAt != null -> EffectiveStatus.WITHDRAWN
                    latest.textVersion == current[kind] -> EffectiveStatus.GRANTED
                    else -> EffectiveStatus.RECONSENT_REQUIRED
                }
            EffectiveConsent(kind, status, latest?.id)
        }
    }

    /** run 시작 snapshot의 [kind] 동의 참조로 지금 전송해도 되는지. 다른 계정 run이면 RUN_NOT_FOUND다. */
    @Transactional(readOnly = true)
    fun decide(
        userId: UUID,
        runId: UUID,
        kind: ConsentKind,
    ): ConsentDecision {
        val run = runs.findById(runId).orElse(null)
        if (run == null || run.userId != userId) return denied(null, ConsentDenial.RUN_NOT_FOUND)
        val start = objectMapper.readValue(run.startSnapshot, RunStart::class.java)
        return decide(userId, kind, start.consentId(kind), start.startedAt)
    }

    @Transactional(readOnly = true)
    fun decide(
        userId: UUID,
        kind: ConsentKind,
        consentId: UUID?,
        startedAt: Instant,
    ): ConsentDecision {
        startDenial(userId, kind, consentId, startedAt)?.let { return denied(consentId, it) }
        val record = records.findById(consentId!!)!!.record
        if (record.withdrawnAt != null) return denied(consentId, ConsentDenial.WITHDRAWN)
        return when (effective(userId).single { it.kind == kind }.status) {
            EffectiveStatus.GRANTED -> ConsentDecision(true, consentId, null)
            EffectiveStatus.RECONSENT_REQUIRED -> denied(consentId, ConsentDenial.RECONSENT_REQUIRED)
            EffectiveStatus.WITHDRAWN, EffectiveStatus.NOT_GRANTED -> denied(consentId, ConsentDenial.WITHDRAWN)
        }
    }

    /** 시작 시각 기준으로만 본 동의 참조의 문제. 유효했으면 null. [RunConsentVerifier]도 이 판단을 쓴다. */
    @Transactional(readOnly = true)
    fun startDenial(
        userId: UUID,
        kind: ConsentKind,
        consentId: UUID?,
        startedAt: Instant,
    ): ConsentDenial? {
        if (consentId == null) return ConsentDenial.NONE_AT_START
        val stored = records.findById(consentId)
        // 다른 계정의 행은 없는 것과 똑같이 다룬다.
        if (stored == null || stored.userId != userId) return ConsentDenial.UNKNOWN
        val record = stored.record
        return when {
            record.kind != kind -> ConsentDenial.KIND_MISMATCH
            record.agreedAt.isAfter(startedAt) -> ConsentDenial.AGREED_AFTER_START
            record.withdrawnAt?.let { !it.isAfter(startedAt) } == true -> ConsentDenial.WITHDRAWN_BEFORE_START
            documents.versionAt(kind, startedAt)?.textVersion != record.textVersion -> ConsentDenial.OUTDATED_AT_START
            else -> null
        }
    }

    private fun denied(
        consentId: UUID?,
        denial: ConsentDenial,
    ) = ConsentDecision(false, consentId, denial)

    private companion object {
        // Android ConsentState.from과 같은 순서다. 시각이 같으면 id 문자열이 큰 행을 최신으로 본다.
        val LATEST_FIRST: Comparator<ConsentRecord> = compareBy({ it.agreedAt }, { it.serverReceivedAt }, { it.id.toString() })
    }
}

internal fun RunStart.consentId(kind: ConsentKind): UUID? =
    when (kind) {
        ConsentKind.AI_FEEDBACK -> aiConsentId
        ConsentKind.TRAINING -> trainingConsentId
    }
