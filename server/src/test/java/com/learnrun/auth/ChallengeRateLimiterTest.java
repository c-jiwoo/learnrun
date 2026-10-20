package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengeRateLimiterTest {
  private final MutableClock clock = new MutableClock(Instant.parse("2026-11-02T03:00:00Z"));
  private final ChallengeRateLimiter limiter = new ChallengeRateLimiter(clock, 3, 6);

  @Test
  @DisplayName("용량만큼 받은 뒤에는 RATE_LIMITED이고 토큰 하나가 찰 때까지의 대기 시간을 준다")
  void rateLimitedAfterCapacity() {
    acquireTimes(3, "10.0.0.1");

    RateLimitedException error =
        assertThrows(RateLimitedException.class, () -> limiter.acquire("10.0.0.1"));

    assertEquals("RATE_LIMITED", error.getCode());
    assertEquals(429, error.getStatus().value());
    // 분당 6개라 10초마다 하나 찬다.
    assertEquals(Duration.ofSeconds(10), error.getRetryAfter());
  }

  @Test
  @DisplayName("시간이 지나면 다시 채워지고 용량을 넘지 않는다")
  void refillsOverTimeUpToCapacity() {
    acquireTimes(3, "10.0.0.1");
    clock.advance(Duration.ofSeconds(10));
    limiter.acquire("10.0.0.1");
    assertThrows(RateLimitedException.class, () -> limiter.acquire("10.0.0.1"));

    clock.advance(Duration.ofHours(1));
    acquireTimes(3, "10.0.0.1");
    assertThrows(RateLimitedException.class, () -> limiter.acquire("10.0.0.1"));
  }

  @Test
  @DisplayName("주소마다 따로 센다")
  void countsPerAddress() {
    acquireTimes(3, "10.0.0.1");

    limiter.acquire("10.0.0.2");
  }

  private void acquireTimes(int times, String key) {
    for (int i = 0; i < times; i++) {
      limiter.acquire(key);
    }
  }
}
