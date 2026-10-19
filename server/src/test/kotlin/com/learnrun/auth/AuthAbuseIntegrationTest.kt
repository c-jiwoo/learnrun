package com.learnrun.auth

import com.learnrun.profile.AccountPurgeJob
import com.learnrun.support.EmbeddedPostgresSpringTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Duration
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** challenge 발급 제한·만료 정리 위치, 같은 subject 동시 가입을 실제 PostgreSQL(embedded)에서 확인한다. */
class AuthAbuseIntegrationTest : EmbeddedPostgresSpringTest() {
    @Autowired
    private lateinit var purgeJob: AccountPurgeJob

    @Autowired
    private lateinit var dataSource: DataSource

    private fun challengeFrom(address: String) =
        call(
            MockMvcRequestBuilders.post("$API/auth/challenges").with { request ->
                request.remoteAddr = address
                request
            },
        )

    @Test
    fun `같은 주소에서 challenge를 너무 자주 받으면 429 RATE_LIMITED와 Retry-After를 준다`() {
        repeat(ChallengeRateLimiter.DEFAULT_CAPACITY) { assertEquals(201, challengeFrom("203.0.113.7").response.status) }

        val limited = challengeFrom("203.0.113.7")

        assertEquals(429, limited.response.status)
        assertEquals("RATE_LIMITED", errorCode(limited))
        assertNotNull(limited.response.getHeader("Retry-After")?.toLongOrNull())
        // 다른 주소는 막지 않는다.
        assertEquals(201, challengeFrom("203.0.113.8").response.status)
    }

    @Test
    fun `challenge 발급은 만료 행을 지우지 않고 정리는 AccountPurgeJob이 한다`() {
        createChallenge()
        clock.advance(AuthChallengeService.TTL.plusMinutes(1))

        createChallenge()
        assertEquals(2, count("auth_challenges"))

        purgeJob.purgeDue()
        assertEquals(1, count("auth_challenges"))
    }

    @Test
    fun `같은 subject 가입이 겹쳐 유니크 제약에 걸리면 500 대신 먼저 만든 계정으로 로그인한다`() {
        val subject = "google-race"
        val challenge = createChallenge()
        val winner = UUID.randomUUID()
        val executor = Executors.newSingleThreadExecutor()
        // 먼저 온 가입 요청이 users 행을 넣고 아직 커밋하지 않은 상태를 만든다.
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            connection
                .prepareStatement(
                    """
                    INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
                    VALUES (?, 'GOOGLE', ?, '먼저온러너', ?, 'ACTIVE', ?, ?, '0123456789abcdef')
                    """.trimIndent(),
                ).use { statement ->
                    val now = clock.instant().atOffset(ZoneOffset.UTC)
                    statement.setObject(1, winner)
                    statement.setString(2, subject)
                    statement.setObject(3, now)
                    statement.setObject(4, now)
                    statement.setObject(5, today)
                    statement.executeUpdate()
                }
            connection
                .prepareStatement("INSERT INTO user_profiles (user_id, updated_at) VALUES (?, now())")
                .use { statement ->
                    statement.setObject(1, winner)
                    statement.executeUpdate()
                }
            val late = executor.submit<org.springframework.test.web.servlet.MvcResult> { signIn(subject, signup(), challenge = challenge) }
            // 늦은 요청이 같은 subject insert에서 기다리게 둔다.
            Thread.sleep(Duration.ofMillis(500))
            connection.commit()

            val result = late.get(30, TimeUnit.SECONDS)
            assertEquals(200, result.response.status, result.response.contentAsString)
            assertEquals(winner.toString(), json(result)["userId"].asText())
        }
        executor.shutdown()
        assertEquals(1, count("users"))
        // 늦은 요청의 동의 행은 남기지 않는다(롤백 없이 로그인 흐름으로 끝난다).
        assertEquals(0, count("consent_records"))
    }
}
