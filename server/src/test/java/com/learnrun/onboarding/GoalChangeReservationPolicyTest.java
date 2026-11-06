package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T072·T099: 스테이지가 생긴 계정은 주간 빈도를 {@code PATCH /me/profile}로 바로 바꾸지 못하고 목표 변경 예약으로만 바꾼다(422
 * RESERVATION_REQUIRED, research R5). 축·목표 값은 FR-018 개정(2026-10-21)으로 바로 바뀐다(001 T153). 예약({@code
 * POST /me/foundation:sync})의 범위 밖 목표는 T094 {@link GoalChangeRangeValidationTest}가 본다.
 */
class GoalChangeReservationPolicyTest extends EmbeddedPostgresSpringTest {
  private String accessToken;
  private UUID userId;

  @BeforeEach
  void signUpWithStage() {
    accessToken = signedUp().get("accessToken").asText();
    userId = UUID.fromString(json(send(get(API + "/me/profile"), null)).at("/user/id").asText());
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("experience", "NEW");
    fields.put("continuousRunAnswerMinutes", 5);
    fields.put("axis", "DURATION");
    fields.put("goal", Map.of("axis", "DURATION", "durationMs", 1_800_000L));
    fields.put("weeklyFrequency", 2);
    assertEquals(200, patchProfile(fields).getResponse().getStatus());
    givenStage();
  }

  @Test
  @DisplayName("스테이지가 있어도 축·목표 값 직접 변경은 바로 바뀐다(FR-018 개정)")
  void acceptsAxisAndGoalPatchWithStage() {
    MvcResult result =
        patchProfile(
            Map.of(
                "axis", "DISTANCE", "goal", Map.of("axis", "DISTANCE", "distanceMeters", 3000.0)));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertEquals(
        "DISTANCE", json(send(get(API + "/me/profile"), null)).at("/profile/fields/axis").asText());
    assertEquals(3000.0, profile().at("/fields/goal/distanceMeters").asDouble());
    assertEquals(0, count("goal_change_reservations", userId));
    assertEquals(
        "DURATION",
        jdbc.queryForObject(
            "SELECT axis FROM stage_states WHERE user_id = ?", String.class, userId));
  }

  @ParameterizedTest(name = "{index}: {1}")
  @MethodSource("invalidGoalsWithStage")
  void rejectsOutOfRangeGoalWithStage(Map<String, Object> fields, String code, String field) {
    JsonNode before = profile();

    MvcResult result = patchProfile(fields);

    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals(code, error.get("code").asText());
    assertEquals(code, error.at("/details/code").asText());
    assertEquals(field, error.at("/details/field").asText());
    assertEquals(before, profile());
    assertEquals(0, count("goal_change_reservations", userId));
  }

  static Stream<Arguments> invalidGoalsWithStage() {
    return Stream.of(
        Arguments.of(
            Map.of("goal", Map.of("axis", "DURATION", "durationMs", 1L)),
            "DURATION_OUT_OF_RANGE",
            "goal.durationMs"),
        Arguments.of(
            Map.of("goal", Map.of("axis", "DURATION", "durationMs", 720_000L)),
            "DURATION_STEP_MISMATCH",
            "goal.durationMs"),
        Arguments.of(
            Map.of(
                "axis", "DISTANCE", "goal", Map.of("axis", "DISTANCE", "distanceMeters", 5300.0)),
            "DISTANCE_STEP_MISMATCH",
            "goal.distanceMeters"),
        Arguments.of(
            Map.of(
                "axis",
                "RECORD",
                "targetDistanceMeters",
                5300.0,
                "goal",
                Map.of("axis", "RECORD", "distanceMeters", 5300.0)),
            "DISTANCE_STEP_MISMATCH",
            "targetDistanceMeters"),
        Arguments.of(
            Map.of(
                "axis",
                "RECORD",
                "targetDistanceMeters",
                5000.0,
                "goal",
                Map.of("axis", "RECORD", "distanceMeters", 5000.0, "targetTimeMs", 540_000L)),
            "TARGET_TIME_OUT_OF_RANGE",
            "goal.targetTimeMs"));
  }

  @Test
  @DisplayName("스테이지가 있어도 목표 값은 null로 비울 수 있고 예약을 만들지 않는다")
  void acceptsClearingGoalWithStage() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("goal", null);

    MvcResult result = patchProfile(fields);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertEquals(objectMapper.getNodeFactory().nullNode(), profile().at("/fields/goal"));
    assertEquals(0, count("goal_change_reservations", userId));
  }

  @Test
  @DisplayName("주간 빈도를 직접 PATCH하면 함께 보낸 목표도 일부 적용하지 않는다")
  void rejectedFrequencyDoesNotPartiallyApplyGoal() {
    JsonNode before = profile();

    MvcResult result =
        patchProfile(
            Map.of(
                "axis",
                "DISTANCE",
                "weeklyFrequency",
                3,
                "goal",
                Map.of("axis", "DISTANCE", "distanceMeters", 5000.0)));

    assertReservationRequired(result, "weeklyFrequency");
    assertEquals(before, profile());
  }

  private JsonNode profile() {
    return json(send(get(API + "/me/profile"), null)).get("profile");
  }

  @Test
  @DisplayName("스테이지가 있으면 주간 빈도 직접 변경은 422 RESERVATION_REQUIRED다")
  void rejectsFrequencyPatchWithStage() {
    assertReservationRequired(patchProfile(Map.of("weeklyFrequency", 3)), "weeklyFrequency");
  }

  @Test
  @DisplayName("스테이지가 있어도 예약 대상이 아닌 필드는 바로 바뀐다")
  void acceptsOtherFieldsWithStage() {
    MvcResult result = patchProfile(Map.of("friendNotificationPublic", true));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  // 첫 측정 달리기·측정 결과·스테이지 상태를 직접 넣는다(외래 키 순서).
  private void givenStage() {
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
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, now(), 'DURATION', 1, now())""",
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

  private void assertReservationRequired(MvcResult result, String field) {
    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("RESERVATION_REQUIRED", error.get("code").asText());
    assertEquals(field, error.at("/details/field").asText());
  }

  private MvcResult patchProfile(Map<String, Object> fields) {
    return send(
        patch(API + "/me/profile"), Map.of("mutationId", UUID.randomUUID(), "fields", fields));
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  private MvcResult send(MockHttpServletRequestBuilder builder, @Nullable Object body) {
    builder.header("Authorization", "Bearer " + accessToken);
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    return mockMvc.perform(builder).andReturn();
  }
}
