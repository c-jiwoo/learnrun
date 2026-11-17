package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

  @Test
  @DisplayName("첫 측정 전 계정은 첫 측정·첫 여정을 앱과 같은 순서로 만든 뒤 그 스테이지로 기록을 넣는다")
  void completesFirstAssessmentBeforeInjecting() {
    JsonNode user = signedUp();
    UUID userId = UUID.fromString(user.get("userId").asText());
    String access = user.get("accessToken").asText();
    onboard(access, "DURATION", Map.of("axis", "DURATION", "durationMs", 2_100_000));

    MvcResult result = inject(operatorToken(), userId, body(5.0, 30, 3, 2, "QA 첫 측정"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode first = json(result).get("firstAssessment");
    assertEquals("DURATION", first.get("axis").asText());
    assertEquals("EXTEND", first.get("journeyKind").asText());
    assertEquals(2_100_000, first.at("/firstStageGoal/durationMs").asLong());
    UUID assessmentRun = UUID.fromString(first.get("runId").asText());

    // 앱이 처음 복원 때 받는 기반 상태. 스테이지 1·여정·적용한 제안·유효 첫 측정이 있다.
    MvcResult foundation = call(get(API + "/me/foundation"), null, access);
    assertEquals(200, foundation.getResponse().getStatus(), body(foundation));
    JsonNode state = json(foundation);
    JsonNode stage = state.get("stage");
    assertEquals(1, stage.get("currentStageNumber").asInt());
    assertEquals("EXTEND", stage.get("journeyKind").asText());
    assertEquals(
        first.at("/firstStageGoal/distanceMeters").asDouble(),
        stage.at("/maintenanceGoal/distanceMeters").asDouble(),
        1e-9);
    assertEquals(1, state.get("journeys").size());
    assertEquals("APPLIED", state.at("/ladderReservations/0/status").asText());
    JsonNode measurement = state.at("/measurements/0");
    assertEquals("FIRST", measurement.get("type").asText());
    assertTrue(measurement.get("valid").asBoolean());
    assertEquals(assessmentRun.toString(), measurement.get("runId").asText());

    // 앱 복원(GET /me/stage-ladders)이 받는 사다리. 004 계약이라 여기서는 표를 본다.
    assertEquals(
        "FIRST_ASSESSMENT",
        jdbc.queryForObject(
            "SELECT source FROM stage_ladders WHERE id = ?",
            String.class,
            UUID.fromString(stage.get("ladderId").asText())));
    assertEquals(1, count("weekly_run_guides", userId), "첫 주 안내도 앱처럼 만든다");

    // 앱은 프로필 목표와 여정이 다르면 목표 변경 여정을 만든다. 여정 목표를 프로필 최종 목표로 저장한다.
    Map<String, Object> profile =
        jdbc.queryForMap(
            "SELECT axis, goal ->> 'durationMs' AS duration, goal ->> 'distanceMeters' AS distance"
                + " FROM user_profiles WHERE user_id = ?",
            userId);
    assertEquals("DURATION", profile.get("axis"));
    assertEquals("2100000", profile.get("duration"));
    assertEquals(
        first.at("/journeyGoal/distanceMeters").asDouble(),
        Double.parseDouble((String) profile.get("distance")),
        1e-9);

    // 측정 run은 가장 이른 기록보다 먼저 끝나고 넣은 run으로 표시된다. 유지 달리기는 첫 여정 스테이지 값으로 들어간다.
    Map<String, Object> run =
        jdbc.queryForMap("SELECT kind, ended_at FROM runs WHERE id = ?", assessmentRun);
    assertEquals("ASSESSMENT", run.get("kind"));
    UUID earliest = UUID.fromString(json(result).get("runIds").get(0).asText());
    Map<String, Object> maintenance =
        jdbc.queryForMap(
            "SELECT started_at, start_snapshot ->> 'ladderId' AS ladder, completed FROM runs WHERE id = ?",
            earliest);
    assertTrue(
        ((java.sql.Timestamp) run.get("ended_at"))
            .toInstant()
            .isBefore(((java.sql.Timestamp) maintenance.get("started_at")).toInstant()));
    assertEquals(stage.get("ladderId").asText(), maintenance.get("ladder"));
    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_qa_runs q JOIN runs r ON r.id = q.run_id WHERE r.user_id = ?",
            Integer.class,
            userId));
    List<String> kinds =
        jdbc.queryForList(
            "SELECT kind FROM admin_audit_log WHERE outcome = 'SUCCEEDED' ORDER BY occurred_at, kind",
            String.class);
    assertTrue(kinds.contains("COMPLETE_FIRST_ASSESSMENT"), kinds.toString());
    assertTrue(kinds.contains("INJECT_RUNS"), kinds.toString());

    // 스테이지가 생겼으니 다시 넣으면 첫 측정은 하지 않는다.
    Map<String, Object> again = body(5.0, 30, 1, 1, "QA 다시");
    again.put("latestStartedAt", LATEST.plus(Duration.ofHours(1)).toString());
    MvcResult second = inject(operatorToken(), userId, again);
    assertEquals(200, second.getResponse().getStatus(), body(second));
    assertTrue(json(second).get("firstAssessment").isNull());
  }

  @Test
  @DisplayName("거리 고정 기록 목표가 30단계로 닿지 않으면 닿을 수 있는 값을 1분 단위로 맞춘 여정을 만든다")
  void completesReduceJourney() {
    JsonNode user = signedUp();
    UUID userId = UUID.fromString(user.get("userId").asText());
    onboard(
        user.get("accessToken").asText(),
        "DISTANCE",
        Map.of("axis", "DISTANCE", "distanceMeters", 10_000.0, "targetTimeMs", 1_800_000));

    MvcResult result = inject(operatorToken(), userId, body(5.0, 35, 1, 1, "QA 줄이기"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode first = json(result).get("firstAssessment");
    assertEquals("REDUCE", first.get("journeyKind").asText());
    assertEquals(10_000.0, first.at("/journeyGoal/distanceMeters").asDouble(), 1e-9);
    assertEquals(0, first.at("/journeyGoal/targetTimeMs").asLong() % 60_000);
    assertTrue(first.at("/journeyGoal/targetTimeMs").asLong() > 1_800_000);
  }

  @Test
  @DisplayName("첫 측정 완료를 끄거나 온보딩 전이거나 기록 초기화 전 시각이면 아무것도 만들지 않고 실패한다")
  void firstAssessmentFailures() {
    String token = operatorToken();
    JsonNode user = signedUp();
    UUID userId = UUID.fromString(user.get("userId").asText());
    onboard(
        user.get("accessToken").asText(),
        "DURATION",
        Map.of("axis", "DURATION", "durationMs", 1_800_000));

    Map<String, Object> off = body(5.0, 30, 1, 1, "QA");
    off.put("completeFirstAssessmentIfMissing", false);
    MvcResult disabled = inject(token, userId, off);
    assertEquals(422, disabled.getResponse().getStatus(), body(disabled));
    assertEquals("STAGE_NOT_READY", errorCode(disabled));

    jdbc.update(
        "UPDATE users SET data_reset_at = ? WHERE id = ?",
        java.sql.Timestamp.from(LATEST.minus(Duration.ofMinutes(30))),
        userId);
    MvcResult stale = inject(token, userId, body(5.0, 30, 1, 1, "QA"));
    assertEquals(400, stale.getResponse().getStatus(), body(stale));
    assertEquals("VALIDATION_FAILED", errorCode(stale));
    assertEquals(0, count("runs", userId));
    assertEquals(0, count("measurement_results", userId));
    assertNull(
        jdbc.queryForList("SELECT 1 FROM stage_states WHERE user_id = ?", userId).stream()
            .findFirst()
            .orElse(null));
  }

  @Test
  @DisplayName("첫 실력 측정 완료만 하면 기록 없이 첫 측정·첫 여정이 생기고, 다시 하면 409, 운영자 토큰이 없으면 401이다")
  void completesFirstAssessmentOnly() {
    JsonNode user = signedUp();
    UUID userId = UUID.fromString(user.get("userId").asText());
    String access = user.get("accessToken").asText();
    onboard(access, "DURATION", Map.of("axis", "DURATION", "durationMs", 2_100_000));
    String path = ADMIN + "/users/" + userId + ":complete-first-assessment";

    MvcResult anonymous = admin(post(path), Map.of("reason", "QA"), null);
    assertEquals(401, anonymous.getResponse().getStatus(), body(anonymous));

    MvcResult result = admin(post(path), Map.of("reason", "QA 첫 측정 건너뛰기"), operatorToken());

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode first = json(result);
    assertEquals("EXTEND", first.get("journeyKind").asText());
    assertTrue(Instant.parse(first.get("measuredAt").asText()).isBefore(START));
    MvcResult foundation = call(get(API + "/me/foundation"), null, access);
    JsonNode state = json(foundation);
    assertEquals(1, state.at("/stage/currentStageNumber").asInt());
    assertEquals("FIRST", state.at("/measurements/0/type").asText());
    assertEquals(first.get("runId").asText(), state.at("/measurements/0/runId").asText());
    assertEquals(1, count("runs", userId), "측정 run만 생긴다");
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_qa_runs WHERE run_id = ?",
            Integer.class,
            UUID.fromString(first.get("runId").asText())));
    assertEquals(
        List.of("COMPLETE_FIRST_ASSESSMENT"),
        jdbc.queryForList(
            "SELECT kind FROM admin_audit_log WHERE outcome = 'SUCCEEDED' AND target_user_id = ?"
                + " AND kind <> 'VIEW_USER'",
            String.class,
            userId));

    MvcResult again = admin(post(path), Map.of("reason", "QA 다시"), operatorToken());
    assertEquals(409, again.getResponse().getStatus(), body(again));
    assertEquals("FIRST_ASSESSMENT_DONE", errorCode(again));
    assertEquals(1, count("runs", userId));
  }

  /** 앱 온보딩을 마친 프로필(러닝 경험·목표·주간 2회). */
  private void onboard(String accessToken, String axis, Map<String, Object> goal) {
    Map<String, Object> fields = new HashMap<>();
    fields.put("experience", "PAST");
    fields.put("axis", axis);
    fields.put("goal", goal);
    fields.put("weeklyFrequency", 2);
    MvcResult result =
        call(
            patch(API + "/me/profile"),
            Map.of("mutationId", UUID.randomUUID().toString(), "fields", fields),
            accessToken);
    assertEquals(200, result.getResponse().getStatus(), body(result));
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
