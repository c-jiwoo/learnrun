package com.learnrun.admin.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T032: 현황 지표(spec US3, FR-017~019). 시각은 서울 2026-11-02(월) 12:00이다. */
class AdminDashboardIntegrationTest extends AdminApiTest {
  @Autowired private AdminDashboardService dashboard;

  @BeforeEach
  void clearDashboardCache() {
    dashboard.clearCache();
  }

  @Test
  @DisplayName("metrics.sql을 012 머리줄 여섯 조각으로 나누고 psql 변수를 바꾼다")
  void parsesEngagementQueries() {
    Map<String, String> queries = MetricsSqlScript.load();

    assertEquals(
        List.of("SC-003-a", "SC-003-b", "SC-003-c", "SC-003-d", "SC-004", "SC-005"),
        List.copyOf(queries.keySet()));
    queries
        .values()
        .forEach(
            sql ->
                assertTrue(
                    !sql.contains(":'")
                        && !sql.endsWith(";")
                        && (sql.startsWith("SELECT") || sql.startsWith("WITH")),
                    sql));
  }

  @Test
  @DisplayName("가입자·탈퇴 대기·활성 유저·달리기 수를 한국 시간 날짜로 센다")
  void countsInSeoulDate() {
    UUID first = insertUser("ACTIVE");
    UUID second = insertUser("ACTIVE");
    insertUser("DELETION_PENDING");
    // 서울 11-02 00:30(오늘), 11-02 11:00(오늘), 11-01 23:30(어제), 10-26 23:59(7일 밖)
    insertRun(first, "2026-11-01T15:30:00Z");
    insertRun(second, "2026-11-02T02:00:00Z");
    insertRun(second, "2026-11-01T14:30:00Z");
    insertRun(first, "2026-10-26T14:59:00Z");

    Map<String, JsonNode> metrics = metrics(operatorToken());

    assertEquals(2, value(metrics, "users.active"));
    assertEquals(1, value(metrics, "users.deletionPending"));
    assertEquals(2, value(metrics, "users.activeToday"));
    assertEquals(2, value(metrics, "users.active7d"));
    assertEquals(2, value(metrics, "runs.today"));
    assertEquals(3, value(metrics, "runs.7d"));
    assertEquals("2026-10-27", metrics.get("runs.7d").get("from").asText());
    assertEquals("2026-11-02", metrics.get("runs.7d").get("to").asText());
    assertEquals("2026-10-06", metrics.get("sc004.liftPct").get("from").asText());
    assertEquals("count", metrics.get("runs.7d").get("unit").asText());
    // 012 지표는 데이터가 없으면 OK에 값 null, 위반 건수는 0이다.
    assertEquals("OK", metrics.get("sc003.onTimePct").get("status").asText());
    assertTrue(metrics.get("sc003.onTimePct").get("value").isNull());
    assertEquals(0, value(metrics, "sc003.violations"));
    assertEquals("OK", metrics.get("sc005.continuedPct").get("status").asText());
  }

  @Test
  @DisplayName("SC-003 제시간 도착 비율과 위반 사례 수를 012 SQL 그대로 센다")
  void engagementValues() {
    UUID user = insertUser("ACTIVE");
    UUID device = UUID.randomUUID();
    // 정확한 알람 5분 안(제시간), 정확한 알람 10분 늦음, 같은 기기 같은 날 두 번(SC-003-b 위반 1건)
    insertReminder(user, device, "2026-11-01", "2026-10-31T22:00:00Z", "2026-10-31T22:03:00Z");
    insertReminder(user, device, "2026-10-31", "2026-10-30T22:00:00Z", "2026-10-30T22:10:00Z");
    insertReminder(user, device, "2026-10-31", "2026-10-30T23:00:00Z", "2026-10-30T23:01:00Z");

    Map<String, JsonNode> metrics = metrics(operatorToken());

    assertEquals(200.0 / 3, value(metrics, "sc003.onTimePct"), 0.01);
    assertEquals(1, value(metrics, "sc003.violations"));
  }

  @Test
  @DisplayName("운영자 토큰이 없으면 401이다")
  void requiresOperator() {
    assertEquals(401, admin(get(ADMIN + "/dashboard"), null).getResponse().getStatus());
  }

  @Test
  @DisplayName("1분 안에 다시 부르면 지난 결과를 쓴다")
  void cached() {
    String token = operatorToken();
    insertUser("ACTIVE");
    assertEquals(1, value(metrics(token), "users.active"));

    insertUser("ACTIVE");
    assertEquals(1, value(metrics(token), "users.active"));

    clock.setNow(START.plusSeconds(61));
    assertEquals(2, value(metrics(token), "users.active"));
  }

  @Test
  @DisplayName("한 지표가 실패해도 그 지표만 ERROR이고 나머지는 OK다")
  void failureIsolated() {
    String token = operatorToken();
    jdbc.execute("ALTER TABLE reminder_logs RENAME TO reminder_logs_hidden");
    try {
      Map<String, JsonNode> metrics = metrics(token);

      assertEquals("ERROR", metrics.get("sc003.onTimePct").get("status").asText());
      assertTrue(metrics.get("sc003.onTimePct").get("value").isNull());
      assertEquals("ERROR", metrics.get("sc004.liftPct").get("status").asText());
      assertEquals("OK", metrics.get("users.active").get("status").asText());
      assertEquals("OK", metrics.get("sc005.continuedPct").get("status").asText());
    } finally {
      jdbc.execute("ALTER TABLE reminder_logs_hidden RENAME TO reminder_logs");
    }
  }

  private Map<String, JsonNode> metrics(String token) {
    MvcResult result = admin(get(ADMIN + "/dashboard"), token);
    assertEquals(200, result.getResponse().getStatus());
    Map<String, JsonNode> byKey = new HashMap<>();
    json(result).get("metrics").forEach(metric -> byKey.put(metric.get("key").asText(), metric));
    return byKey;
  }

  private static double value(Map<String, JsonNode> metrics, String key) {
    JsonNode metric = metrics.get(key);
    assertEquals("OK", metric.get("status").asText(), key);
    return metric.get("value").asDouble();
  }

  private void insertReminder(
      UUID user, UUID device, String localDate, String scheduledFor, String postedAt) {
    jdbc.update(
        """
        INSERT INTO reminder_logs (user_id, device_id, local_date, fired_at, scheduled_for, posted_at, outcome,
            lookback_included, exact, received_at)
        VALUES (?, ?, ?::date, ?::timestamptz, ?::timestamptz, ?::timestamptz, 'SENT', false, true, now())""",
        user,
        device,
        localDate,
        scheduledFor,
        scheduledFor,
        postedAt);
  }

  private UUID insertUser(String status) {
    UUID id = UUID.randomUUID();
    boolean pending = status.equals("DELETION_PENDING");
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, deletion_requested_at,
            purge_at, age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), ?, ?, ?, now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "google-" + id,
        status,
        pending ? java.sql.Timestamp.from(START) : null,
        pending ? java.sql.Timestamp.from(START.plusSeconds(86400 * 30)) : null);
    return id;
  }

  private void insertRun(UUID userId, String startedAt) {
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', ?::timestamptz, 'Asia/Seoul', DATE '2026-10-27', DATE '2026-10-26',
            '{}', now())""",
        UUID.randomUUID(),
        userId,
        startedAt);
  }
}
