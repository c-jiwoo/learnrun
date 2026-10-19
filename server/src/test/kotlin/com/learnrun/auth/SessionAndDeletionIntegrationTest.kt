package com.learnrun.auth

import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.profile.AccountPurgeJob
import com.learnrun.support.EmbeddedPostgresSpringTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** T085: refresh 회전·재사용 감지·로그아웃·계정 삭제·30일 삭제 job을 실제 PostgreSQL(embedded)에서 확인한다. */
class SessionAndDeletionIntegrationTest : EmbeddedPostgresSpringTest() {
    @Autowired
    private lateinit var purgeJob: AccountPurgeJob

    @Test
    fun `refresh는 매번 회전하고 이전 session을 폐기한다`() {
        val first = signedUp()

        val second = json(refresh(first["refreshToken"].asText()))
        val third = refresh(second["refreshToken"].asText())

        assertNotEquals(first["refreshToken"].asText(), second["refreshToken"].asText())
        assertEquals(200, third.response.status)
        val userId = UUID.fromString(first["userId"].asText())
        assertEquals(3, count("auth_sessions", userId))
        assertEquals(
            1,
            jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE user_id = ? AND revoked_at IS NULL", Int::class.java, userId),
        )
        assertEquals(
            1,
            jdbc.queryForObject("SELECT count(DISTINCT family_id) FROM auth_sessions WHERE user_id = ?", Int::class.java, userId),
        )
        // 회전 전 access token은 session이 폐기돼 더는 쓸 수 없다.
        assertEquals(401, profile(first["accessToken"].asText()).response.status)
        assertEquals(200, profile(json(third)["accessToken"].asText()).response.status)
    }

    @Test
    fun `refresh token은 해시만 저장한다`() {
        val pair = signedUp()

        val stored = jdbc.queryForList("SELECT refresh_token_hash FROM auth_sessions", String::class.java)

        assertTrue(stored.none { it == pair["refreshToken"].asText() })
        assertTrue(stored.all { Regex("^[0-9a-f]{64}$").matches(it) })
    }

    @Test
    fun `이미 회전한 refresh token을 다시 쓰면 family 전체를 폐기한다`() {
        val first = signedUp()
        val second = json(refresh(first["refreshToken"].asText()))

        val reuse = refresh(first["refreshToken"].asText())

        assertEquals(401, reuse.response.status)
        assertEquals("REFRESH_REJECTED", errorCode(reuse))
        assertEquals(401, refresh(second["refreshToken"].asText()).response.status)
        assertEquals(401, profile(second["accessToken"].asText()).response.status)
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE revoked_at IS NULL", Int::class.java))
    }

    @Test
    fun `다른 기기의 session family는 재사용 감지에 영향을 받지 않는다`() {
        val subject = "google-two-devices"
        val phone = signedUp(subject = subject)
        val tablet = json(signIn(subject))
        refresh(phone["refreshToken"].asText())

        refresh(phone["refreshToken"].asText())

        assertEquals(200, profile(tablet["accessToken"].asText()).response.status)
    }

    @Test
    fun `만료된 refresh token은 401이다`() {
        val pair = signedUp()
        clock.advance(Duration.ofDays(30).plusSeconds(60))

        assertEquals(401, refresh(pair["refreshToken"].asText()).response.status)
    }

    @Test
    fun `access token 자리에 refresh token을 쓸 수 없다`() {
        val pair = signedUp()

        assertEquals(401, profile(pair["refreshToken"].asText()).response.status)
        assertEquals(401, refresh(pair["accessToken"].asText()).response.status)
    }

    @Test
    fun `로그아웃 뒤 refresh와 access는 401이다`() {
        val pair = signedUp()

        assertEquals(204, call(post("$API/auth/logout"), accessToken = pair["accessToken"].asText()).response.status)

        assertEquals(401, refresh(pair["refreshToken"].asText()).response.status)
        assertEquals(401, profile(pair["accessToken"].asText()).response.status)
    }

    @Test
    fun `삭제 요청은 즉시 DELETION_PENDING·모든 session 폐기·purgeAt 요청+30일이다`() {
        val subject = "google-delete"
        val pair = signedUp(subject = subject)
        val otherDevice = json(signIn(subject))
        val userId = UUID.fromString(pair["userId"].asText())

        val receipt = deleteAccount(pair["accessToken"].asText())

        val row = jdbc.queryForMap("SELECT status, deletion_requested_at, purge_at FROM users WHERE id = ?", userId)
        assertEquals("DELETION_PENDING", row["status"])
        val requestedAt = (row["deletion_requested_at"] as java.sql.Timestamp).toInstant()
        assertEquals(clock.instant(), requestedAt)
        assertEquals(requestedAt.plus(Duration.ofDays(30)), (row["purge_at"] as java.sql.Timestamp).toInstant())
        assertEquals(requestedAt, Instant.parse(receipt["deletionRequestedAt"].asText()))
        assertEquals(
            0,
            jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE user_id = ? AND revoked_at IS NULL", Int::class.java, userId),
        )
        assertEquals(403, profile(otherDevice["accessToken"].asText()).response.status)
        assertEquals(401, refresh(otherDevice["refreshToken"].asText()).response.status)
    }

