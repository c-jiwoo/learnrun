package com.learnrun.auth

import com.learnrun.shared.error.ApiException
import com.nimbusds.jose.JOSEException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.jwk.source.JWKSourceBuilder
import com.nimbusds.jose.proc.BadJOSEException
import com.nimbusds.jose.proc.JWSVerificationKeySelector
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.proc.DefaultJWTProcessor
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.net.URI
import java.text.ParseException
import java.time.Clock
import java.time.Duration

@ConfigurationProperties("learnrun.google")
data class GoogleProperties(
    // 앱의 OAuth client id 목록. ID token aud가 이 중 하나여야 한다.
    val clientIds: List<String> = emptyList(),
)

/** Google 서명 공개키 공급. 테스트는 직접 만든 RSA 키로 바꾼다. */
fun interface GoogleKeySource {
    fun jwkSource(): JWKSource<SecurityContext>
}

/** Google JWKS endpoint에서 공개키를 받아 캐시한다. 첫 검증 때 처음 호출한다. */
@Component
class GoogleJwksKeySource : GoogleKeySource {
    private val source: JWKSource<SecurityContext> by lazy {
        JWKSourceBuilder.create<SecurityContext>(URI(JWKS_URL).toURL()).retrying(true).build()
    }

    override fun jwkSource(): JWKSource<SecurityContext> = source

    companion object {
        const val JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs"
    }
}

data class GoogleIdentity(
    val subject: String,
    val nonce: String,
) {
    override fun toString(): String = "GoogleIdentity(subject=$subject, nonce=***)"
}

class GoogleTokenInvalidException :
    ApiException(HttpStatus.UNAUTHORIZED, AuthErrorCodes.GOOGLE_TOKEN_INVALID, "Google 로그인 정보를 확인하지 못했어요. 다시 로그인해 주세요.")

/**
 * Google ID token의 서명(RS256)·issuer·audience·expiry를 검사한다(research 4절, Google 서버 검증 지침).
 * challenge nonce 대조는 [AuthChallengeService]가 한다. 여기서는 nonce가 있는지만 본다.
 */
@Component
class GoogleIdTokenVerifier(
    keys: GoogleKeySource,
    private val properties: GoogleProperties,
    private val clock: Clock,
) {
    private val processor =
        DefaultJWTProcessor<SecurityContext>().apply {
            jwsKeySelector = JWSVerificationKeySelector(JWSAlgorithm.RS256, keys.jwkSource())
            // exp는 주입한 Clock으로 직접 검사한다.
            setJWTClaimsSetVerifier { _, _ -> }
        }

    fun verify(idToken: String): GoogleIdentity {
        val claims =
            try {
                processor.process(idToken, null)
            } catch (e: ParseException) {
                throw GoogleTokenInvalidException()
            } catch (e: BadJOSEException) {
                throw GoogleTokenInvalidException()
            } catch (e: JOSEException) {
                throw GoogleTokenInvalidException()
            }
        val now = clock.instant()
        val expiresAt = claims.expirationTime?.toInstant() ?: throw GoogleTokenInvalidException()
        val valid =
            claims.issuer in ISSUERS &&
                claims.audience.orEmpty().any { it in properties.clientIds } &&
                now.isBefore(expiresAt.plus(CLOCK_SKEW)) &&
                claims.issueTime?.toInstant()?.let { !it.isAfter(now.plus(CLOCK_SKEW)) } != false
        val subject = claims.subject
        val nonce = claims.getClaim("nonce") as? String
        if (!valid || subject.isNullOrBlank() || nonce.isNullOrEmpty()) throw GoogleTokenInvalidException()
        return GoogleIdentity(subject, nonce)
    }

    companion object {
        val ISSUERS = setOf("accounts.google.com", "https://accounts.google.com")
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(30)
    }
}
