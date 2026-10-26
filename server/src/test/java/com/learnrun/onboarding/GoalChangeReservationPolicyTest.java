package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T072: 스테이지가 생긴 계정은 주간 빈도를 {@code PATCH /me/profile}로 바로 바꾸지 못하고 목표 변경 예약으로만 바꾼다(422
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
  }

  @Test
  @DisplayName("스테이지가 있으면 주간 빈도 직접 변경은 422 RESERVATION_REQUIRED다")
  void rejectsFrequencyPatchWithStage() {
    assertReservationRequired(patchProfile(Map.of("weeklyFrequency", 3)), "weeklyFrequency");
  }

  @Test
  @DisplayName("스테이지가 있어도 예약 대상이 아닌 필드는 바로 바뀐다")
  void acceptsOtherFieldsWithStage() {
    MvcResult result = patchProfile(Map.of("autoPause", false));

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
