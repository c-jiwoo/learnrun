package com.learnrun.support

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.auth.ChallengeRateLimiter
import com.learnrun.auth.GoogleKeySource
import com.learnrun.shared.event.AccountDeletionRequested
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.transaction.event.TransactionalEventListener
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** 테스트가 시각을 옮길 수 있는 Clock. */
class MutableClock(
    @Volatile var now: Instant,
) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = now

    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

/** 외부 호출 없이 Google ID token을 흉내 낸다. 직접 만든 RSA 키로 서명하고 그 공개키를 [GoogleKeySource]로 준다. */
object TestGoogleTokens {
    const val CLIENT_ID = "test-client-id.apps.googleusercontent.com"
    const val ISSUER = "https://accounts.google.com"

    val key: RSAKey = RSAKeyGenerator(2048).keyID("test-google-key").generate()
    val otherKey: RSAKey = RSAKeyGenerator(2048).keyID("test-google-key").generate()

    val keySource = GoogleKeySource { ImmutableJWKSet(JWKSet(key.toPublicJWK())) }

    fun idToken(
        subject: String,
        nonce: String?,
        issuedAt: Instant,
        ttl: Duration = Duration.ofHours(1),
        audience: String = CLIENT_ID,
        issuer: String = ISSUER,
        signingKey: RSAKey = key,
    ): String {
        val claims =
            JWTClaimsSet
                .Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(audience)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(ttl)))
                .apply { if (nonce != null) claim("nonce", nonce) }
                .build()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.keyID).build(), claims)
        jwt.sign(RSASSASigner(signingKey))
        return jwt.serialize()
    }
}

/** 커밋 뒤 전달된 계정 삭제 이벤트를 모은다. */
class DeletionEventCollector {
    val events = CopyOnWriteArrayList<AccountDeletionRequested>()

    @TransactionalEventListener
    fun on(event: AccountDeletionRequested) {
        events += event
    }
}

@TestConfiguration(proxyBeanMethods = false)
class AuthTestConfig {
    @Bean
    @Primary
    fun testClock(): MutableClock = MutableClock(EmbeddedPostgresSpringTest.START)

    @Bean
    @Primary
    fun testGoogleKeySource(): GoogleKeySource = TestGoogleTokens.keySource

    @Bean
    fun deletionEventCollector(): DeletionEventCollector = DeletionEventCollector()
}

/**
 * Docker 없이 embedded PostgreSQL 16 위에서 앱 전체를 띄운다. 인증·계정 흐름을 실제 DB로 확인하는 테스트 기반.
 * 시각은 [MutableClock]으로 고정해서 시작한다. 요청·응답은 openapi.yaml과 대조한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestConfig::class)
abstract class EmbeddedPostgresSpringTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    @Autowired
    protected lateinit var objectMapper: ObjectMapper

    @Autowired
    protected lateinit var clock: MutableClock

    @Autowired
    protected lateinit var deletionEvents: DeletionEventCollector

    @Autowired
    private lateinit var challengeLimiter: ChallengeRateLimiter

    protected val contract: OpenApiContractValidator = OpenApiContractValidator.shared

    @BeforeEach
    fun resetState() {
        jdbc.execute("DELETE FROM users")
        jdbc.execute("DELETE FROM auth_challenges")
        clock.now = START
        deletionEvents.events.clear()
        challengeLimiter.clear()
    }

    /** 서울 2026-11-02(월) 12:00. */
    protected val today: LocalDate = LocalDate.of(2026, 11, 2)

    protected fun call(
        builder: MockHttpServletRequestBuilder,
        body: Any? = null,
        accessToken: String? = null,
        checkRequest: Boolean = true,
    ): MvcResult {
        accessToken?.let { builder.header("Authorization", "Bearer $it") }
        body?.let {
            builder.contentType(MediaType.APPLICATION_JSON).content(if (it is String) it else objectMapper.writeValueAsString(it))
        }
        val result = mockMvc.perform(builder).andReturn()
        if (checkRequest) contract.assertValid(result) else contract.assertValidResponse(result)
        return result
    }

    protected fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    protected fun errorCode(result: MvcResult): String = json(result)["error"]["code"].asText()

    protected fun createChallenge(): JsonNode = json(call(MockMvcRequestBuilders.post("$API/auth/challenges")))

    protected fun signup(
        nickname: String = "러너",
        birthDate: String = "1990-03-07",
        aiAgreed: Boolean = true,
        trainingAgreed: Boolean = false,
        aiVersion: String = "1.0.0",
    ): Map<String, Any> =
        mapOf(
            "nickname" to nickname,
            "birthDate" to birthDate,
            "consents" to
                listOf(
                    mapOf("kind" to "AI_FEEDBACK", "textVersion" to aiVersion, "agreed" to aiAgreed),
                    mapOf("kind" to "TRAINING", "textVersion" to "1.0.0", "agreed" to trainingAgreed),
                ),
        )

    /** challenge를 받고 그 nonce로 서명한 ID token으로 `/auth/google`을 부른다. */
    protected fun signIn(
        subject: String,
        signup: Map<String, Any>? = null,
        challenge: JsonNode = createChallenge(),
        idToken: String = TestGoogleTokens.idToken(subject, challenge["nonce"].asText(), clock.instant()),
    ): MvcResult {
        val body =
            buildMap {
                put("challengeId", challenge["challengeId"].asText())
                put("idToken", idToken)
                signup?.let { put("signup", it) }
            }
        return call(MockMvcRequestBuilders.post("$API/auth/google"), body)
    }

    /** 가입해서 TokenPair를 돌려준다. */
    protected fun signedUp(
        subject: String = "google-" + UUID.randomUUID(),
        signup: Map<String, Any> = signup(),
    ): JsonNode {
        val result = signIn(subject, signup)
        check(result.response.status == 200) { result.response.contentAsString }
        return json(result)
    }

    protected fun refresh(refreshToken: String): MvcResult =
        call(MockMvcRequestBuilders.post("$API/auth/refresh"), mapOf("refreshToken" to refreshToken))

    protected fun count(
        table: String,
        userId: UUID? = null,
    ): Int =
        if (userId == null) {
            jdbc.queryForObject("SELECT count(*) FROM $table", Int::class.java)!!
        } else {
            jdbc.queryForObject(
                "SELECT count(*) FROM $table WHERE ${if (table == "users") "id" else "user_id"} = ?",
                Int::class.java,
                userId,
            )!!
        }

    companion object {
        const val API = "/api/v1"
        val START: Instant = Instant.parse("2026-11-02T03:00:00Z")

        private val database: DriverManagerDataSource by lazy { EmbeddedPostgresSupport.newDatabase() as DriverManagerDataSource }

        @JvmStatic
        @DynamicPropertySource
        fun datasource(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { database.url }
            registry.add("spring.datasource.username") { database.username }
            registry.add("spring.datasource.password") { database.password }
        }
    }
}
