package com.learnrun.consent

import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** 동의 테스트 표본. 서버 API로 만들 수 없는 과거 시각 행(fixture 재생)은 표에 직접 넣는다. */
object ConsentSamples {
    const val SEED_VERSION = "1.0.0"

    fun insertConsent(
        jdbc: JdbcTemplate,
        userId: UUID,
        kind: ConsentKind,
        agreedAt: Instant,
        textVersion: String = SEED_VERSION,
        withdrawnAt: Instant? = null,
    ): UUID {
        val id = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO consent_records
                (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            userId,
            kind.name,
            textVersion,
            agreedAt.atOffset(ZoneOffset.UTC),
            withdrawnAt?.atOffset(ZoneOffset.UTC),
            withdrawnAt?.atOffset(ZoneOffset.UTC),
            agreedAt.atOffset(ZoneOffset.UTC),
        )
        return id
    }

    /** 새 문구 버전 발효. 테스트가 끝나면 [deleteAddedDocuments]로 지운다. */
    fun insertDocument(
        jdbc: JdbcTemplate,
        kind: ConsentKind,
        textVersion: String,
        effectiveAt: Instant,
    ) {
        jdbc.update(
            "INSERT INTO consent_documents (kind, text_version, effective_at, required_for_signup, body) VALUES (?, ?, ?, ?, ?)",
            kind.name,
            textVersion,
            effectiveAt.atOffset(ZoneOffset.UTC),
            kind == ConsentKind.AI_FEEDBACK,
            "테스트 문구 $textVersion",
        )
    }

    // 동의 행이 문구를 FK로 참조하므로 계정(동의 행)을 먼저 지운다. seed 문구는 남긴다.
    fun deleteAddedDocuments(jdbc: JdbcTemplate) {
        jdbc.execute("DELETE FROM users")
        jdbc.update("DELETE FROM consent_documents WHERE text_version <> ?", SEED_VERSION)
    }
}
