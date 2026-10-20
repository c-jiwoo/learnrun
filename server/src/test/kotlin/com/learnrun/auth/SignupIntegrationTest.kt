package com.learnrun.auth

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import com.learnrun.support.EmbeddedPostgresSpringTest
import com.learnrun.support.TestGoogleTokens
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** T084: 가입·로그인을 실제 PostgreSQL(embedded)에서 확인한다. 시각은 서울 2026-11-02 12:00으로 고정한다. */
class SignupIntegrationTest : EmbeddedPostgresSpringTest() {
    @Test
    fun `만 14세 미만이면 422이고 users·consent_records 행을 만들지 않는다`() {
        val result = signIn("google-young", signup("러너", "2012-11-03", true, false, "1.0.0"))

        assertEquals(422, result.response.status)
        assertEquals("AGE_RESTRICTED", errorCode(result))
        assertEquals(0, count("users"))
        assertEquals(0, count("consent_records"))
        assertEquals(0, count("user_profiles"))
    }

    @Test
    fun `만 14세가 되는 날은 서울 날짜로 계산해 가입할 수 있다`() {
        // UTC로는 11-01이지만 서울은 11-02 00:30이다.
        clock.now = Instant.parse("2026-11-01T15:30:00Z")

        val pair = signedUp("google-" + UUID.randomUUID(), signup("러너", "2012-11-02", true, false, "1.0.0"))

        val row =
            jdbc.queryForMap("SELECT age_verified_at, age_verified_on FROM users WHERE id = ?", UUID.fromString(pair["userId"].asText()))
        assertEquals(LocalDate.of(2026, 11, 2), (row["age_verified_on"] as java.sql.Date).toLocalDate())
        assertEquals(clock.instant(), (row["age_verified_at"] as java.sql.Timestamp).toInstant())
    }

