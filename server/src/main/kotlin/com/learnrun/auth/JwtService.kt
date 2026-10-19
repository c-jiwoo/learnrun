package com.learnrun.auth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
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
import java.time.Instant
import java.util.Date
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
 * 자체 JWT 발급·검증(research 4절).
 * 형식: HS256, iss=[ISSUER], sub=userId, [SESSION_CLAIM]=auth_sessions.id, [TOKEN_USE_CLAIM]=access|refresh, exp 필수.
 * token_use가 달라 refresh JWT를 access 자리에, access JWT를 refresh 자리에 쓸 수 없다.
 */
@Service
class JwtService(
    properties: JwtProperties,
    clock: Clock,
) {
    private val accessDecoder: NimbusJwtDecoder
    private val refreshDecoder: NimbusJwtDecoder
    private val signer: MACSigner

    init {
        val key = properties.signingKey.toByteArray(Charsets.UTF_8)
        require(key.size >= MIN_KEY_BYTES) { "learnrun.jwt.signing-key must be at least $MIN_KEY_BYTES bytes" }
        signer = MACSigner(key)
        accessDecoder = decoder(key, clock, TOKEN_USE_ACCESS)
        refreshDecoder = decoder(key, clock, TOKEN_USE_REFRESH)
    }

    fun verify(token: String): AccessTokenClaims = decode(accessDecoder, token)

    /** refresh JWT 서명·만료·용도만 본다. session 폐기·재사용 여부는 SessionService가 DB에서 확인한다. */
    fun verifyRefresh(token: String): AccessTokenClaims = decode(refreshDecoder, token)

    fun issue(
        claims: AccessTokenClaims,
        tokenUse: String,
        issuedAt: Instant,
        ttl: Duration,
    ): String {
        val set =
            JWTClaimsSet
                .Builder()
                .issuer(ISSUER)
                .subject(claims.userId.toString())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(ttl)))
                .claim(SESSION_CLAIM, claims.sessionId.toString())
                .claim(TOKEN_USE_CLAIM, tokenUse)
                .build()
        return SignedJWT(JWSHeader(JWSAlgorithm.HS256), set).apply { sign(signer) }.serialize()
    }

    private fun decode(
        decoder: NimbusJwtDecoder,
        token: String,
    ): AccessTokenClaims {
        val jwt =
            try {
                decoder.decode(token)
            } catch (e: JwtException) {
                throw InvalidAccessTokenException("invalid token")
            }
        if (jwt.expiresAt == null) throw InvalidAccessTokenException("missing exp")
        val userId = jwt.subject.toUuidOrNull() ?: throw InvalidAccessTokenException("invalid sub")
        val sessionId = jwt.getClaimAsString(SESSION_CLAIM).toUuidOrNull() ?: throw InvalidAccessTokenException("invalid sid")
        return AccessTokenClaims(userId, sessionId)
    }

    private fun decoder(
        key: ByteArray,
        clock: Clock,
        tokenUse: String,
    ): NimbusJwtDecoder =
        NimbusJwtDecoder
            .withSecretKey(SecretKeySpec(key, "HmacSHA256"))
            .macAlgorithm(MacAlgorithm.HS256)
            .build()
            .apply {
                val timestamps = JwtTimestampValidator(CLOCK_SKEW).apply { setClock(clock) }
                setJwtValidator(DelegatingOAuth2TokenValidator(timestamps, JwtIssuerValidator(ISSUER), requireTokenUse(tokenUse)))
            }

    private fun requireTokenUse(expected: String): OAuth2TokenValidator<Jwt> =
        OAuth2TokenValidator { jwt ->
            if (jwt.getClaimAsString(TOKEN_USE_CLAIM) == expected) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "unexpected token_use", null))
            }
        }

    private fun String?.toUuidOrNull(): UUID? = this?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    companion object {
        const val ISSUER = "learnrun"
        const val SESSION_CLAIM = "sid"
        const val TOKEN_USE_CLAIM = "token_use"
        const val TOKEN_USE_ACCESS = "access"
        const val TOKEN_USE_REFRESH = "refresh"
        const val MIN_KEY_BYTES = 32
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(30)
    }
}
