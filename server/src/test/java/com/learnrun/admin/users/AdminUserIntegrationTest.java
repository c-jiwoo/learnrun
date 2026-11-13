package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T020: 유저 검색·상세와 조회 감사(spec US1, FR-007~010). */
class AdminUserIntegrationTest extends AdminApiTest {

  @Test
  @DisplayName("닉네임 부분 일치는 대소문자를 무시하고 %·_는 글자 그대로 찾는다")
  void searchByNickname() {
    UUID runner = insertUser("RunnerKim", "2026-10-01T00:00:00Z");
    insertUser("다른러너", "2026-10-02T00:00:00Z");
    insertUser("백러너", "2026-10-03T00:00:00Z");
    String token = operatorToken();

    assertEquals(List.of(runner.toString()), ids(search(token, "q=runnerk")));
    // 닉네임에는 %가 들어갈 수 없다(019 FR-002). %를 와일드카드로 읽으면 두 러너가 나온다.
    assertEquals(List.of(), ids(admin(get(ADMIN + "/users").queryParam("q", "%러"), token)));
    assertEquals(List.of(), ids(search(token, "q=__")));
  }

  @Test
  @DisplayName("UUID는 id 완전 일치이고 상태로 거를 수 있다")
  void searchByIdAndStatus() {
    UUID active = insertUser("러너하나", "2026-10-01T00:00:00Z");
    UUID pending = insertUser("러너둘", "2026-10-02T00:00:00Z");
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(), purge_at = now() + interval '30 days' WHERE id = ?",
        pending);
    String token = operatorToken();

