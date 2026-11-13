package com.learnrun.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.auth.ChallengeRateLimiter;
import com.learnrun.auth.NicknameRateLimiter;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.lang.Nullable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Docker 없이 embedded PostgreSQL 16 위에서 앱 전체를 띄운다. 인증·계정 흐름을 실제 DB로 확인하는 테스트 기반. 시각은 {@link
 * MutableClock}으로 고정해서 시작한다. 요청·응답은 openapi.yaml과 대조한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestConfig.class)
public abstract class EmbeddedPostgresSpringTest {
  public static final String API = "/api/v1";
  public static final Instant START = Instant.parse("2026-11-02T03:00:00Z");

  @Autowired protected MockMvc mockMvc;

  @Autowired protected JdbcTemplate jdbc;

  @Autowired protected ObjectMapper objectMapper;

  @Autowired protected MutableClock clock;

  @Autowired protected DeletionEventCollector deletionEvents;

  @Autowired private ChallengeRateLimiter challengeLimiter;

  @Autowired private NicknameRateLimiter nicknameLimiter;

  protected final OpenApiContractValidator contract = OpenApiContractValidator.shared();

  /** 서울 2026-11-02(월) 12:00. */
  protected final LocalDate today = LocalDate.of(2026, 11, 2);

  // 처음 쓸 때 한 번만 만든다.
  private static final class Database {
    static final DriverManagerDataSource INSTANCE =
        (DriverManagerDataSource) EmbeddedPostgresSupport.newDatabase();
  }

  @DynamicPropertySource
  static void datasource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> Database.INSTANCE.getUrl());
    registry.add("spring.datasource.username", () -> Database.INSTANCE.getUsername());
    registry.add("spring.datasource.password", () -> Database.INSTANCE.getPassword());
  }

  @BeforeEach
  public void resetState() {
    jdbc.execute("DELETE FROM users");
    jdbc.execute("DELETE FROM auth_challenges");
    clock.setNow(START);
    deletionEvents.getEvents().clear();
    challengeLimiter.clear();
    nicknameLimiter.clear();
  }

  protected MvcResult call(MockHttpServletRequestBuilder builder) {
    return call(builder, null, null, true);
  }

  protected MvcResult call(MockHttpServletRequestBuilder builder, @Nullable Object body) {
    return call(builder, body, null, true);
  }

  protected MvcResult call(
      MockHttpServletRequestBuilder builder, @Nullable Object body, @Nullable String accessToken) {
    return call(builder, body, accessToken, true);
  }

  @SneakyThrows
  protected MvcResult call(
      MockHttpServletRequestBuilder builder,
      @Nullable Object body,
      @Nullable String accessToken,
      boolean checkRequest) {
    if (accessToken != null) {
      builder.header("Authorization", "Bearer " + accessToken);
    }
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(body instanceof String text ? text : objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    if (checkRequest) {
      contract.assertValid(result);
    } else {
      contract.assertValidResponse(result);
    }
    return result;
  }

  @SneakyThrows
  protected JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  protected String errorCode(MvcResult result) {
    return json(result).get("error").get("code").asText();
  }

  protected JsonNode createChallenge() {
    return json(call(MockMvcRequestBuilders.post(API + "/auth/challenges")));
  }

  /** 지금 효력이 있는 AI_FEEDBACK 동의 문구 버전(V36, S15P31E104-279). 가입은 현재 버전으로만 받는다. */
  protected static final String AI_CONSENT_VERSION = "1.1.0";

  /** 닉네임은 겹칠 수 없어(019 FR-002) 이미 있는 계정 수에 따라 {@code 러너}, {@code 러너2}, {@code 러너3}…을 쓴다. */
  protected Map<String, Object> signup() {
    return signup(nextNickname(), "1990-03-07", true, false, AI_CONSENT_VERSION);
  }

  private String nextNickname() {
    Integer count = jdbc.queryForObject("SELECT count(*) FROM users", Integer.class);
    for (int n = count == null ? 0 : count; ; n++) {
      String candidate = n == 0 ? "러너" : "러너" + (n + 1);
      Boolean taken =
          jdbc.queryForObject(
              "SELECT EXISTS (SELECT 1 FROM users WHERE nickname_key = lower(?))",
              Boolean.class,
              candidate);
      if (!Boolean.TRUE.equals(taken)) {
        return candidate;
      }
    }
  }

  protected Map<String, Object> signup(
      String nickname,
      String birthDate,
      boolean aiAgreed,
      boolean trainingAgreed,
      String aiVersion) {
    Map<String, Object> ai = new LinkedHashMap<>();
    ai.put("kind", "AI_FEEDBACK");
    ai.put("textVersion", aiVersion);
    ai.put("agreed", aiAgreed);
    Map<String, Object> training = new LinkedHashMap<>();
    training.put("kind", "TRAINING");
    training.put("textVersion", "1.0.0");
    training.put("agreed", trainingAgreed);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("nickname", nickname);
    body.put("birthDate", birthDate);
    body.put("consents", List.of(ai, training));
    return body;
  }

  protected MvcResult signIn(String subject) {
    return signIn(subject, null);
  }

  protected MvcResult signIn(String subject, @Nullable Map<String, Object> signup) {
    return signIn(subject, signup, createChallenge());
  }

  protected MvcResult signIn(
      String subject, @Nullable Map<String, Object> signup, JsonNode challenge) {
    return signIn(
        subject,
        signup,
        challenge,
        TestGoogleTokens.idToken(subject, challenge.get("nonce").asText(), clock.instant()));
  }

  /** challenge를 받고 그 nonce로 서명한 ID token으로 {@code /auth/google}을 부른다. */
  protected MvcResult signIn(
      String subject, @Nullable Map<String, Object> signup, JsonNode challenge, String idToken) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("challengeId", challenge.get("challengeId").asText());
    body.put("idToken", idToken);
    if (signup != null) {
      body.put("signup", signup);
    }
    return call(MockMvcRequestBuilders.post(API + "/auth/google"), body);
  }

  protected JsonNode signedUp() {
    return signedUp("google-" + UUID.randomUUID());
  }

  protected JsonNode signedUp(String subject) {
    return signedUp(subject, signup());
  }

  /** 가입해서 TokenPair를 돌려준다. */
  @SneakyThrows
  protected JsonNode signedUp(String subject, Map<String, Object> signup) {
    MvcResult result = signIn(subject, signup);
    if (result.getResponse().getStatus() != 200) {
      throw new IllegalStateException(result.getResponse().getContentAsString());
    }
    return json(result);
  }

  protected MvcResult refresh(String refreshToken) {
    return call(
        MockMvcRequestBuilders.post(API + "/auth/refresh"), Map.of("refreshToken", refreshToken));
  }

  protected int count(String table) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class));
  }

  protected int count(String table, UUID userId) {
    String column = table.equals("users") ? "id" : "user_id";
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, userId));
  }
}
