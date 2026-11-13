package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import com.learnrun.shared.logging.UserIdHasher;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T076: 유저 상세 수집 정보·기기·로그 해시와 활동 타임라인(spec US5, FR-033~037). */
@ExtendWith(OutputCaptureExtension.class)
class AdminUserActivityIntegrationTest extends AdminApiTest {
  private static final String FCM_TOKEN = "fcm-token-should-not-leak";

  @Autowired UserIdHasher hasher;

  @Test
  @DisplayName("수집 정보 건수는 직접 센 값과 같고 기기는 토큰 없이, 로그 해시는 서버 해시와 같다")
  @SneakyThrows
  void collectedAndDevices() {
    UUID userId = givenActiveUser();
    String token = operatorToken();

    MvcResult result = admin(get(ADMIN + "/users/" + userId), token);

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertEquals(hasher.hash(userId), body.get("logUserHash").asText());
    assertTrue(body.get("logUserHashStable").isBoolean());
    Map<String, Integer> counts = new LinkedHashMap<>();
    body.get("collected").forEach(c -> counts.put(c.get("kind").asText(), c.get("count").asInt()));
    assertEquals(
        List.of(
            "AUTH_SESSION",
            "RUN",
            "CHECK_IN",
            "MEASUREMENT",
            "WEIGHT_RECORD",
            "FEEDBACK_REQUEST",
            "FRIEND_REQUEST",
            "GOAL_CHANGE",
            "XP_AWARD"),
        List.copyOf(counts.keySet()));
    assertEquals(
        countWhere("auth_sessions WHERE user_id = ? AND revoked_at IS NULL", userId),
        counts.get("AUTH_SESSION"));
    assertEquals(2, counts.get("RUN"));
    assertEquals(1, counts.get("CHECK_IN"));
    assertEquals(
        countWhere("weight_records WHERE user_id = ?", userId), counts.get("WEIGHT_RECORD"));
    assertTrue(counts.get("WEIGHT_RECORD") >= 1);
    assertEquals(1, body.get("devices").size());
    assertEquals("ANDROID", body.get("devices").get(0).get("platform").asText());
    String raw = result.getResponse().getContentAsString();
    assertFalse(raw.contains(FCM_TOKEN));
    assertFalse(raw.contains("weightKg"));
    assertFalse(raw.contains("173.5"));
  }

  @Test
  @DisplayName("타임라인은 최신순이고 로그인은 토큰 갱신과 상관없이 한 번, 조회는 VIEW_ACTIVITY로 남는다")
  @SneakyThrows
  void timeline() {
    UUID userId = givenActiveUser();
    String token = operatorToken();

    MvcResult result = admin(get(ADMIN + "/users/" + userId + "/activity"), token);

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    List<String> kinds = new ArrayList<>();
    Instant previous = Instant.MAX;
    for (JsonNode item : body.get("items")) {
      kinds.add(item.get("kind").asText());
      Instant at = Instant.parse(item.get("occurredAt").asText());
      assertFalse(at.isAfter(previous), "최신순");
      previous = at;
    }
    for (String kind :
        List.of(
            "SIGNED_UP",
            "SIGNED_IN",
            "CONSENT_AGREED",
            "RUN_STARTED",
            "CHECK_IN",
            "WEIGHT_RECORDED",
            "DEVICE_REGISTERED")) {
      assertTrue(kinds.contains(kind), kind);
    }
    assertEquals(1, kinds.stream().filter("SIGNED_IN"::equals).count());
    assertFalse(body.get("hasNext").asBoolean());
    String raw = result.getResponse().getContentAsString();
    assertFalse(raw.contains(FCM_TOKEN));
    assertFalse(raw.contains("173.5"));
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, target_user_id, outcome FROM admin_audit_log");
    assertEquals("VIEW_ACTIVITY", audit.get("kind"));
    assertEquals(userId, audit.get("target_user_id"));
    assertEquals("SUCCEEDED", audit.get("outcome"));
  }

