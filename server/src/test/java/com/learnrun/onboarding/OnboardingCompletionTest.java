package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.util.HashMap;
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
 * T047: {@code PUT /me/onboarding}의 COMPLETED 저장 조건(data-model 2절, FR-024·SC-002). 프로필에 경험·맞춤 질문
 * 답·축·주간 빈도가 있어야 하고, RECORD면 목표 거리도 있어야 한다(422 ONBOARDING_INCOMPLETE). WEIGHT 축도 완료할 수 있고 현재 체중은
 * 서버가 검사하지 않는다(2026-10-29, T100). Docker 없이 도는 embedded PostgreSQL 기반이다.
 */
class OnboardingCompletionTest extends EmbeddedPostgresSpringTest {
  private static final String ONBOARDING = API + "/me/onboarding";

  private String accessToken;
  private UUID userId;

  @BeforeEach
  void signUp() {
    accessToken = signedUp().get("accessToken").asText();
    userId = UUID.fromString(json(send(get(API + "/me/profile"), null)).at("/user/id").asText());
  }

  @Test
  @DisplayName("필수 값이 모두 있으면 완료한다")
  void completesWithRequiredValues() {
    patchProfile(required());

    MvcResult result = putCompleted();

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertEquals("COMPLETED", json(result).get("lastSavedStep").asText());
  }

  @Test
  @DisplayName("프로필이 비어 있으면 422 ONBOARDING_INCOMPLETE다")
  void rejectsEmptyProfile() {
    MvcResult result = putCompleted();

    assertRejected(result, "ONBOARDING_INCOMPLETE", "experience");
    assertEquals(0, json(send(get(ONBOARDING), null)).get("revision").asLong());
  }

  @Test
  @DisplayName("주간 빈도가 없으면 422 ONBOARDING_INCOMPLETE다")
  void rejectsMissingWeeklyFrequency() {
    Map<String, Object> fields = required();
    fields.remove("weeklyFrequency");
    patchProfile(fields);

    assertRejected(putCompleted(), "ONBOARDING_INCOMPLETE", "weeklyFrequency");
  }

  @Test
  @DisplayName("기록 줄이기인데 목표 거리가 없으면 422 ONBOARDING_INCOMPLETE다")
  void rejectsRecordWithoutTargetDistance() {
    Map<String, Object> fields = required();
    fields.put("axis", "RECORD");
    fields.put("targetDistanceMeters", 5_000.0);
    fields.put("goal", Map.of("axis", "RECORD", "distanceMeters", 5_000.0));
    patchProfile(fields);
    // 앱을 거치지 않은 이전 값처럼 목표 거리만 비운다.
    jdbc.update("UPDATE user_profiles SET target_distance_meters = NULL WHERE user_id = ?", userId);

    assertRejected(putCompleted(), "ONBOARDING_INCOMPLETE", "targetDistanceMeters");
  }

  @Test
  @DisplayName("체중 줄이기 축도 완료한다")
  void completesWithWeightAxis() {
    Map<String, Object> fields = required();
    fields.put("axis", "WEIGHT");
    fields.put("currentWeightKg", 70.0);
    patchProfile(fields);

    MvcResult result = putCompleted();

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertEquals("COMPLETED", json(result).get("lastSavedStep").asText());
  }

  @Test
  @DisplayName("체중 줄이기의 현재 체중은 서버가 검사하지 않는다")
  void completesWithWeightAxisWithoutCurrentWeight() {
    Map<String, Object> fields = required();
    fields.put("axis", "WEIGHT");
    patchProfile(fields);

    MvcResult result = putCompleted();

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  // 순서상 주간 빈도가 마지막이라 001 잠금(주간 빈도가 있으면 축·목표 PATCH 금지)에 걸리지 않게 한 번에 보낸다.
  private Map<String, Object> required() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("experience", "NEW");
    fields.put("continuousRunAnswerMinutes", 5);
    fields.put("axis", "DURATION");
    fields.put("weeklyFrequency", 2);
    return fields;
  }

  private void patchProfile(Map<String, Object> fields) {
    MvcResult result =
        send(patch(API + "/me/profile"), Map.of("mutationId", UUID.randomUUID(), "fields", fields));
    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  private MvcResult putCompleted() {
    Map<String, Object> progress = new HashMap<>();
    progress.put("lastSavedStep", "COMPLETED");
    progress.put("startedAt", "2026-11-02T03:00:00Z");
    progress.put("lastSavedAt", "2026-11-02T03:04:00Z");
    progress.put("completedAt", "2026-11-02T03:05:00Z");
    progress.put("runAnswerChoice", "FROM_5_TO_10");
    progress.put("recommendedAxis", "DURATION");
    progress.put("axisKeptDefault", true);
    progress.put("recommendedWeeklyFrequency", 2);
    progress.put("weeklyFrequencyKeptDefault", true);
    progress.put("reminderOutcome", "SKIPPED");
    return send(
        put(ONBOARDING),
        Map.of("mutationId", UUID.randomUUID(), "baseRevision", 0, "progress", progress));
  }

  private void assertRejected(MvcResult result, String code, String field) {
    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode details = json(result).at("/error/details");
    assertEquals(code, details.get("code").asText());
    assertEquals(field, details.get("field").asText());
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
