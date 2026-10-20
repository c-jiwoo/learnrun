package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.support.TestTokens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtServiceTest {
  private final Instant now = Instant.parse("2026-10-19T00:00:00Z");
  private final JwtService service =
      new JwtService(new JwtProperties(TestTokens.SIGNING_KEY), Clock.fixed(now, ZoneOffset.UTC));
  private final UUID userId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();

  @Test
  @DisplayName("서명·발급자·만료·sid가 맞는 access token을 받는다")
  void acceptsValidToken() {
    AccessTokenClaims claims = service.verify(TestTokens.access(userId, sessionId, now));

    assertEquals(new AccessTokenClaims(userId, sessionId), claims);
  }

  @Test
  @DisplayName("다른 키·만료·발급자·용도가 다른 token은 거절한다")
  void rejectsInvalidTokens() {
    String otherKey = "another-signing-key-0123456789abcdef-0123456789";
    List<String> cases =
        List.of(
            token(
                now,
                Duration.ofMinutes(15),
                otherKey,
                JwtService.TOKEN_USE_ACCESS,
                JwtService.ISSUER,
                true),
            TestTokens.access(userId, sessionId, now.minus(Duration.ofMinutes(20))),
            token(
                now,
                Duration.ofMinutes(15),
                TestTokens.SIGNING_KEY,
                JwtService.TOKEN_USE_ACCESS,
                "someone-else",
                true),
            token(
                now,
                Duration.ofMinutes(15),
                TestTokens.SIGNING_KEY,
                "refresh",
                JwtService.ISSUER,
                true),
            token(
                now, Duration.ofMinutes(15), TestTokens.SIGNING_KEY, null, JwtService.ISSUER, true),
            token(
                now,
                Duration.ofMinutes(15),
                TestTokens.SIGNING_KEY,
                JwtService.TOKEN_USE_ACCESS,
                JwtService.ISSUER,
                false),
            "not-a-jwt");

    cases.forEach(
        token -> assertThrows(InvalidAccessTokenException.class, () -> service.verify(token)));
  }

  @Test
  @DisplayName("32바이트보다 짧은 서명 키로는 시작하지 않는다")
  void rejectsShortKey() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new JwtService(new JwtProperties("short-key"), Clock.systemUTC()));
  }

  private String token(
      Instant issuedAt,
      Duration ttl,
      String key,
      String tokenUse,
      String issuer,
      boolean includeSession) {
    return TestTokens.access(
        userId, sessionId, issuedAt, ttl, key, tokenUse, issuer, includeSession);
  }
}
