package com.learnrun.support

import com.learnrun.auth.JwtService
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID

/** 테스트용 access JWT. 발급(US1 T090)이 생기기 전까지 JwtService 형식대로 직접 서명한다. */
object TestTokens {
    const val SIGNING_KEY = "test-signing-key-0123456789abcdef-0123456789abcdef"

    fun access(
        userId: UUID,
        sessionId: UUID,
        issuedAt: Instant = Instant.now(),
        ttl: Duration = Duration.ofMinutes(15),
        key: String = SIGNING_KEY,
        tokenUse: String? = JwtService.TOKEN_USE_ACCESS,
        issuer: String = JwtService.ISSUER,
        includeSession: Boolean = true,
    ): String {
        val claims =
            JWTClaimsSet
                .Builder()
                .issuer(issuer)
                .subject(userId.toString())
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(ttl)))
                .apply {
                    if (includeSession) claim(JwtService.SESSION_CLAIM, sessionId.toString())
                    if (tokenUse != null) claim(JwtService.TOKEN_USE_CLAIM, tokenUse)
                }.build()
        val jwt = SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims)
        jwt.sign(MACSigner(key.toByteArray(Charsets.UTF_8)))
        return jwt.serialize()
    }
}
