package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.TestGoogleTokens;
import com.nimbusds.jose.jwk.RSAKey;
import java.sql.Date;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** T084: 가입·로그인을 실제 PostgreSQL(embedded)에서 확인한다. 시각은 서울 2026-11-02 12:00으로 고정한다. */
class SignupIntegrationTest extends EmbeddedPostgresSpringTest {
  @Test
  @DisplayName("만 14세 미만이면 422이고 users·consent_records 행을 만들지 않는다")
  void underageRejected() {
    MvcResult result = signIn("google-young", signupBorn("2012-11-03"));

    assertEquals(422, result.getResponse().getStatus());
    assertEquals("AGE_RESTRICTED", errorCode(result));
    assertEquals(0, count("users"));
    assertEquals(0, count("consent_records"));
    assertEquals(0, count("user_profiles"));
  }

  @Test
  @DisplayName("만 14세가 되는 날은 서울 날짜로 계산해 가입할 수 있다")
  void fourteenthBirthdayInSeoul() {
    // UTC로는 11-01이지만 서울은 11-02 00:30이다.
    clock.setNow(Instant.parse("2026-11-01T15:30:00Z"));

    JsonNode pair = signedUp(newSubject(), signupBorn("2012-11-02"));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT age_verified_at, age_verified_on FROM users WHERE id = ?",
            UUID.fromString(pair.get("userId").asText()));
    assertEquals(LocalDate.of(2026, 11, 2), ((Date) row.get("age_verified_on")).toLocalDate());
    assertEquals(clock.instant(), ((Timestamp) row.get("age_verified_at")).toInstant());
  }

  @Test
  @DisplayName("생년월일 원문은 DB와 로그에 남지 않는다")
  void birthDateNotStoredOrLogged() {
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    root.addAppender(appender);
    try {
      signedUp(newSubject(), signupBorn("1990-03-07"));
      // 일부러 실패하는 요청도 로그에 원문을 남기지 않는다.
      signIn("google-young", signupBorn("2012-11-03"));
    } finally {
      root.detachAppender(appender);
    }

    List<String> needles = List.of("1990-03-07", "19900307", "2012-11-03", "20121103");
    String logs =
        appender.list.stream()
            .map(
                event -> {
                  IThrowableProxy proxy = event.getThrowableProxy();
                  return event.getFormattedMessage()
                      + (proxy == null ? "" : ThrowableProxyUtil.asString(proxy));
                })
            .collect(Collectors.joining("\n"));
    for (String needle : needles) {
      assertFalse(logs.contains(needle), "로그에 생년월일 원문 " + needle + " 이 있다");
    }

    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
            String.class);
    for (String table : tables) {
      List<String> rows =
          jdbc.queryForList("SELECT t::text FROM \"" + table + "\" t", String.class);
      for (String row : rows) {
        for (String needle : needles) {
          assertFalse(row.contains(needle), table + " 행에 생년월일 원문이 있다: " + row);
        }
      }
    }
  }

  @Test
  @DisplayName("User·Profile·AI_FEEDBACK 동의를 함께 만든다")
  void createsUserProfileAndConsent() {
    JsonNode pair =
        signedUp(newSubject(), signup("러너", "1990-03-07", true, false, AI_CONSENT_VERSION));
    UUID userId = UUID.fromString(pair.get("userId").asText());

    assertEquals(1, count("users", userId));
    assertEquals(1, count("user_profiles", userId));
    List<Map<String, Object>> consents =
        jdbc.queryForList(
            "SELECT kind, text_version, agreed_at, server_received_at FROM consent_records WHERE user_id = ?",
            userId);
    assertEquals(List.of("AI_FEEDBACK"), consents.stream().map(it -> it.get("kind")).toList());
    assertEquals(1, consents.size());
    assertEquals(AI_CONSENT_VERSION, consents.get(0).get("text_version"));
    OffsetDateTime createdAt =
        jdbc.queryForObject(
            "SELECT created_at FROM users WHERE id = ?", OffsetDateTime.class, userId);
    assertEquals(clock.instant(), createdAt.toInstant());
  }

  @Test
  @DisplayName("TRAINING에 동의하면 동의 행을 하나 더 만든다")
  void trainingConsentAddsRow() {
    JsonNode pair =
        signedUp(newSubject(), signup("러너", "1990-03-07", true, true, AI_CONSENT_VERSION));

    List<String> kinds =
        jdbc.queryForList(
            "SELECT kind FROM consent_records WHERE user_id = ? ORDER BY kind",
            String.class,
            UUID.fromString(pair.get("userId").asText()));
    assertEquals(List.of("AI_FEEDBACK", "TRAINING"), kinds);
  }

  @Test
  @DisplayName("AI 피드백 동의가 없으면 계정을 만들지 않는다")
  void aiConsentRequired() {
    MvcResult result =
        signIn("google-no-ai", signup("러너", "1990-03-07", false, false, AI_CONSENT_VERSION));

    assertEquals(422, result.getResponse().getStatus());
    assertEquals("CONSENT_REQUIRED", errorCode(result));
    assertEquals(0, count("users"));
    assertEquals(0, count("consent_records"));
  }

  @Test
  @DisplayName("현재 문구가 아닌 버전에 동의하면 409이고 계정을 만들지 않는다")
  void staleConsentVersion() {
    MvcResult result = signIn("google-old", signup("러너", "1990-03-07", true, false, "0.9.0"));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("CONSENT_VERSION_CHANGED", errorCode(result));
    assertEquals(0, count("users"));
  }

  @Test
  @DisplayName("같은 Google subject는 새로 만들지 않고 로그인한다")
  void sameSubjectLogsIn() {
    JsonNode first = signedUp("google-same", signup());

    MvcResult second =
        signIn("google-same", signup("다른이름", "1990-03-07", true, false, AI_CONSENT_VERSION));

    assertEquals(200, second.getResponse().getStatus());
    assertEquals(first.get("userId").asText(), json(second).get("userId").asText());
    assertEquals(1, count("users"));
    assertEquals("러너", jdbc.queryForObject("SELECT nickname FROM users", String.class));
    assertEquals(1, count("consent_records"));
  }

  @Test
  @DisplayName("같은 계정의 accountHint는 로그인마다 같고 DB 값과 같다")
  void accountHintStable() {
    JsonNode first = signedUp("google-hint", signup());
    JsonNode second = json(signIn("google-hint", null));
    JsonNode other =
        signedUp("google-other", signup("다른러너", "1990-03-07", true, false, AI_CONSENT_VERSION));

    assertEquals(first.get("accountHint").asText(), second.get("accountHint").asText());
    assertEquals(
        jdbc.queryForObject(
            "SELECT account_hint FROM users WHERE provider_subject = 'google-hint'", String.class),
        first.get("accountHint").asText());
    assertNotEquals(first.get("accountHint").asText(), other.get("accountHint").asText());
  }

  @Test
  @DisplayName("닉네임은 양끝 공백을 지우고 NFC로 저장한다")
  void nicknameNormalized() {
    String decomposed = Normalizer.normalize("러너", Normalizer.Form.NFD);

    // 계약 pattern(1.8.0)에는 어긋나는 요청이라 요청 검증 없이 보낸다. 서버는 정리해서 받는다.
    MvcResult result =
        signInUnchecked(
            newSubject(),
            signup("  " + decomposed + "킴 ", "1990-03-07", true, false, AI_CONSENT_VERSION));
    assertEquals(200, result.getResponse().getStatus());
    JsonNode pair = json(result);

    String stored =
        jdbc.queryForObject(
            "SELECT nickname FROM users WHERE id = ?",
            String.class,
            UUID.fromString(pair.get("userId").asText()));
    assertEquals("러너킴", stored);
  }

  @Test
  @DisplayName("정리한 닉네임이 2자 미만이면 400이다")
  void shortNicknameRejected() {
    MvcResult result =
        signInUnchecked(
            "google-short", signup(" 가  ", "1990-03-07", true, false, AI_CONSENT_VERSION));

    assertEquals(400, result.getResponse().getStatus());
    assertEquals(0, count("users"));
  }

  @Test
  @DisplayName("SIGNUP_REQUIRED 뒤 같은 challenge로 가입을 이어 갈 수 있고 성공한 challenge는 다시 쓸 수 없다")
  void challengeReusableUntilSuccess() {
    JsonNode challenge = createChallenge();
    String idToken =
        TestGoogleTokens.idToken("google-retry", challenge.get("nonce").asText(), clock.instant());
    assertEquals(409, signIn("google-retry", null, challenge, idToken).getResponse().getStatus());

    assertEquals(
        200, signIn("google-retry", signup(), challenge, idToken).getResponse().getStatus());
    MvcResult replay = signIn("google-retry", null, challenge, idToken);

    assertEquals(401, replay.getResponse().getStatus());
    assertEquals("AUTH_CHALLENGE_INVALID", errorCode(replay));
  }

  @Test
  @DisplayName("만료된 challenge는 401이다")
  void expiredChallenge() {
    JsonNode challenge = createChallenge();
    clock.advance(Duration.ofMinutes(11));

    MvcResult result =
        signIn(
            "google-late",
            signup(),
            challenge,
            TestGoogleTokens.idToken(
                "google-late", challenge.get("nonce").asText(), clock.instant()));

    assertEquals(401, result.getResponse().getStatus());
    assertEquals("AUTH_CHALLENGE_INVALID", errorCode(result));
  }

  @Test
  @DisplayName("nonce·audience·issuer·서명·만료가 맞지 않는 ID token은 401이다")
  void invalidIdTokens() {
    Instant now = clock.instant();
    RSAKey key = TestGoogleTokens.key;
    Duration ttl = Duration.ofHours(1);
    String audience = TestGoogleTokens.CLIENT_ID;
    String issuer = TestGoogleTokens.ISSUER;
    Map<String, Function<String, String>> cases = new LinkedHashMap<>();
    cases.put(
        "nonce",
        nonce ->
            TestGoogleTokens.idToken("google-bad", nonce + "x", now, ttl, audience, issuer, key));
    cases.put(
        "audience",
        nonce ->
            TestGoogleTokens.idToken("google-bad", nonce, now, ttl, "other-client", issuer, key));
    cases.put(
        "issuer",
        nonce ->
            TestGoogleTokens.idToken(
                "google-bad", nonce, now, ttl, audience, "https://evil.example", key));
    cases.put(
        "signature",
        nonce ->
            TestGoogleTokens.idToken(
                "google-bad", nonce, now, ttl, audience, issuer, TestGoogleTokens.otherKey));
    cases.put(
        "expiry",
        nonce ->
            TestGoogleTokens.idToken(
                "google-bad", nonce, now.minusSeconds(7200), ttl, audience, issuer, key));
    cases.forEach(
        (name, token) -> {
          JsonNode challenge = createChallenge();
          MvcResult result =
              signIn(
                  "google-bad", signup(), challenge, token.apply(challenge.get("nonce").asText()));
          assertEquals(401, result.getResponse().getStatus(), name);
          assertTrue(
              Set.of("GOOGLE_TOKEN_INVALID", "AUTH_CHALLENGE_INVALID").contains(errorCode(result)),
              name);
        });
    assertEquals(0, count("users"));
  }

  private Map<String, Object> signupBorn(String birthDate) {
    return signup("러너", birthDate, true, false, AI_CONSENT_VERSION);
  }

  /** 계약 pattern(1.8.0)에 어긋나는 signup도 보내 볼 수 있게 요청 검증 없이 부른다. */
  private MvcResult signInUnchecked(String subject, Map<String, Object> signup) {
    JsonNode challenge = createChallenge();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("challengeId", challenge.get("challengeId").asText());
    body.put(
        "idToken",
        TestGoogleTokens.idToken(subject, challenge.get("nonce").asText(), clock.instant()));
    body.put("signup", signup);
    return call(MockMvcRequestBuilders.post(API + "/auth/google"), body, null, false);
  }

  private static String newSubject() {
    return "google-" + UUID.randomUUID();
  }
}
