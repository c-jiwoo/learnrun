package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * S15P31E104-623: 운영자 QA용 러닝 기록 넣기. 앱 run 업로드 경로로 저장돼 앱 내려받기(GET /me/runs)에 보이고, 거리 이정표·감사 로그·넣은
 * run 표시가 남는지 본다. 시계는 {@link #START}(2026-11-02 12:00 서울)다.
 */
class AdminQaRunIntegrationTest extends AdminApiTest {
  private static final Instant LATEST = START.minus(Duration.ofHours(3));

  @Test
  @DisplayName("거리 고정 스테이지에 3개를 넣으면 앱이 내려받을 수 있는 완료 기록과 넘은 이정표가 생기고 감사 로그에 남는다")
  void injectsDistanceRuns() {
    JsonNode user = signedUp();
    UUID userId = UUID.fromString(user.get("userId").asText());
    distanceStage(userId);

    MvcResult result = inject(operatorToken(), userId, body(5.0, 30, 3, 2, "QA 기록 화면 확인"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode json = json(result);
    assertEquals(3, json.get("runIds").size());
    List<String> keys = new ArrayList<>();
    json.get("milestoneKeys").forEach(k -> keys.add(k.asText()));
    // 15km: 에펠탑·한라산·에베레스트·마리아나 해구.
    assertEquals(List.of("EIFFEL_TOWER", "HALLASAN", "EVEREST", "MARIANA_TRENCH"), keys);

    UUID first = UUID.fromString(json.get("runIds").get(0).asText());
    Map<String, Object> run =
        jdbc.queryForMap(
            "SELECT kind, completed, ended_at, started_at, judgement_status FROM runs WHERE id = ?",
            first);
    assertEquals("MAINTENANCE", run.get("kind"));
    assertEquals(true, run.get("completed"));
    assertEquals("NOT_APPLICABLE", run.get("judgement_status"));
    assertEquals(
        LATEST.minus(Duration.ofDays(4)), ((java.sql.Timestamp) run.get("started_at")).toInstant());
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM runs r JOIN admin_qa_runs q ON q.run_id = r.id"
                + " WHERE r.user_id = ? AND r.ended_at IS NOT NULL",
            Integer.class,
            userId));
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM run_target_distance_measurements m JOIN runs r ON r.id = m.run_id"
                + " WHERE r.user_id = ?",
            Integer.class,
            userId));
    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT count(*) FROM distance_milestones WHERE user_id = ?", Integer.class, userId));
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, target_user_id, reason, outcome FROM admin_audit_log");
    assertEquals("INJECT_RUNS", audit.get("kind"));
    assertEquals(userId, audit.get("target_user_id"));
    assertEquals("QA 기록 화면 확인", audit.get("reason"));
    assertEquals("SUCCEEDED", audit.get("outcome"));

    // 앱은 GET /me/runs로 받는다. 네 영역이 모두 차 있어야 결과 화면이 그려진다.
    MvcResult page = call(get(API + "/me/runs"), null, user.get("accessToken").asText());
    assertEquals(200, page.getResponse().getStatus(), body(page));
    JsonNode items = json(page).get("items");
    assertEquals(3, items.size());
    for (JsonNode item : items) {
      assertFalse(item.get("tracking").isNull());
      assertFalse(item.get("report").isNull());
      assertFalse(item.get("judgement").isNull());
      JsonNode tracking = item.get("tracking");
      assertEquals(5000.0, tracking.get("distanceMeters").asDouble(), 1e-6);
      assertEquals(5, tracking.get("splits").size());
      assertTrue(tracking.get("routePoints").size() > 100);
      double splitSum = 0;
      for (JsonNode split : tracking.get("splits")) splitSum += split.get("movingMs").asLong();
      assertEquals(1_800_000, splitSum, 1e-6);
    }
  }

  @Test
  @DisplayName("늘리기 여정은 고정 시간 안 거리를 같이 넣고 여정 값을 시작 기록에 담는다")
  void injectsExtendJourneyRun() {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    UUID journeyId = extendStage(userId);

    MvcResult result = inject(operatorToken(), userId, body(2.0, 12, 1, 1, "QA 늘리기"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    UUID runId = UUID.fromString(json(result).get("runIds").get(0).asText());
    assertEquals(
        journeyId.toString(),
        jdbc.queryForObject(
            "SELECT start_snapshot ->> 'journeyId' FROM runs WHERE id = ?", String.class, runId));
    Map<String, Object> fixed =
        jdbc.queryForMap(
            "SELECT fixed_duration_ms, distance_meters FROM run_fixed_time_distance_measurements"
                + " WHERE run_id = ?",
            runId);
    assertEquals(600_000L, ((Number) fixed.get("fixed_duration_ms")).longValue());
    assertTrue(((Number) fixed.get("distance_meters")).doubleValue() > 1500);
    assertEquals(
        "true",
        jdbc.queryForObject(
            "SELECT report ->> 'passed' FROM runs WHERE id = ?", String.class, runId));
  }

  @Test
  @DisplayName("스테이지가 없거나 없는 유저면 실패로 감사 로그에 남고, 범위를 벗어난 값은 400이다")
  void failures() {
    String token = operatorToken();
    UUID noStage = UUID.fromString(signedUp().get("userId").asText());

    MvcResult notReady = inject(token, noStage, body(5.0, 30, 1, 1, "QA"));
    assertEquals(422, notReady.getResponse().getStatus(), body(notReady));
    assertEquals("STAGE_NOT_READY", errorCode(notReady));
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, outcome, failure_code FROM admin_audit_log");
    assertEquals("INJECT_RUNS", audit.get("kind"));
    assertEquals("FAILED", audit.get("outcome"));
    assertEquals("STAGE_NOT_READY", audit.get("failure_code"));

    MvcResult missing = inject(token, UUID.randomUUID(), body(5.0, 30, 1, 1, "QA"));
    assertEquals(404, missing.getResponse().getStatus());
    assertEquals("USER_NOT_FOUND", errorCode(missing));

    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    distanceStage(userId);
    // 1km 1분은 페이스 범위 밖이다.
    MvcResult tooFast = inject(token, userId, body(1.0, 1, 1, 1, "QA"));
    assertEquals(400, tooFast.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", errorCode(tooFast));
    Map<String, Object> future = body(5.0, 30, 1, 1, "QA");
    future.put("latestStartedAt", START.minus(Duration.ofMinutes(10)).toString());
    MvcResult notEnded = inject(token, userId, future);
    assertEquals(400, notEnded.getResponse().getStatus());
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM admin_qa_runs", Integer.class).intValue());
  }

  private MvcResult inject(String token, UUID userId, Map<String, Object> body) {
    return admin(post(ADMIN + "/users/" + userId + ":inject-runs"), body, token);
  }

  private static Map<String, Object> body(
      double distanceKm, int minutes, int count, int intervalDays, String reason) {
    Map<String, Object> body = new HashMap<>();
    body.put("latestStartedAt", LATEST.toString());
    body.put("distanceKm", distanceKm);
    body.put("durationMinutes", minutes);
    body.put("count", count);
    body.put("intervalDays", intervalDays);
    body.put("aiFeedback", false);
    body.put("reason", reason);
    return body;
  }

  private String body(MvcResult result) {
    try {
      return result.getResponse().getContentAsString();
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  /** 첫 측정 run·측정 결과를 넣는다(외래 키 순서). */
  private UUID measurement(UUID userId, String axis) {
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
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, now(), ?, 1, now())""",
        measurementId,
        userId,
        runId,
        axis);
    return measurementId;
  }

  /** 여정 없는 거리 고정 3km(목표 기록 20분) 스테이지. 목표 페이스는 1km 5분 50초~6분 10초다. */
  private void distanceStage(UUID userId) {
    UUID measurementId = measurement(userId, "DISTANCE");
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at)
        VALUES (?, 2, now(), 'DISTANCE', '{"axis":"DISTANCE","distanceMeters":3000,"targetTimeMs":1200000}', NULL,
            '{"fastSecPerKm":350,"slowSecPerKm":370}', ?, 1, '{"axis":"DISTANCE","distanceMeters":2000}', ?, 0,
            DATE '2026-10-26', 1, now())""",
        userId,
        UUID.randomUUID(),
        measurementId);
  }

  /** 늘리기 여정의 시간 고정 10분 안 1.5km 스테이지. */
  private UUID extendStage(UUID userId) {
    UUID measurementId = measurement(userId, "DURATION");
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, recommended_first_goal, reason,
            recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', '{"axis":"DURATION","durationMs":600000}'::jsonb, 'r',
            '{"fastSecPerKm":300,"slowSecPerKm":400}'::jsonb, 'INITIAL_SELECTION', 'AWAITING_SELECTION', 0, now())
        """,
        reservation,
        userId,
        measurementId);
    UUID ladderId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, source, ladder_reservation_id, basis_measurement_id,
            first_stage_number, first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, updated_at)
        VALUES (?, ?, 'DURATION', 'FIRST_ASSESSMENT', ?, ?, 1, '{"axis":"DURATION","durationMs":600000}'::jsonb,
            '{"fastSecPerKm":300,"slowSecPerKm":400}'::jsonb, 10, 'stage-2.0.0', now(), now(), now())
        """,
        ladderId,
        userId,
        reservation,
        measurementId);
    UUID journeyId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO journeys (id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count,
            start_basis, started_at, revision, updated_at)
        VALUES (?, ?, 'EXTEND', 'DURATION', '{"axis":"DURATION","durationMs":600000}'::jsonb,
            '{"axis":"DURATION","durationMs":1800000}'::jsonb, ?, 10, 'MEASUREMENT', now(), 0, now())
        """,
        journeyId,
        userId,
        ladderId);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week,
            revision, updated_at, journey_id, journey_kind)
        VALUES (?, 1, now(), 'DURATION', '{"axis":"DURATION","durationMs":600000,"distanceMeters":1500}'::jsonb,
            '{"fastSecPerKm":300,"slowSecPerKm":400}'::jsonb, ?, 1, '{"axis":"DURATION","durationMs":600000}'::jsonb,
            ?, 0, DATE '2026-10-26', 0, now(), ?, 'EXTEND')
        """,
        userId,
        ladderId,
        measurementId,
        journeyId);
    assertNotNull(journeyId);
    return journeyId;
  }
}
