package com.learnrun.auth

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.OffsetDateTime
import java.util.UUID

enum class SessionStatus {
    ACTIVE,
    REVOKED,
    ACCOUNT_BLOCKED,
}

/** 매 요청 계정 status와 session 폐기 여부를 DB에서 다시 읽는다(research 4절). */
@Component
class AccountSessionReader(
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
) {
    fun status(claims: AccessTokenClaims): SessionStatus {
        val row =
            jdbc
                .query(
                    """
                    SELECT u.status, s.revoked_at, s.expires_at
                    FROM auth_sessions s
                    JOIN users u ON u.id = s.user_id
                    WHERE s.id = ? AND s.user_id = ?
                    """.trimIndent(),
                    { rs, _ ->
                        Triple(
                            rs.getString("status"),
                            rs.getObject("revoked_at", OffsetDateTime::class.java),
                            rs.getObject("expires_at", OffsetDateTime::class.java),
                        )
                    },
                    claims.sessionId,
                    claims.userId,
                ).firstOrNull() ?: return SessionStatus.REVOKED
        val (userStatus, revokedAt, expiresAt) = row
        return when {
            userStatus != "ACTIVE" -> SessionStatus.ACCOUNT_BLOCKED
            revokedAt != null -> SessionStatus.REVOKED
            !expiresAt.toInstant().isAfter(clock.instant()) -> SessionStatus.REVOKED
            else -> SessionStatus.ACTIVE
        }
    }
}