    @Test
    fun `생년월일 원문은 DB와 로그에 남지 않는다`() {
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        root.addAppender(appender)
        try {
            signedUp("google-" + UUID.randomUUID(), signup("러너", "1990-03-07", true, false, "1.0.0"))
            // 일부러 실패하는 요청도 로그에 원문을 남기지 않는다.
            signIn("google-young", signup("러너", "2012-11-03", true, false, "1.0.0"))
        } finally {
            root.detachAppender(appender)
        }

        val needles = listOf("1990-03-07", "19900307", "2012-11-03", "20121103")
        val logs =
            appender.list.joinToString("\n") { event ->
                event.formattedMessage + (event.throwableProxy?.let { ThrowableProxyUtil.asString(it) } ?: "")
            }
        needles.forEach { assertFalse(it in logs, "로그에 생년월일 원문 $it 이 있다") }

        val tables =
            jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String::class.java,
            )
        tables.forEach { table ->
            val rows = jdbc.queryForList("SELECT t::text FROM \"$table\" t", String::class.java)
            rows.forEach { row -> needles.forEach { assertFalse(it in row, "$table 행에 생년월일 원문이 있다: $row") } }
        }
    }

    @Test
    fun `User·Profile·AI_FEEDBACK 동의를 함께 만든다`() {
        val pair = signedUp("google-" + UUID.randomUUID(), signup("러너", "1990-03-07", true, false, "1.0.0"))
        val userId = UUID.fromString(pair["userId"].asText())

        assertEquals(1, count("users", userId))
        assertEquals(1, count("user_profiles", userId))
        val consents =
            jdbc.queryForList(
                "SELECT kind, text_version, agreed_at, server_received_at FROM consent_records WHERE user_id = ?",
                userId,
            )
        assertEquals(listOf("AI_FEEDBACK"), consents.map { it["kind"] })
        assertEquals("1.0.0", consents.single()["text_version"])
        val createdAt = jdbc.queryForObject("SELECT created_at FROM users WHERE id = ?", OffsetDateTime::class.java, userId)!!
        assertEquals(clock.instant(), createdAt.toInstant())
    }

    @Test
    fun `TRAINING에 동의하면 동의 행을 하나 더 만든다`() {
        val pair = signedUp("google-" + UUID.randomUUID(), signup("러너", "1990-03-07", true, true, "1.0.0"))

        val kinds =
            jdbc.queryForList(
                "SELECT kind FROM consent_records WHERE user_id = ? ORDER BY kind",
                String::class.java,
                UUID.fromString(pair["userId"].asText()),
            )
        assertEquals(listOf("AI_FEEDBACK", "TRAINING"), kinds)
    }

    @Test
    fun `AI 피드백 동의가 없으면 계정을 만들지 않는다`() {
        val result = signIn("google-no-ai", signup("러너", "1990-03-07", false, false, "1.0.0"))

        assertEquals(422, result.response.status)
        assertEquals("CONSENT_REQUIRED", errorCode(result))
        assertEquals(0, count("users"))
        assertEquals(0, count("consent_records"))
    }

    @Test
    fun `현재 문구가 아닌 버전에 동의하면 409이고 계정을 만들지 않는다`() {
        val result = signIn("google-old", signup("러너", "1990-03-07", true, false, "0.9.0"))

        assertEquals(409, result.response.status)
        assertEquals("CONSENT_VERSION_CHANGED", errorCode(result))
        assertEquals(0, count("users"))
    }

    @Test
    fun `같은 Google subject는 새로 만들지 않고 로그인한다`() {
        val first = signedUp("google-same")

        val second = signIn("google-same", signup("다른이름", "1990-03-07", true, false, "1.0.0"))

        assertEquals(200, second.response.status)
        assertEquals(first["userId"].asText(), json(second)["userId"].asText())
        assertEquals(1, count("users"))
        assertEquals("러너", jdbc.queryForObject("SELECT nickname FROM users", String::class.java))
        assertEquals(1, count("consent_records"))
    }

    @Test
    fun `같은 계정의 accountHint는 로그인마다 같고 DB 값과 같다`() {
        val first = signedUp("google-hint")
        val second = json(signIn("google-hint"))
        val other = signedUp("google-other")

        assertEquals(first["accountHint"].asText(), second["accountHint"].asText())
        assertEquals(
            jdbc.queryForObject("SELECT account_hint FROM users WHERE provider_subject = 'google-hint'", String::class.java),
            first["accountHint"].asText(),
        )
        assertNotEquals(first["accountHint"].asText(), other["accountHint"].asText())
    }

    @Test
    fun `닉네임은 공백을 정리하고 NFC로 저장한다`() {
        val decomposed = java.text.Normalizer.normalize("러너", java.text.Normalizer.Form.NFD)

        val pair = signedUp("google-" + UUID.randomUUID(), signup("  $decomposed   킴 ", "1990-03-07", true, false, "1.0.0"))

        val stored =
            jdbc.queryForObject(
                "SELECT nickname FROM users WHERE id = ?",
                String::class.java,
                UUID.fromString(pair["userId"].asText()),
            )
        assertEquals("러너 킴", stored)
    }

    @Test
    fun `정리한 닉네임이 2자 미만이면 400이다`() {
        val result = signIn("google-short", signup(" 가  ", "1990-03-07", true, false, "1.0.0"))

        assertEquals(400, result.response.status)
        assertEquals(0, count("users"))
    }

    @Test
    fun `SIGNUP_REQUIRED 뒤 같은 challenge로 가입을 이어 갈 수 있고 성공한 challenge는 다시 쓸 수 없다`() {
        val challenge = createChallenge()
        val idToken = TestGoogleTokens.idToken("google-retry", challenge["nonce"].asText(), clock.instant())
        assertEquals(409, signIn("google-retry", null, challenge, idToken).response.status)

        assertEquals(200, signIn("google-retry", signup(), challenge, idToken).response.status)
        val replay = signIn("google-retry", null, challenge, idToken)

        assertEquals(401, replay.response.status)
        assertEquals("AUTH_CHALLENGE_INVALID", errorCode(replay))
    }

    @Test
    fun `만료된 challenge는 401이다`() {
        val challenge = createChallenge()
        clock.advance(java.time.Duration.ofMinutes(11))

        val result = signIn("google-late", signup(), challenge)

        assertEquals(401, result.response.status)
        assertEquals("AUTH_CHALLENGE_INVALID", errorCode(result))
    }

    @Test
    fun `nonce·audience·issuer·서명·만료가 맞지 않는 ID token은 401이다`() {
        val now = clock.instant()
        val cases =
            mapOf(
                "nonce" to { nonce: String -> TestGoogleTokens.idToken("google-bad", nonce + "x", now) },
                "audience" to
                    { nonce: String ->
                        TestGoogleTokens.idToken(
                            "google-bad",
                            nonce,
                            now,
                            Duration.ofHours(1),
                            "other-client",
                            TestGoogleTokens.ISSUER,
                            TestGoogleTokens.key,
                        )
                    },
                "issuer" to
                    { nonce: String ->
                        TestGoogleTokens.idToken(
                            "google-bad",
                            nonce,
                            now,
                            Duration.ofHours(1),
                            TestGoogleTokens.CLIENT_ID,
                            "https://evil.example",
                            TestGoogleTokens.key,
                        )
                    },
                "signature" to
                    { nonce: String ->
                        TestGoogleTokens.idToken(
                            "google-bad",
                            nonce,
                            now,
                            Duration.ofHours(1),
                            TestGoogleTokens.CLIENT_ID,
                            TestGoogleTokens.ISSUER,
                            TestGoogleTokens.otherKey,
                        )
                    },
                "expiry" to { nonce: String -> TestGoogleTokens.idToken("google-bad", nonce, now.minusSeconds(7200)) },
            )
        cases.forEach { (name, token) ->
            val challenge = createChallenge()
            val result = signIn("google-bad", signup(), challenge, token(challenge["nonce"].asText()))
            assertEquals(401, result.response.status, name)
            assertTrue(errorCode(result) in setOf("GOOGLE_TOKEN_INVALID", "AUTH_CHALLENGE_INVALID"), name)
        }
        assertEquals(0, count("users"))
    }
}