  @Test
  @DisplayName("한 페이지는 50건이고 페이지마다 감사 로그가 남는다")
  void pagination() {
    UUID userId = insertUser();
    for (int i = 0; i < 60; i++) {
      insertRun(userId, "2026-10-01T00:%02d:00Z".formatted(i));
    }
    String token = operatorToken();

    JsonNode first = json(admin(get(ADMIN + "/users/" + userId + "/activity?page=0"), token));
    JsonNode second = json(admin(get(ADMIN + "/users/" + userId + "/activity?page=1"), token));

    assertEquals(50, first.get("items").size());
    assertTrue(first.get("hasNext").asBoolean());
    assertEquals(11, second.get("items").size()); // 달리기 10 + 가입 1
    assertFalse(second.get("hasNext").asBoolean());
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_audit_log WHERE kind = 'VIEW_ACTIVITY'", Integer.class));
  }

  @Test
  @DisplayName("없는 유저는 404이고 VIEW_ACTIVITY 실패로 남는다")
  void notFound() {
    MvcResult result =
        admin(get(ADMIN + "/users/" + UUID.randomUUID() + "/activity"), operatorToken());

    assertEquals(404, result.getResponse().getStatus());
    assertEquals("USER_NOT_FOUND", errorCode(result));
    Map<String, Object> audit = jdbc.queryForMap("SELECT kind, outcome FROM admin_audit_log");
    assertEquals("VIEW_ACTIVITY", audit.get("kind"));
    assertEquals("FAILED", audit.get("outcome"));
  }

  @Test
  @DisplayName("요청마다 route 틀로 access 로그가 남고 원문 userId는 남지 않는다")
  void accessLog(CapturedOutput output) {
    UUID userId = insertUser();

    admin(get(ADMIN + "/users/" + userId + "/activity"), operatorToken());

    assertTrue(
        output.getAll().contains("GET /api/v1/admin/users/{userId}/activity 200"), output.getAll());
    assertFalse(output.getAll().contains("/api/v1/admin/users/" + userId));
  }

  /** 가입(동의·세션·온보딩 체중), 토큰 갱신 한 번, 달리기 둘(하나는 체크인), 체중 기록, push 기기. */
  private UUID givenActiveUser() {
    JsonNode pair = signedUp();
    UUID userId = UUID.fromString(pair.get("userId").asText());
    assertEquals(200, refresh(pair.get("refreshToken").asText()).getResponse().getStatus());
    UUID checked = insertRun(userId, "2026-10-27T22:00:00Z");
    insertRun(userId, "2026-10-28T22:00:00Z");
    jdbc.update(
        "INSERT INTO check_ins (run_id, pain, fatigue, recorded_at) VALUES (?, false, 3, TIMESTAMPTZ '2026-10-27 23:00:00+00')",
        checked);
    jdbc.update(
        """
        INSERT INTO weight_records (id, user_id, measured_at, measured_at_exact, zone_id, local_date, weight_kg, source,
            entry_point, created_at, updated_at, change_seq)
        VALUES (?, ?, now(), '2026-10-28T00:00:00Z', 'Asia/Seoul', CURRENT_DATE, 173.5 / 2.5, 'MANUAL', 'RECORDS',
            now(), now(), 999)""",
        UUID.randomUUID(),
        userId);
    jdbc.update(
        """
        INSERT INTO push_devices (user_id, device_id, platform, fcm_token, app_version, registered_at, last_seen_at)
        VALUES (?, ?, 'ANDROID', ?, '1.0.0', now(), now())""",
        userId,
        UUID.randomUUID(),
        FCM_TOKEN);
    return userId;
  }

  private int countWhere(String fromWhere, UUID userId) {
    Integer n = jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Integer.class, userId);
    return n == null ? 0 : n;
  }

  private UUID insertUser() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), TIMESTAMPTZ '2026-09-01 00:00:00+00', 'ACTIVE', now(), CURRENT_DATE,
            '0123456789abcdef')
        """,
        id,
        "google-" + id);
    return id;
  }

  private UUID insertRun(UUID userId, String startedAt) {
    UUID runId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', ?::timestamptz, 'Asia/Seoul', DATE '2026-10-27',
            DATE '2026-10-26', '{}', now())""",
        runId,
        userId,
        startedAt);
    return runId;
  }
}
