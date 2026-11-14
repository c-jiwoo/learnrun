package com.learnrun.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 앱 전체를 띄우는 API 테스트 공통 기반. DB는 하위 클래스가 정한다.
 *
 * <ul>
 *   <li>{@link PostgresIntegrationTest}: Testcontainers PostgreSQL 16. Docker가 없으면 건너뛴다.
 *   <li>{@link EmbeddedPostgresIntegrationTest}: embedded PostgreSQL 16. Docker 없이 돈다.
 * </ul>
 *
 * 요청·응답은 {@link #contract}로 openapi.yaml과 대조한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiIntegrationTest {
  @Autowired protected MockMvc mockMvc;

  @Autowired protected JdbcTemplate jdbc;

  @Autowired protected ObjectMapper objectMapper;

  protected final OpenApiContractValidator contract = OpenApiContractValidator.shared();

  @BeforeEach
  public void cleanDatabase() {
    // 익명 검수 표본은 사용자 삭제 후에도 남는 운영 데이터이므로 테스트 사이에 별도로 비운다.
    // 하위 항목·검수 이력·연결 행은 표본의 FK cascade로 함께 지운다. 운영 정리 정책은 바꾸지 않는다.
    jdbc.execute("DELETE FROM feedback_review_samples");
    // 계정 행을 지우면 사용자 소유 표는 cascade로 함께 지워진다. 동의 문구 seed는 남긴다.
    jdbc.execute("DELETE FROM users");
  }

  protected TestAccount createAccount() {
    return createAccount(UUID.randomUUID());
  }

  /** 닉네임은 겹칠 수 없다(019 FR-002). 테스트의 첫 계정은 {@code 러너}이고 그다음부터 {@code 러너2}, {@code 러너3}…이다. */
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

  /** 기기에서 만든 id(사용자 id에서 만든 사다리 id 등)를 그대로 재생할 때 같은 사용자 id로 계정을 만든다. */
  protected TestAccount createAccount(UUID userId) {
    UUID sessionId = UUID.randomUUID();
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, ?, ?, 'ACTIVE', ?, ?, ?)""",
        userId,
        "google-" + userId,
        nextNickname(),
        now.atOffset(ZoneOffset.UTC),
        now.atOffset(ZoneOffset.UTC),
        LocalDate.now(ZoneOffset.UTC),
        userId.toString().replace("-", "").substring(0, 16));
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, axis, target_distance_meters, goal, weekly_frequency, default_phone_position, updated_at)
        VALUES (?, 'RECORD', 5000, CAST(? AS jsonb), 3, NULL, ?)""",
        userId,
        "{\"axis\":\"RECORD\",\"distanceMeters\":5000.0}",
        now.atOffset(ZoneOffset.UTC));
    jdbc.update(
        """
        INSERT INTO auth_sessions (id, user_id, family_id, refresh_token_hash, created_at, expires_at)
        VALUES (?, ?, ?, ?, ?, ?)""",
        sessionId,
        userId,
        UUID.randomUUID(),
        UUID.randomUUID().toString().replace("-", ""),
        now.atOffset(ZoneOffset.UTC),
        now.plus(30, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC));
    return new TestAccount(userId, sessionId, TestTokens.access(userId, sessionId));
  }

  /** 측정·스테이지가 참조하는 ASSESSMENT run을 run 동기화(US4) 없이 직접 넣는다. */
  protected UUID insertRun(UUID userId) {
    return insertRun(
        userId, "ASSESSMENT", Instant.parse("2026-10-12T00:00:00Z"), "PENDING", null, null);
  }

  /** 측정·스테이지가 참조하는 run을 run 동기화(US4) 없이 직접 넣는다. */
  @SneakyThrows
  protected UUID insertRun(
      UUID userId,
      String kind,
      Instant startedAt,
      String judgementStatus,
      @Nullable String judgementJson,
      @Nullable Integer challengeStageNumber) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(ZoneOffset.UTC).toLocalDate();
    LocalDate monday = local.minusDays(local.getDayOfWeek().getValue() - 1);
    Map<String, Object> snapshotValues = new LinkedHashMap<>();
    snapshotValues.put("kind", kind);
    snapshotValues.put("challengeStageNumber", challengeStageNumber);
    String snapshot = objectMapper.writeValueAsString(snapshotValues);
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
                          judgement_status, start_snapshot, judgement, updated_at)
        VALUES (?, ?, '1.1.0', ?, 'PHONE', ?, 'UTC', ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)""",
        runId,
        userId,
        kind,
        startedAt.atOffset(ZoneOffset.UTC),
        local,
        monday,
        judgementStatus,
        snapshot,
        judgementJson,
        startedAt.atOffset(ZoneOffset.UTC));
    return runId;
  }

  protected MvcResult call(@Nullable TestAccount account, MockHttpServletRequestBuilder builder) {
    return call(account, builder, null, true);
  }

  protected MvcResult call(
      @Nullable TestAccount account, MockHttpServletRequestBuilder builder, @Nullable Object body) {
    return call(account, builder, body, true);
  }

  /** 요청을 보내고 계약과 대조한다. 일부러 틀린 요청은 {@code checkRequest}=false로 응답만 본다. */
  @SneakyThrows
  protected MvcResult call(
      @Nullable TestAccount account,
      MockHttpServletRequestBuilder builder,
      @Nullable Object body,
      boolean checkRequest) {
    if (account != null) {
      builder.header("Authorization", "Bearer " + account.accessToken());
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

  protected MvcResult get(@Nullable TestAccount account, String path) {
    return call(account, MockMvcRequestBuilders.get(path));
  }

  protected MvcResult post(@Nullable TestAccount account, String path, Object body) {
    return post(account, path, body, true);
  }

  protected MvcResult post(
      @Nullable TestAccount account, String path, Object body, boolean checkRequest) {
    return call(account, MockMvcRequestBuilders.post(path), body, checkRequest);
  }
}
