package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import org.springframework.test.web.servlet.MvcResult;

/**
 * T156: {@code PATCH /me/profile}이 축·목표·목표 거리를 바꿀 때 저장 전에 002 {@code GoalInputPolicy}로 범위를 검사한다.
 * 위반은 422이고 {@code error.code}와 {@code details.code}는 GoalValidationCode, {@code details.field}는
 * 프로필 필드 경로다.
 */
class ProfileGoalRangeTest extends EmbeddedPostgresSpringTest {
  private String accessToken;

  @BeforeEach
  void signUp() {
    accessToken = signedUp().get("accessToken").asText();
  }

  @Test
  @DisplayName("범위 밖 시간 목표는 422 DURATION_OUT_OF_RANGE이고 저장하지 않는다")
  void rejectsDurationOutOfRange() {
    MvcResult result =
        patchProfile(
            Map.of("axis", "DURATION", "goal", Map.of("axis", "DURATION", "durationMs", 1L)));

    assertViolation(result, "DURATION_OUT_OF_RANGE", "goal.durationMs");
    // 422면 아무 필드도 저장하지 않는다.
    JsonNode fields = profileFields();
    assertTrue(
        fields.path("axis").isNull() || fields.path("axis").isMissingNode(), fields.toString());
  }

  @Test
  @DisplayName("기록 축의 범위 밖 목표 거리는 422와 field를 준다")
  void rejectsRecordDistanceOutOfRange() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("axis", "RECORD");
    fields.put("targetDistanceMeters", 100.0);
    fields.put("goal", Map.of("axis", "RECORD", "distanceMeters", 100.0, "targetTimeMs", 60_000L));

    MvcResult result = patchProfile(fields);

    assertViolation(result, "DISTANCE_OUT_OF_RANGE", "targetDistanceMeters");
  }

  @Test
  @DisplayName("체중 축은 현재 체중이 아직 없어도 목표를 저장한다(현재 체중은 011 체중 기록이 채운다)")
  void acceptsWeightGoalWithoutCurrentWeight() {
    MvcResult result = patchProfile(weightGoal(60.0));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  @Test
  @DisplayName("저장된 현재 체중보다 낮지 않은 목표 체중은 422 TARGET_WEIGHT_NOT_LOWER다")
  void rejectsTargetWeightNotLower() {
    assertEquals(200, patchProfile(Map.of("currentWeightKg", 70.0)).getResponse().getStatus());

    assertViolation(
        patchProfile(weightGoal(75.0)), "TARGET_WEIGHT_NOT_LOWER", "goal.targetWeightKg");
  }

  @Test
  @DisplayName("현재 체중만 바꾸면 목표 체중보다 낮아져도 막지 않는다")
  void acceptsCurrentWeightOnlyBelowTarget() {
    assertEquals(200, patchProfile(Map.of("currentWeightKg", 70.0)).getResponse().getStatus());
    assertEquals(200, patchProfile(weightGoal(65.0)).getResponse().getStatus());

    MvcResult result = patchProfile(Map.of("currentWeightKg", 60.0));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  private static Map<String, Object> weightGoal(double targetWeightKg) {
    return Map.of(
        "axis",
        "WEIGHT",
        "goal",
        Map.of("axis", "WEIGHT", "targetWeightKg", targetWeightKg, "periodWeeks", 8));
  }

  @Test
  @DisplayName("범위 안 목표는 저장된다")
  void acceptsGoalInRange() {
    MvcResult result =
        patchProfile(
            Map.of(
                "axis", "DURATION", "goal", Map.of("axis", "DURATION", "durationMs", 1_800_000L)));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  @Test
  @DisplayName("축·목표·목표 거리를 보내지 않으면 범위를 다시 검사하지 않는다")
  void skipsCheckWhenGoalUntouched() {
    jdbc.update(
        "UPDATE user_profiles SET axis = 'DURATION', goal = CAST(? AS jsonb)",
        "{\"axis\":\"DURATION\",\"durationMs\":1}");

    MvcResult result = patchProfile(Map.of("friendNotificationPublic", true));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  private void assertViolation(MvcResult result, String code, String field) {
    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals(code, error.get("code").asText());
    assertEquals(code, error.at("/details/code").asText());
    assertEquals(field, error.at("/details/field").asText());
  }

  @SneakyThrows
  private MvcResult patchProfile(Map<String, Object> fields) {
    return mockMvc
        .perform(
            patch(API + "/me/profile")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("mutationId", UUID.randomUUID(), "fields", fields))))
        .andReturn();
  }

  @SneakyThrows
  private JsonNode profileFields() {
    MvcResult result =
        mockMvc
            .perform(get(API + "/me/profile").header("Authorization", "Bearer " + accessToken))
            .andReturn();
    return json(result).at("/profile/fields");
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }
}
