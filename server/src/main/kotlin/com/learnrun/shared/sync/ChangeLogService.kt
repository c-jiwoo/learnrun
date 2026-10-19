package com.learnrun.shared.sync

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

enum class ChangeEntityType {
    PROFILE,
    CONSENT,
    RUN,
    FOUNDATION,
}

data class ChangeEntry(
    val changeSeq: Long,
    val entityType: ChangeEntityType,
    val entityId: UUID,
    val revision: Long,
    val createdAt: Instant,
)

/**
 * 계정별 changeSeq 발급(data-model 16절).
 * users 행을 FOR UPDATE로 잠근 채 다음 번호를 쓰므로 같은 계정의 변경은 커밋 순서대로 번호가 붙고,
 * 커밋되지 않은 번호를 건너뛴 cursor가 생기지 않는다. 호출자의 트랜잭션 안에서만 쓴다.
 */
@Service
class ChangeLogService(
    private val jdbc: JdbcTemplate,
) {
    /** 계정 단위 직렬화 지점. 트랜잭션이 끝날 때까지 같은 계정의 다른 변경은 기다린다. */
    fun lockAccount(userId: UUID) {
        requireTransaction()
        val found = jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID::class.java, userId)
        check(found.isNotEmpty()) { "account not found" }
    }

    fun append(
        userId: UUID,
        entityType: ChangeEntityType,
        entityId: UUID,
        revision: Long,
        at: Instant,
    ): Long {
        lockAccount(userId)
        val next =
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM change_log WHERE user_id = ?",
                Long::class.java,
                userId,
            )!!
        jdbc.update(
            """
            INSERT INTO change_log (user_id, change_seq, entity_type, entity_id, revision, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            userId,
            next,
            entityType.name,
            entityId,
            revision,
            at.atOffset(ZoneOffset.UTC),
        )
        return next
    }

    /** 엔티티의 마지막 변경. 없으면 null. */
    fun latest(
        userId: UUID,
        entityType: ChangeEntityType,
        entityId: UUID,
    ): ChangeEntry? =
        jdbc
            .query(
                """
                SELECT change_seq, entity_type, entity_id, revision, created_at
                FROM change_log
                WHERE user_id = ? AND entity_type = ? AND entity_id = ?
                ORDER BY revision DESC, change_seq DESC
                LIMIT 1
                """.trimIndent(),
                { rs, _ ->
                    ChangeEntry(
                        changeSeq = rs.getLong("change_seq"),
                        entityType = ChangeEntityType.valueOf(rs.getString("entity_type")),
                        entityId = rs.getObject("entity_id", UUID::class.java),
                        revision = rs.getLong("revision"),
                        createdAt = rs.getObject("created_at", java.time.OffsetDateTime::class.java).toInstant(),
                    )
                },
                userId,
                entityType.name,
                entityId,
            ).firstOrNull()

    /** cursor 다음 변경을 changeSeq 순서로. */
    fun after(
        userId: UUID,
        afterSeq: Long,
        limit: Int,
    ): List<ChangeEntry> =
        jdbc.query(
            """
            SELECT change_seq, entity_type, entity_id, revision, created_at
            FROM change_log
            WHERE user_id = ? AND change_seq > ?
            ORDER BY change_seq
            LIMIT ?
            """.trimIndent(),
            { rs, _ ->
                ChangeEntry(
                    changeSeq = rs.getLong("change_seq"),
                    entityType = ChangeEntityType.valueOf(rs.getString("entity_type")),
                    entityId = rs.getObject("entity_id", UUID::class.java),
                    revision = rs.getLong("revision"),
                    createdAt = rs.getObject("created_at", java.time.OffsetDateTime::class.java).toInstant(),
                )
            },
            userId,
            afterSeq,
            limit,
        )
}

internal fun requireTransaction() {
    check(TransactionSynchronizationManager.isActualTransactionActive()) { "must run inside a transaction" }
}
