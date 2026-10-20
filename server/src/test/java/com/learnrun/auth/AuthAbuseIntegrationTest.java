package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.TestGoogleTokens;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** challenge 발급 제한·만료 정리 위치, 같은 subject 동시 가입을 실제 PostgreSQL(embedded)에서 확인한다. */
class AuthAbuseIntegrationTest extends EmbeddedPostgresSpringTest {
  @Autowired private AccountPurgeJob purgeJob;

  @Autowired private DataSource dataSource;

  private MvcResult challengeFrom(String address) {
    return call(
        MockMvcRequestBuilders.post(API + "/auth/challenges")
            .with(
                request -> {
                  request.setRemoteAddr(address);
                  return request;
                }),
        null,
        null,
        true);
  }

  @Test
  @DisplayName("같은 주소에서 challenge를 너무 자주 받으면 429 RATE_LIMITED와 Retry-After를 준다")
  void rateLimitedPerAddress() {
    for (int i = 0; i < ChallengeRateLimiter.DEFAULT_CAPACITY; i++) {
      assertEquals(201, challengeFrom("203.0.113.7").getResponse().getStatus());
    }

    MvcResult limited = challengeFrom("203.0.113.7");

    assertEquals(429, limited.getResponse().getStatus());
    assertEquals("RATE_LIMITED", errorCode(limited));
    String retryAfter = limited.getResponse().getHeader("Retry-After");
    assertNotNull(retryAfter);
    assertDoesNotThrow(() -> Long.parseLong(retryAfter));
    // 다른 주소는 막지 않는다.
    assertEquals(201, challengeFrom("203.0.113.8").getResponse().getStatus());
  }

  @Test
  @DisplayName("challenge 발급은 만료 행을 지우지 않고 정리는 AccountPurgeJob이 한다")
  void purgeJobCleansExpiredChallenges() {
    createChallenge();
    clock.advance(AuthChallengeService.TTL.plusMinutes(1));

    createChallenge();
    assertEquals(2, count("auth_challenges", null));

    purgeJob.purgeDue();
    assertEquals(1, count("auth_challenges", null));
  }

  @Test
  @DisplayName("같은 subject 가입이 겹쳐 유니크 제약에 걸리면 500 대신 먼저 만든 계정으로 로그인한다")
  void concurrentSignupLogsIntoWinner() throws Exception {
    String subject = "google-race";
    JsonNode challenge = createChallenge();
    UUID winner = UUID.randomUUID();
    ExecutorService executor = Executors.newSingleThreadExecutor();
    // 먼저 온 가입 요청이 users 행을 넣고 아직 커밋하지 않은 상태를 만든다.
    try (Connection connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (PreparedStatement statement =
          connection.prepareStatement(
              """
              INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
              VALUES (?, 'GOOGLE', ?, '먼저온러너', ?, 'ACTIVE', ?, ?, '0123456789abcdef')
              """)) {
        OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
        statement.setObject(1, winner);
        statement.setString(2, subject);
        statement.setObject(3, now);
        statement.setObject(4, now);
        statement.setObject(5, getToday());
        statement.executeUpdate();
      }
      try (PreparedStatement statement =
          connection.prepareStatement(
              "INSERT INTO user_profiles (user_id, updated_at) VALUES (?, now())")) {
        statement.setObject(1, winner);
        statement.executeUpdate();
      }
      Map<String, Object> signup = signup("러너", "1990-03-07", true, false, "1.0.0");
      Future<MvcResult> late =
          executor.submit(
              () ->
                  signIn(
                      subject,
                      signup,
                      challenge,
                      TestGoogleTokens.INSTANCE.idToken(
                          subject,
                          challenge.get("nonce").asText(),
                          clock.instant(),
                          Duration.ofHours(1),
                          TestGoogleTokens.CLIENT_ID,
                          TestGoogleTokens.ISSUER,
                          TestGoogleTokens.INSTANCE.getKey())));
      // 늦은 요청이 같은 subject insert에서 기다리게 둔다.
      Thread.sleep(Duration.ofMillis(500));
      connection.commit();

      MvcResult result = late.get(30, TimeUnit.SECONDS);
      assertEquals(
          200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
      assertEquals(winner.toString(), json(result).get("userId").asText());
    }
    executor.shutdown();
    assertEquals(1, count("users", null));
    // 늦은 요청의 동의 행은 남기지 않는다(롤백 없이 로그인 흐름으로 끝난다).
    assertEquals(0, count("consent_records", null));
  }
}
