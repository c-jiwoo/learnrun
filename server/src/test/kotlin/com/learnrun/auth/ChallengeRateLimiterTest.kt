package com.learnrun.auth

import com.learnrun.support.MutableClock
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChallengeRateLimiterTest {
    private val clock = MutableClock(Instant.parse("2026-11-02T03:00:00Z"))
    private val limiter = ChallengeRateLimiter(clock, capacity = 3, refillPerMinute = 6)

    @Test
    fun `용량만큼 받은 뒤에는 RATE_LIMITED이고 토큰 하나가 찰 때까지의 대기 시간을 준다`() {
        repeat(3) { limiter.acquire("10.0.0.1") }

        val error = assertFailsWith<RateLimitedException> { limiter.acquire("10.0.0.1") }

        assertEquals("RATE_LIMITED", error.code)
        assertEquals(429, error.status.value())
        // 분당 6개라 10초마다 하나 찬다.
        assertEquals(Duration.ofSeconds(10), error.retryAfter)
    }

    @Test
    fun `시간이 지나면 다시 채워지고 용량을 넘지 않는다`() {
        repeat(3) { limiter.acquire("10.0.0.1") }
        clock.advance(Duration.ofSeconds(10))
        limiter.acquire("10.0.0.1")
        assertFailsWith<RateLimitedException> { limiter.acquire("10.0.0.1") }

        clock.advance(Duration.ofHours(1))
        repeat(3) { limiter.acquire("10.0.0.1") }
        assertFailsWith<RateLimitedException> { limiter.acquire("10.0.0.1") }
    }

    @Test
    fun `주소마다 따로 센다`() {
        repeat(3) { limiter.acquire("10.0.0.1") }

        limiter.acquire("10.0.0.2")
    }
}
