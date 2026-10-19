package com.learnrun.consent

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** openapi ConsentRecord. withdrawnAt은 서버가 인정한 효력 시각, withdrawalObservedAt은 기기에서 철회한 시각이다(data-model 14절). */
data class ConsentRecord(
    val id: UUID,
    val kind: ConsentKind,
    val textVersion: String,
    val agreedAt: Instant,
    val withdrawnAt: Instant?,
    val withdrawalObservedAt: Instant?,
    val serverReceivedAt: Instant,
)

data class ConsentCreate(
    val mutationId: UUID,
    val kind: ConsentKind,
    val textVersion: String,
    // 1.1.0. 기기에서 동의한 시각. 없으면 서버 수신 시각을 agreedAt으로 쓴다.
    val agreedObservedAt: Instant? = null,
)

data class ConsentWithdraw(
    val mutationId: UUID,
    val observedAt: Instant,
)

enum class EffectiveStatus {
    GRANTED,
    WITHDRAWN,
    NOT_GRANTED,
    RECONSENT_REQUIRED,
}

data class EffectiveConsent(
    val kind: ConsentKind,
    val status: EffectiveStatus,
    val consentId: UUID?,
)

data class ConsentView(
    val records: List<ConsentRecord>,
    val effective: List<EffectiveConsent>,
)

/** 서버 동의 이력의 한 행. 응답에 없는 userId까지 들고 있어 소유 확인에 쓴다. */
data class StoredConsent(
    val userId: UUID,
    val record: ConsentRecord,
)

/** `consent_records`(V1). 행은 지우지 않고 철회 시각만 한 번 채운다. */
@Repository
class ConsentRecordRepository(
    private val jdbc: JdbcTemplate,
) {
    fun findAll(userId: UUID): List<ConsentRecord> =
        jdbc.query("SELECT $COLUMNS FROM consent_records WHERE user_id = ? ORDER BY agreed_at, id", mapper, userId).map { it.record }

    /** 계정과 상관없이 id로 찾는다. 소유 확인은 호출자가 한다. */
    fun findById(id: UUID): StoredConsent? = jdbc.query("SELECT $COLUMNS FROM consent_records WHERE id = ?", mapper, id).firstOrNull()

    fun findOwnedForUpdate(
        userId: UUID,
        id: UUID,
    ): ConsentRecord? =
        jdbc
            .query("SELECT $COLUMNS FROM consent_records WHERE id = ? AND user_id = ? FOR UPDATE", mapper, id, userId)
            .firstOrNull()
            ?.record

    fun findActive(
        userId: UUID,
        kind: ConsentKind,
        textVersion: String,
    ): ConsentRecord? =
        jdbc
            .query(
                "SELECT $COLUMNS FROM consent_records WHERE user_id = ? AND kind = ? AND text_version = ? AND withdrawn_at IS NULL",
                mapper,
                userId,
                kind.name,
                textVersion,
            ).firstOrNull()
            ?.record

    fun insert(
        userId: UUID,
        record: ConsentRecord,
    ) {
        jdbc.update(
            """
            INSERT INTO consent_records
                (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            record.id,
            userId,
            record.kind.name,
            record.textVersion,
            record.agreedAt.utc(),
            record.withdrawnAt?.utc(),
            record.withdrawalObservedAt?.utc(),
            record.serverReceivedAt.utc(),
        )
    }

    fun markWithdrawn(
        id: UUID,
        withdrawnAt: Instant,
        observedAt: Instant,
    ) {
        jdbc.update(
            "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE id = ? AND withdrawn_at IS NULL",
            withdrawnAt.utc(),
            observedAt.utc(),
            id,
        )
    }

    private fun Instant.utc(): OffsetDateTime = atOffset(ZoneOffset.UTC)

    private companion object {
        const val COLUMNS = "id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at"

        fun instant(
            rs: java.sql.ResultSet,
            column: String,
        ): Instant? = rs.getObject(column, OffsetDateTime::class.java)?.toInstant()

        val mapper =
            RowMapper { rs, _ ->
                StoredConsent(
                    userId = rs.getObject("user_id", UUID::class.java),
                    record =
                        ConsentRecord(
                            id = rs.getObject("id", UUID::class.java),
                            kind = ConsentKind.valueOf(rs.getString("kind")),
                            textVersion = rs.getString("text_version"),
                            agreedAt = instant(rs, "agreed_at")!!,
                            withdrawnAt = instant(rs, "withdrawn_at"),
                            withdrawalObservedAt = instant(rs, "withdrawal_observed_at"),
                            serverReceivedAt = instant(rs, "server_received_at")!!,
                        ),
                )
            }
    }
}
