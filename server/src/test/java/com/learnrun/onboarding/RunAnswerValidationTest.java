package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T025: {@code PUT /me/onboarding}에서 runAnswerChoice=UNKNOWN은 프로필 experience=NEW일 때만 받는다(002
 * research R2). Docker 없이 도는 embedded PostgreSQL 기반이다.
 */
class RunAnswerValidationTest extends EmbeddedPostgresSpringTest {
  private static final String ONBOARDING = API + "/me/onboarding";

  private String accessToken;

  @BeforeEach
  void signUp() {
    accessToken = signedUp().get("accessToken").asText();
  }

  @ParameterizedTest
  @ValueSource(strings = {"PAST", "CURRENT"})
  void unknownIsRejectedUnlessNew(String experience) {
    patchExperience(experience);

    MvcResult result = putRunAnswer("UNKNOWN");

    assertEquals(422, result.getResponse().getStatus());
    JsonNode details = json(result).at("/error/details");
    assertEquals("RUN_ANSWER_INVALID", details.get("code").asText());
    assertEquals("progress.runAnswerChoice", details.get("field").asText());
    assertEquals(0, json(send(get(ONBOARDING), null)).get("revision").asLong());
  }

  @ParameterizedTest
  @ValueSource(strings = {"NEW"})
  void unknownIsAcceptedForNew(String experience) {
    patchExperience(experience);

    assertEquals(200, putRunAnswer("UNKNOWN").getResponse().getStatus());
  }

  @ParameterizedTest
  @ValueSource(strings = {"PAST", "CURRENT"})
  void rangeChoiceIsAcceptedForAnyExperience(String experience) {
    patchExperience(experience);

    assertEquals(200, putRunAnswer("FROM_5_TO_10").getResponse().getStatus());
  }

  @SneakyThrows
  private void patchExperience(String experience) {
    MvcResult result =
        send(
            patch(API + "/me/profile"),
            Map.of("mutationId", UUID.randomUUID(), "fields", Map.of("experience", experience)));
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
  }

  private MvcResult putRunAnswer(String choice) {
    Map<String, Object> progress = new HashMap<>();
    progress.put("lastSavedStep", "RUN_ANSWER");
    progress.put("startedAt", "2026-11-02T03:00:00Z");
    progress.put("lastSavedAt", "2026-11-02T03:01:00Z");
    progress.put("completedAt", null);
    progress.put("runAnswerChoice", choice);
    progress.put("recommendedAxis", null);
    progress.put("axisKeptDefault", null);
    progress.put("recommendedWeeklyFrequency", null);
    progress.put("weeklyFrequencyKeptDefault", null);
    progress.put("reminderOutcome", null);
    return send(
        put(ONBOARDING),
        Map.of("mutationId", UUID.randomUUID(), "baseRevision", 0, "progress", progress));
  }

  @SneakyThrows
  private MvcResult send(MockHttpServletRequestBuilder builder, Object body) {
    builder.header("Authorization", "Bearer " + accessToken);
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    return mockMvc.perform(builder).andReturn();
  }
}
