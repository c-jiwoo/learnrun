package com.learnrun.auth

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jose.jws.MacAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

@ConfigurationProperties("learnrun.jwt")
data class JwtProperties(
    // HS256 서명 키. UTF-8 32바이트 이상. 환경 변수 LEARNRUN_JWT_SIGNING_KEY로만 받는다.
    val signingKey: String,
)

data class AccessTokenClaims(
    val userId: UUID,
    val sessionId: UUID,
)

class InvalidAccessTokenException(
    message: String,
) : RuntimeException(message)

/**
 * 자체 access JWT 검증(research 4절). 발급·refresh 회전은 US1(T090)이 같은 형식으로 만든다.
 * 형식: HS256, iss=[ISSUER], sub=userId, [SESSION_CLAIM]=auth_sessions.id, [TOKEN_USE_CLAIM]=access, exp 필수.
 * refresh JWT는 token_use가 달라 access 자리에 쓸 수 없다.
 */
@Service
class JwtService(
    properties: JwtProperties,
    clock: Clock,
) {
    private val decoder: NimbusJwtDecoder

    init {
        val key = properties.signingKey.toByteArray(Charsets.UTF_8)
        require(key.size >= MIN_KEY_BYTES) { "learnrun.jwt.signing-key must be at least $MIN_KEY_BYTES bytes" }
        decoder =
            NimbusJwtDecoder
                .withSecretKey(SecretKeySpec(key, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256)
                .build()
        val timestamps = JwtTimestampValidator(CLOCK_SKEW).apply { setClock(clock) }
        decoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(timestamps, JwtIssuerValidator(ISSUER), requireAccessToken()),
        )
    }

    fun verify(token: String): AccessTokenClaims {
        val jwt =
            try {
                decoder.decode(token)
            } catch (e: JwtException) {
                throw InvalidAccessTokenException("invalid access token")
            }
        if (jwt.expiresAt == null) throw InvalidAccessTokenException("missing exp")
        val userId = jwt.subject.toUuidOrNull() ?: throw InvalidAccessTokenException("invalid sub")
        val sessionId = jwt.getClaimAsString(SESSION_CLAIM).toUuidOrNull() ?: throw InvalidAccessTokenException("invalid sid")
        return AccessTokenClaims(userId, sessionId)
    }

    private fun requireAccessToken(): OAuth2TokenValidator<Jwt> =
        OAuth2TokenValidator { jwt ->
            if (jwt.getClaimAsString(TOKEN_USE_CLAIM) == TOKEN_USE_ACCESS) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "not an access token", null))
            }
        }

    private fun String?.toUuidOrNull(): UUID? = this?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    companion object {
        const val ISSUER = "learnrun"
        const val SESSION_CLAIM = "sid"
        const val TOKEN_USE_CLAIM = "token_use"
        const val TOKEN_USE_ACCESS = "access"
        const val MIN_KEY_BYTES = 32
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(30)
    }
}
