package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T019: {@code GET/PUT /me/onboarding}(002 contracts/onboarding-api.yaml). 001 계약 검증기는 002 경로를 모르므로
 * 응답 키와 오류 코드를 직접 확인한다.
 */
class OnboardingControllerContractTest extends EmbeddedPostgresSpringTest {
  private static final String ONBOARDING = API + "/me/onboarding";
  private static final List<String> FIELDS =
      List.of(
          "lastSavedStep",
          "startedAt",
          "lastSavedAt",
          "completedAt",
          "runAnswerChoice",
          "recommendedAxis",
          "axisKeptDefault",
          "recommendedWeeklyFrequency",
          "weeklyFrequencyKeptDefault",
          "reminderOutcome");

  private String accessToken;

  @BeforeEach
  void signUp() {
    accessToken = signedUp().get("accessToken").asText();
  }

  @Test
  @DisplayName("시작하지 않은 계정은 lastSavedStep=null, revision=0 기본값을 받는다")
  void notStartedDefault() {
    MvcResult result = send(get(ONBOARDING), null);

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertHasContractKeys(body);
    assertTrue(body.get("lastSavedStep").isNull());
    assertEquals(0, body.get("revision").asLong());
  }

  @Test
  @DisplayName("저장하면 revision이 오르고 GET으로 같은 값을 받는다")
  void savesProgress() {
    JsonNode saved = json(send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, step("GOAL"))));

    assertEquals(1, saved.get("revision").asLong());
    assertEquals("GOAL", saved.get("lastSavedStep").asText());
    assertEquals("DURATION", saved.get("recommendedAxis").asText());
    JsonNode restored = json(send(get(ONBOARDING), null));
    assertHasContractKeys(restored);
    assertEquals(saved, restored);
  }

  @Test
  @DisplayName("baseRevision이 서버 revision과 다르면 409 REVISION_CONFLICT다")
  void staleRevision() {
    send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, step("EXPERIENCE")));

    MvcResult result = send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, step("GOAL")));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("REVISION_CONFLICT", errorCode(result));
  }

  @Test
  @DisplayName("같은 mutationId·같은 body는 원래 응답을, 다른 body는 409 MUTATION_CONFLICT를 준다")
  void idempotentMutation() {
    UUID mutationId = UUID.randomUUID();
    Map<String, Object> body = mutation(mutationId, 0, step("EXPERIENCE"));
    JsonNode first = json(send(put(ONBOARDING), body));

    JsonNode replay = json(send(put(ONBOARDING), body));
    MvcResult changed = send(put(ONBOARDING), mutation(mutationId, 0, step("GOAL")));

    assertEquals(first, replay);
    assertEquals(1, json(send(get(ONBOARDING), null)).get("revision").asLong());
    assertEquals(409, changed.getResponse().getStatus());
    assertEquals("MUTATION_CONFLICT", errorCode(changed));
  }

  @Test
  @DisplayName("lastSavedStep은 줄일 수 없다")
  void stepCannotDecrease() {
    send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, step("GOAL")));

    MvcResult result = send(put(ONBOARDING), mutation(UUID.randomUUID(), 1, step("EXPERIENCE")));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("ONBOARDING_STEP_DECREASED", errorCode(result));
  }

  @Test
  @DisplayName("COMPLETED 이후 변경은 409 ONBOARDING_ALREADY_COMPLETED다")
  void completedIsFinal() {
    // 완료하려면 프로필 필수 값이 있어야 한다(T054).
    send(
        patch(API + "/me/profile"),
        Map.of(
            "mutationId",
            UUID.randomUUID(),
            "fields",
            Map.of("experience", "NEW", "axis", "DURATION", "weeklyFrequency", 2)));
    Map<String, Object> completed = step("COMPLETED");
    completed.put("completedAt", "2026-11-02T03:05:00Z");
    send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, completed));

    MvcResult result = send(put(ONBOARDING), mutation(UUID.randomUUID(), 1, completed));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("ONBOARDING_ALREADY_COMPLETED", errorCode(result));
  }

  @Test
  @DisplayName("completedAt은 COMPLETED일 때만 넣을 수 있다")
  void completedAtNeedsCompletedStep() {
    Map<String, Object> progress = step("REMINDER");
    progress.put("completedAt", "2026-11-02T03:05:00Z");

    MvcResult result = send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, progress));

    assertEquals(400, result.getResponse().getStatus());
  }

  @Test
  @DisplayName("구버전 앱이 보낸 RUN_ANSWER·runAnswerChoice는 오류 없이 EXPERIENCE로 받고 답은 버린다")
  void acceptsRetiredRunAnswer() {
    Map<String, Object> legacy = step("RUN_ANSWER");
    legacy.put("runAnswerChoice", "FROM_5_TO_10");

    MvcResult result = send(put(ONBOARDING), mutation(UUID.randomUUID(), 0, legacy));

    assertEquals(200, result.getResponse().getStatus());
    JsonNode saved = json(result);
    assertEquals("EXPERIENCE", saved.get("lastSavedStep").asText());
    assertTrue(saved.get("runAnswerChoice").isNull());
  }

  private Map<String, Object> step(String lastSavedStep) {
    Map<String, Object> progress = new LinkedHashMap<>();
    FIELDS.forEach(it -> progress.put(it, null));
    progress.put("lastSavedStep", lastSavedStep);
    progress.put("startedAt", "2026-11-02T03:00:00Z");
    progress.put("lastSavedAt", "2026-11-02T03:01:00Z");
    progress.put("recommendedAxis", "DURATION");
    progress.put("axisKeptDefault", true);
    return progress;
  }

  private Map<String, Object> mutation(
      UUID mutationId, long baseRevision, Map<String, Object> progress) {
    return Map.of("mutationId", mutationId, "baseRevision", baseRevision, "progress", progress);
  }

  private void assertHasContractKeys(JsonNode body) {
    for (String key : FIELDS) {
      assertTrue(body.has(key), key);
    }
    assertTrue(
        body.has("userId") && body.has("revision") && body.has("updatedAt"), body.toString());
  }

  @SneakyThrows
  private MvcResult send(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
      @Nullable Object body) {
    builder.header("Authorization", "Bearer " + accessToken);
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    return mockMvc.perform(builder).andReturn();
  }
}