    assertEquals(List.of(active.toString()), ids(search(token, "q=" + active)));
    assertEquals(List.of(pending.toString()), ids(search(token, "status=DELETION_PENDING")));
    assertEquals(List.of(pending.toString(), active.toString()), ids(search(token, "q=러너")));
  }

  @Test
  @DisplayName("한 페이지는 20명이고 21번째가 있으면 hasNext다")
  void pagination() {
    for (int i = 0; i < 21; i++) {
      insertUser("러너" + i, "2026-10-01T00:%02d:00Z".formatted(i));
    }
    String token = operatorToken();

    JsonNode first = json(search(token, "page=0"));
    JsonNode second = json(search(token, "page=1"));

    assertEquals(20, first.get("items").size());
    assertTrue(first.get("hasNext").asBoolean());
    assertEquals("러너20", first.get("items").get(0).get("nickname").asText());
    assertEquals(1, second.get("items").size());
    assertFalse(second.get("hasNext").asBoolean());
  }

  @Test
  @DisplayName("검색어가 1자면 400이고 검색은 검색어 없이 감사 로그에 남는다")
  void searchValidationAndAudit() {
    String token = operatorToken();

    MvcResult tooShort = admin(get(ADMIN + "/users?q=러"), token);
    MvcResult tooDeep = admin(get(ADMIN + "/users?page=2147483647"), token);
    search(token, "q=러너");

    assertEquals(400, tooShort.getResponse().getStatus());
    assertEquals(400, tooDeep.getResponse().getStatus());
    List<Map<String, Object>> rows =
        jdbc.queryForList("SELECT kind, target_user_id, reason, outcome FROM admin_audit_log");
    assertEquals(1, rows.size());
    assertEquals("SEARCH", rows.getFirst().get("kind"));
    assertEquals(null, rows.getFirst().get("target_user_id"));
    assertEquals(null, rows.getFirst().get("reason"));
  }

  @Test
  @DisplayName("상세는 동의·스테이지·달리기·스트릭·XP·친구를 모으고 민감한 값은 내보내지 않는다")
  @SneakyThrows
  void detail() {
    JsonNode pair = signedUp("google-detail");
    UUID userId = UUID.fromString(pair.get("userId").asText());
    UUID friend = insertUser("친구", "2026-10-01T00:00:00Z");
    jdbc.update(
        "INSERT INTO friendships (user_a, user_b, created_at) VALUES (LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), now())",
        userId,
        friend,
        userId,
        friend);
    givenStage(userId);
    insertCompletedRun(userId, "2026-10-26T22:00:00Z", 5000.0);
    insertCompletedRun(userId, "2026-10-28T22:00:00Z", 3200.5);
    // 2026-11-02(이번 주)는 아직 목표 전이고, 그 앞 두 주는 성공, 세 주 전은 실패다.
    insertWeek(userId, "2026-11-02", null, "OPEN");
    insertWeek(userId, "2026-10-26", true, "FINAL");
    insertWeek(userId, "2026-10-19", true, "FINAL");
    insertWeek(userId, "2026-10-12", false, "FINAL");
    jdbc.update(
        "INSERT INTO streak_best (user_id, best_streak, updated_at) VALUES (?, 5, now())", userId);
    insertXp(userId, 30);
    insertXp(userId, 12);
    String token = operatorToken();

    MvcResult result = admin(get(ADMIN + "/users/" + userId), token);

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertEquals("ACTIVE", body.get("status").asText());
    assertTrue(body.get("consents").size() >= 1);
    assertEquals(1, body.get("stage").get("currentStageNumber").asInt());
    assertEquals(3, body.get("runs").get("count").asInt());
    assertEquals(2, body.get("runs").get("completedCount").asInt());
    assertEquals(8200.5, body.get("runs").get("totalDistanceMeters").asDouble(), 0.001);
    assertEquals("2026-10-28T22:00:00Z", body.get("runs").get("lastStartedAt").asText());
    assertEquals(2, body.get("engagement").get("currentStreak").asInt());
    assertEquals(5, body.get("engagement").get("bestStreak").asInt());
    assertEquals(42, body.get("engagement").get("totalXp").asInt());
    assertEquals(1, body.get("friendCount").asInt());
    String raw = result.getResponse().getContentAsString().toLowerCase();
    for (String needle : List.of("birth", "provider", "google-detail", "routepoints", "latitude")) {
      assertFalse(raw.contains(needle), needle);
    }
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, target_user_id, outcome FROM admin_audit_log");
    assertEquals("VIEW_USER", audit.get("kind"));
    assertEquals(userId, audit.get("target_user_id"));
    assertEquals("SUCCEEDED", audit.get("outcome"));
  }

  @Test
  @DisplayName("없는 유저는 404 USER_NOT_FOUND이고 실패로 감사 로그에 남는다")
  void detailNotFound() {
    String token = operatorToken();
    UUID missing = UUID.randomUUID();

    MvcResult result = admin(get(ADMIN + "/users/" + missing), token);

    assertEquals(404, result.getResponse().getStatus());
    assertEquals("USER_NOT_FOUND", errorCode(result));
    assertEquals(
        "FAILED", jdbc.queryForObject("SELECT outcome FROM admin_audit_log", String.class));
  }

  @Test
  @DisplayName("감사 로그를 쓰지 못하면 500이고 상세를 내보내지 않는다")
  void auditFailureBlocksDetail() {
    UUID userId = insertUser("러너", "2026-10-01T00:00:00Z");
    String token = operatorToken();
    jdbc.execute(
        "ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_test_block CHECK (kind <> 'VIEW_USER') NOT VALID");
    try {
      MvcResult result = admin(get(ADMIN + "/users/" + userId), token);

      assertEquals(500, result.getResponse().getStatus());
      assertFalse(json(result).has("nickname"));
    } finally {
      jdbc.execute("ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_test_block");
    }
  }

  private MvcResult search(String token, String query) {
    MvcResult result = admin(get(ADMIN + "/users?" + query), token);
    assertEquals(200, result.getResponse().getStatus(), query);
    return result;
  }

  private List<String> ids(MvcResult result) {
    List<String> ids = new ArrayList<>();
    json(result).get("items").forEach(item -> ids.add(item.get("userId").asText()));
    return ids;
  }

  private UUID insertUser(String nickname, String createdAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, ?, ?::timestamptz, 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "google-" + id,
        nickname,
        createdAt);
    return id;
  }

  // 첫 측정 달리기·측정 결과·스테이지 상태를 외래 키 순서대로 넣는다(auth/AuthContractTest와 같은 방식).
  private void givenStage(UUID userId) {
    UUID runId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', TIMESTAMPTZ '2026-10-19 00:00:00+00', 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())""",
        runId,
        userId);
    UUID measurementId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
            perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, now(), 'RECORD', 1, now())""",
        measurementId,
        userId,
        runId);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at)
        VALUES (?, 1, now(), 'DURATION', '{"axis":"DURATION","durationMs":600000}', NULL, '{"fastSecPerKm":360,"slowSecPerKm":480}',
            ?, 1, '{"axis":"DURATION","durationMs":600000}', ?, 0, DATE '2026-10-19', 1, now())""",
        userId,
        UUID.randomUUID(),
        measurementId);
  }

  private void insertCompletedRun(UUID userId, String startedAt, double distanceMeters) {
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, tracking, completed, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', ?::timestamptz, 'Asia/Seoul', DATE '2026-10-27', DATE '2026-10-26',
            '{}', jsonb_build_object('distanceMeters', ?::double precision,
                'routePoints', jsonb_build_array(jsonb_build_object('latitude', 37.5))), true, now())""",
        UUID.randomUUID(),
        userId,
        startedAt,
        distanceMeters);
  }

  private void insertWeek(UUID userId, String weekStart, Boolean success, String state) {
    jdbc.update(
        """
        INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, success, state, zone_id,
            closes_at, updated_at)
        VALUES (?, ?, 3, 0, ?, ?, 'Asia/Seoul', ?::date + 7, now())""",
        userId,
        LocalDate.parse(weekStart),
        success,
        state,
        LocalDate.parse(weekStart));
  }

  private void insertXp(UUID userId, int amount) {
    jdbc.update(
        """
        INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version, earned_at,
            updated_at)
        VALUES (?, ?, ?, 'MAINTENANCE', '[{"reason":"RUN","amount":1}]', ?, DATE '2026-10-26', 'v1', now(), now())""",
        UUID.randomUUID(),
        userId,
        UUID.randomUUID(),
        amount);
  }
}
