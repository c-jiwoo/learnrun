package com.learnrun.admin.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.auth.InvalidAccessTokenException;
import com.learnrun.auth.JwtProperties;
import com.learnrun.auth.JwtService;
import com.learnrun.support.TestTokens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 016 T007: 운영자 토큰과 앱 토큰은 서로의 자리에서 거절된다. */
class OperatorTokenServiceTest {
  private final Instant now = Instant.parse("2026-11-02T03:00:00Z");
  private final JwtProperties properties = new JwtProperties(TestTokens.SIGNING_KEY);
  private final OperatorTokenService operators =
      new OperatorTokenService(properties, Clock.fixed(now, ZoneOffset.UTC));
  private final JwtService app = new JwtService(properties, Clock.fixed(now, ZoneOffset.UTC));
  private final OperatorClaims claims =
      new OperatorClaims("subject-hash", UUID.randomUUID(), now.plus(Duration.ofHours(8)));

  @Test
  void 발급한_토큰을_검증한다() {
    assertEquals(claims, operators.verify(operators.issue(claims, now)));
  }

  @Test
  void 운영자_토큰은_앱_access_refresh_자리에서_거절된다() {
    String token = operators.issue(claims, now);

    assertThrows(InvalidAccessTokenException.class, () -> app.verify(token));
    assertThrows(InvalidAccessTokenException.class, () -> app.verifyRefresh(token));
  }

  @Test
  void 앱_access_token은_운영자_자리에서_거절된다() {
    String access = TestTokens.access(UUID.randomUUID(), UUID.randomUUID(), now);

    assertThrows(InvalidAccessTokenException.class, () -> operators.verify(access));
  }

  @Test
  void 만료된_토큰은_거절된다() {
    OperatorTokenService later =
        new OperatorTokenService(
            properties, Clock.fixed(now.plus(Duration.ofHours(8)).plusSeconds(31), ZoneOffset.UTC));

    assertThrows(
        InvalidAccessTokenException.class, () -> later.verify(operators.issue(claims, now)));
  }
}
