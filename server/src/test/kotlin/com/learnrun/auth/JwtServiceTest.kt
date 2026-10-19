package com.learnrun.auth

import com.learnrun.support.TestTokens
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JwtServiceTest {
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val service = JwtService(JwtProperties(TestTokens.SIGNING_KEY), Clock.fixed(now, ZoneOffset.UTC))
    private val userId = UUID.randomUUID()
    private val sessionId = UUID.randomUUID()

    @Test
    fun `서명·발급자·만료·sid가 맞는 access token을 받는다`() {
        val claims = service.verify(TestTokens.access(userId, sessionId, issuedAt = now))

        assertEquals(AccessTokenClaims(userId, sessionId), claims)
    }

    @Test
    fun `다른 키·만료·발급자·용도가 다른 token은 거절한다`() {
        val otherKey = "another-signing-key-0123456789abcdef-0123456789"
        val cases =
            listOf(
                TestTokens.access(userId, sessionId, issuedAt = now, key = otherKey),
                TestTokens.access(userId, sessionId, issuedAt = now.minus(Duration.ofMinutes(20))),
                TestTokens.access(userId, sessionId, issuedAt = now, issuer = "someone-else"),
                TestTokens.access(userId, sessionId, issuedAt = now, tokenUse = "refresh"),
                TestTokens.access(userId, sessionId, issuedAt = now, tokenUse = null),
                TestTokens.access(userId, sessionId, issuedAt = now, includeSession = false),
                "not-a-jwt",
            )

        cases.forEach { token -> assertFailsWith<InvalidAccessTokenException> { service.verify(token) } }
    }

    @Test
    fun `32바이트보다 짧은 서명 키로는 시작하지 않는다`() {
        assertFailsWith<IllegalArgumentException> { JwtService(JwtProperties("short-key"), Clock.systemUTC()) }
    }
}
