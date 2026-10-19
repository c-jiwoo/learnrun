package com.learnrun.auth

import com.learnrun.shared.error.ApiException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

/** openapi TokenPair. */
data class TokenPair(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long,
    val userId: UUID,
    val accountHint: String,
) {
    override fun toString(): String = "TokenPair(accessToken=***, refreshToken=***, userId=$userId)"
}

class RefreshRejectedException : ApiException(HttpStatus.UNAUTHORIZED, AuthErrorCodes.REFRESH_REJECTED, "로그인이 만료됐어요. 다시 로그인해 주세요.")

/**
 * session 발급·회전·폐기(research 4절, data-model 16절). access 15분, refresh 30일, refresh는 쓸 때마다 회전한다.
 * refresh 원문은 저장하지 않고 SHA-256만 둔다. 이미 회전·폐기된 refresh를 다시 내면 탈취로 보고 family 전체를 폐기한다.
 */
@Service
class SessionService(
    private val jdbc: JdbcTemplate,
    private val jwt: JwtService,
    private val clock: Clock,
    private val transactions: TransactionTemplate,
) {
    /** 새 기기 로그인. 새 family를 만든다. 호출자 트랜잭션 안에서 부른다. */
    fun issue(userId: UUID): TokenPair = issue(userId, UUID.randomUUID())

    /**
     * 재사용 감지 시 family 폐기는 401과 함께 롤백되면 안 되므로 별도 트랜잭션으로 커밋한 뒤 거절한다.
     */
    fun refresh(refreshToken: String): TokenPair {
        val claims =
            try {
                jwt.verifyRefresh(refreshToken)
            } catch (e: InvalidAccessTokenException) {
                throw RefreshRejectedException()
            }
        val outcome = transactions.execute { rotate(claims, refreshToken) }!!
        return outcome.pair ?: throw RefreshRejectedException()
    }

    /** 현재 session만 폐기한다. 다른 기기 session은 남긴다. */
    @Transactional
    fun logout(sessionId: UUID) {
        jdbc.update(
            "UPDATE auth_sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL",
            now().atOffset(ZoneOffset.UTC),
            sessionId,
        )
    }

    /** 계정의 모든 session 폐기. 호출자 트랜잭션 안에서 부른다. */
    fun revokeAll(
        userId: UUID,
        at: Instant,
    ) {
        jdbc.update(
            "UPDATE auth_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
            at.atOffset(ZoneOffset.UTC),
            userId,
        )
    }

    private class Outcome(
        val pair: TokenPair?,
    )

    private fun rotate(
        claims: AccessTokenClaims,
        refreshToken: String,
    ): Outcome {
        val now = now()
        val session =
            jdbc
                .query(
                    """
                    SELECT s.family_id, s.revoked_at, s.expires_at, u.status
                    FROM auth_sessions s JOIN users u ON u.id = s.user_id
                    WHERE s.id = ? AND s.user_id = ? AND s.refresh_token_hash = ?
                    FOR UPDATE OF s
                    """.trimIndent(),
                    { rs, _ ->
                        StoredSession(
                            familyId = rs.getObject("family_id", UUID::class.java),
                            revoked = rs.getObject("revoked_at", OffsetDateTime::class.java) != null,
                            expiresAt = rs.getObject("expires_at", OffsetDateTime::class.java).toInstant(),
                            active = rs.getString("status") == "ACTIVE",
                        )
                    },
                    claims.sessionId,
                    claims.userId,
                    Secrets.sha256Hex(refreshToken),
                ).firstOrNull() ?: return Outcome(null)
        if (session.revoked) {
            jdbc.update(
                "UPDATE auth_sessions SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
                now.atOffset(ZoneOffset.UTC),
                session.familyId,
            )
            return Outcome(null)
        }
        if (!session.active || !session.expiresAt.isAfter(now)) return Outcome(null)
        jdbc.update("UPDATE auth_sessions SET revoked_at = ? WHERE id = ?", now.atOffset(ZoneOffset.UTC), claims.sessionId)
        return Outcome(issue(claims.userId, session.familyId))
    }

    private data class StoredSession(
        val familyId: UUID,
        val revoked: Boolean,
        val expiresAt: Instant,
        val active: Boolean,
    )

    private fun issue(
        userId: UUID,
        familyId: UUID,
    ): TokenPair {
        val now = now()
        val sessionId = UUID.randomUUID()
        val claims = AccessTokenClaims(userId, sessionId)
        val access = jwt.issue(claims, JwtService.TOKEN_USE_ACCESS, now, ACCESS_TTL)
        val refresh = jwt.issue(claims, JwtService.TOKEN_USE_REFRESH, now, REFRESH_TTL)
        jdbc.update(
            """
            INSERT INTO auth_sessions (id, user_id, family_id, refresh_token_hash, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            sessionId,
            userId,
            familyId,
            Secrets.sha256Hex(refresh),
            now.atOffset(ZoneOffset.UTC),
            now.plus(REFRESH_TTL).atOffset(ZoneOffset.UTC),
        )
        val accountHint = jdbc.queryForObject("SELECT account_hint FROM users WHERE id = ?", String::class.java, userId)!!
        return TokenPair(access, refresh, expiresIn = ACCESS_TTL.seconds, userId = userId, accountHint = accountHint)
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    companion object {
        val ACCESS_TTL: Duration = Duration.ofMinutes(15)
        val REFRESH_TTL: Duration = Duration.ofDays(30)
    }
}
