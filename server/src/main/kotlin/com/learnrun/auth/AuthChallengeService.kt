package com.learnrun.auth

import com.learnrun.shared.error.ApiException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

/** 인증·계정 흐름 오류 코드. Android fake API(FakeFoundationApi)와 같은 이름을 쓴다. */
object AuthErrorCodes {
    const val SIGNUP_REQUIRED = "SIGNUP_REQUIRED"
    const val CONSENT_REQUIRED = "CONSENT_REQUIRED"
    const val CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED"
    const val AGE_RESTRICTED = "AGE_RESTRICTED"
    const val ACCOUNT_DELETION_PENDING = "ACCOUNT_DELETION_PENDING"
    const val AUTH_CHALLENGE_INVALID = "AUTH_CHALLENGE_INVALID"
    const val GOOGLE_TOKEN_INVALID = "GOOGLE_TOKEN_INVALID"
    const val REFRESH_REJECTED = "REFRESH_REJECTED"
    const val DELETION_CONFIRMATION_INVALID = "DELETION_CONFIRMATION_INVALID"
}

/** 비밀값 생성·해시. DB에는 SHA-256 hex만 남긴다. */
object Secrets {
    private val random = SecureRandom()

    fun randomToken(bytes: Int = 32): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also { random.nextBytes(it) })

    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

data class AuthChallenge(
    val challengeId: UUID,
    val nonce: String,
    val expiresAt: Instant,
)

class AuthChallengeInvalidException :
    ApiException(HttpStatus.UNAUTHORIZED, AuthErrorCodes.AUTH_CHALLENGE_INVALID, "로그인 요청이 만료됐어요. 다시 로그인해 주세요.")

/**
 * Google 로그인 nonce challenge 발급·소비(research 4절). 가입 전에는 계정 대신 이 challenge만 남긴다.
 * 소비는 로그인 트랜잭션 안에서 한다. SIGNUP_REQUIRED·422로 끝나면 롤백돼 같은 challenge로 가입을 이어 갈 수 있다.
 */
@Service
class AuthChallengeService(
    private val jdbc: JdbcTemplate,
    private val clock: java.time.Clock,
) {
    @Transactional
    fun create(): AuthChallenge {
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        jdbc.update("DELETE FROM auth_challenges WHERE expires_at <= ?", now.atOffset(ZoneOffset.UTC))
        val challenge = AuthChallenge(UUID.randomUUID(), Secrets.randomToken(), now.plus(TTL))
        jdbc.update(
            "INSERT INTO auth_challenges (id, nonce_hash, created_at, expires_at) VALUES (?, ?, ?, ?)",
            challenge.challengeId,
            Secrets.sha256Hex(challenge.nonce),
            now.atOffset(ZoneOffset.UTC),
            challenge.expiresAt.atOffset(ZoneOffset.UTC),
        )
        return challenge
    }

    /** 아직 쓰지 않았고 만료 전이며 ID token nonce와 맞을 때만 소비한다. 호출자 트랜잭션 안에서 부른다. */
    fun consume(
        challengeId: UUID,
        nonce: String,
    ) {
        val now = clock.instant().atOffset(ZoneOffset.UTC)
        val updated =
            jdbc.update(
                """
                UPDATE auth_challenges SET consumed_at = ?
                WHERE id = ? AND nonce_hash = ? AND consumed_at IS NULL AND expires_at > ?
                """.trimIndent(),
                now,
                challengeId,
                Secrets.sha256Hex(nonce),
                now,
            )
        if (updated != 1) throw AuthChallengeInvalidException()
    }

    companion object {
        // 가입 화면(닉네임·생년월일·동의)을 거치는 시간까지 본 값. 확정 전 임시 기본값이다.
        val TTL: Duration = Duration.ofMinutes(10)
    }
}