    @Test
    fun `삭제 대기 중에는 같은 Google 계정의 로그인과 재가입을 거절한다`() {
        val subject = "google-pending"
        deleteAccount(signedUp(subject = subject)["accessToken"].asText())

        val login = signIn(subject)
        val resignup = signIn(subject, signup(nickname = "새계정"))

        assertEquals(403, login.response.status)
        assertEquals("ACCOUNT_DELETION_PENDING", errorCode(login))
        assertEquals(403, resignup.response.status)
        assertEquals(1, count("users"))
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE revoked_at IS NULL", Int::class.java))
    }

    @Test
    fun `삭제 커밋 뒤 AccountDeletionRequested를 한 번 발행한다`() {
        val pair = signedUp()
        val access = pair["accessToken"].asText()

        deleteAccount(access)
        // 차단된 계정은 다시 요청해도 삭제·발행이 일어나지 않는다.
        call(delete("$API/me").header("X-Deletion-Confirmation", "again"), accessToken = access)

        val event = deletionEvents.events.single()
        assertEquals(UUID.fromString(pair["userId"].asText()), event.userId)
        assertEquals(clock.instant(), event.requestedAt)
    }

    @Test
    fun `확인 token이 틀리거나 만료되면 422이고 삭제하지 않는다`() {
        val pair = signedUp()
        val access = pair["accessToken"].asText()
        val token = deletionToken(access)

        val wrong = call(delete("$API/me").header("X-Deletion-Confirmation", token + "x"), accessToken = access)
        clock.advance(Duration.ofMinutes(6))
        val expired = call(delete("$API/me").header("X-Deletion-Confirmation", token), accessToken = access)

        assertEquals(422, wrong.response.status)
        assertEquals("DELETION_CONFIRMATION_INVALID", errorCode(wrong))
        assertEquals(422, expired.response.status)
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM users", String::class.java))
        assertTrue(deletionEvents.events.isEmpty())
    }

    @Test
    fun `다른 계정의 확인 token으로는 삭제할 수 없다`() {
        val mine = signedUp()
        val other = signedUp()
        val otherToken = deletionToken(other["accessToken"].asText())

        val result = call(delete("$API/me").header("X-Deletion-Confirmation", otherToken), accessToken = mine["accessToken"].asText())

        assertEquals(422, result.response.status)
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM users WHERE status = 'ACTIVE'", Int::class.java))
    }

    @Test
    fun `30일 뒤 삭제 job이 개인 데이터를 지우고 그 뒤에는 같은 Google 계정으로 다시 가입할 수 있다`() {
        val subject = "google-purge"
        val pair = signedUp(subject = subject, signup = signup(trainingAgreed = true))
        val userId = UUID.fromString(pair["userId"].asText())
        deleteAccount(pair["accessToken"].asText())

        clock.advance(Duration.ofDays(30).minusSeconds(1))
        assertEquals(0, purgeJob.purgeDue())
        assertEquals(1, count("users", userId))

        clock.advance(Duration.ofSeconds(1))
        assertEquals(1, purgeJob.purgeDue())

        listOf("users", "user_profiles", "consent_records", "auth_sessions", "deletion_challenges").forEach {
            assertEquals(0, count(it, userId), it)
        }
        val again = signIn(subject, signup())
        assertEquals(200, again.response.status)
        assertNotEquals(userId.toString(), json(again)["userId"].asText())
    }

    @Test
    fun `삭제 job은 대기 중이 아닌 계정과 기한 전 계정을 지우지 않는다`() {
        val active = signedUp()
        val pending = signedUp()
        deleteAccount(pending["accessToken"].asText())
        clock.advance(Duration.ofDays(10))

        assertEquals(0, purgeJob.purgeDue())
        assertEquals(2, count("users"))
        assertEquals(
            "ACTIVE",
            jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String::class.java, UUID.fromString(active["userId"].asText())),
        )
    }

    private fun profile(accessToken: String): MvcResult = call(get("$API/me/profile"), accessToken = accessToken)

    private fun deletionToken(accessToken: String): String =
        json(call(post("$API/me/deletion-challenges"), accessToken = accessToken))["confirmationToken"].asText()

    private fun deleteAccount(accessToken: String): JsonNode {
        val result = call(delete("$API/me").header("X-Deletion-Confirmation", deletionToken(accessToken)), accessToken = accessToken)
        check(result.response.status == 202) { result.response.contentAsString }
        return json(result)
    }
}
