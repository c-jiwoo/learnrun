package com.learnrun.engagement.streak;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.RunSamples;
import com.learnrun.stage.StageRegressionFixtures;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T032: 주 결과는 success OR·completedCount max·state max·best max로 합치고(research R3), 성공 주는 서버에 동기화된 인정
 * run이 빈도 이상일 때만 받는다. T089: 2026-11-09 주부터는 인정 run 1개면 받는다(FR-006, 2026-11-11). 실제 PostgreSQL
 * 16(embedded)에서 012 계약과 대조한다.
 */
class StreakWeekMergeServiceIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/engagement/streak-weeks:sync";
  private static final String LIST = "/api/v1/me/streak-weeks";
  private static final LocalDate WEEK = RunSamples.MONDAY;
  private static final LocalDate ONE_RUN_WEEK = LocalDate.parse("2026-11-09");
  private final OpenApiContractValidator contract =
      OpenApiContractValidator.forSpec("012-streak-xp-notifications");

  @Test
  @DisplayName("OPEN 주의 성공도 인정 run이 빈도만큼 있으면 받는다")
  void acceptsOpenWeekSuccess() {
    TestAccount account = createAccount();
    recognizedRuns(account, 3);

    JsonNode result = sync(account, 1, week(3, true, "OPEN"));

    assertEquals("MERGED", result.get("results").get(0).get("outcome").asText());
    assertEquals(true, result.get("results").get(0).get("stored").get("success").asBoolean());
    assertEquals(1, result.get("bestStreak").asInt());
  }

  @Test
  @DisplayName("기기 A·B가 false·true를 어느 순서로 보내도 success true·완료 수 max·best max다")
  void mergeIsOrderIndependent() {
    TestAccount first = createAccount();
    recognizedRuns(first, 3);
    sync(first, 0, week(2, false, "EVALUATED"));
    JsonNode a = sync(first, 2, week(3, true, "EVALUATED"));

    TestAccount second = createAccount();
    recognizedRuns(second, 3);
    sync(second, 2, week(3, true, "EVALUATED"));
    JsonNode b = sync(second, 0, week(2, false, "EVALUATED"));

    for (JsonNode result : List.of(a, b)) {
      JsonNode stored = result.get("results").get(0).get("stored");
      assertEquals(true, stored.get("success").asBoolean());
      assertEquals(3, stored.get("completedCount").asInt());
      assertEquals(2, result.get("bestStreak").asInt());
    }
  }

  @Test
  @DisplayName("run이 서버에 아직 부족하면 RUNS_NOT_SYNCED이고 저장하지 않는다")
  void runsNotSynced() {
    TestAccount account = createAccount();
    recognizedRuns(account, 2);

    JsonNode result = sync(account, 1, week(3, true, "EVALUATED"));

    assertEquals("RUNS_NOT_SYNCED", result.get("results").get(0).get("outcome").asText());
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM streak_weeks", Integer.class).intValue());
  }

  @Test
  @DisplayName("2026-11-09 주부터는 인정 run이 1개면 빈도가 3이어도 성공 주를 받는다")
  void oneRunWeekAcceptsSingleRun() {
    TestAccount account = createAccount();
    recognizedRuns(account, 1, Instant.parse("2026-11-08T22:00:00Z"));

    JsonNode result = sync(account, 1, week(ONE_RUN_WEEK, 1, true, "OPEN"));

    assertEquals("MERGED", result.get("results").get(0).get("outcome").asText());
    assertEquals(true, result.get("results").get(0).get("stored").get("success").asBoolean());
  }

  @Test
  @DisplayName("2026-11-09 주라도 서버에 인정 run이 없으면 RUNS_NOT_SYNCED다")
  void oneRunWeekRejectsWithoutRuns() {
    TestAccount account = createAccount();

    JsonNode result = sync(account, 1, week(ONE_RUN_WEEK, 1, true, "OPEN"));

    assertEquals("RUNS_NOT_SYNCED", result.get("results").get(0).get("outcome").asText());
  }

  @Test
  @DisplayName("저장된 주와 빈도가 다르면 FREQUENCY_MISMATCH이고 FINAL 주는 잠근다")
  void frequencyMismatchAndFinalLock() {
    TestAccount account = createAccount();
    recognizedRuns(account, 3);
    sync(account, 0, week(3, true, "FINAL"));

    Map<String, Object> otherFrequency = week(3, true, "FINAL");
    otherFrequency.put("weeklyFrequency", 4);
    assertEquals(
        "FINAL_LOCKED",
        sync(account, 0, otherFrequency).get("results").get(0).get("outcome").asText());

    TestAccount open = createAccount();
    sync(open, 0, week(1, null, "OPEN"));
    Map<String, Object> mismatch = week(1, null, "OPEN");
    mismatch.put("weeklyFrequency", 4);
    assertEquals(
        "FREQUENCY_MISMATCH",
        sync(open, 0, mismatch).get("results").get(0).get("outcome").asText());
  }

  @Test
  @DisplayName("변경분을 cursor로 받고 최고 기록을 함께 준다")
  void listsChanges() {
    TestAccount account = createAccount();
    recognizedRuns(account, 3);
    sync(account, 4, week(3, true, "EVALUATED"));

    JsonNode page = list(account, null);
    assertEquals(1, page.get("items").size());
    assertEquals(WEEK.toString(), page.get("items").get(0).get("weekStart").asText());
    assertEquals(4, page.get("bestStreak").asInt());
    assertTrue(list(account, page.get("nextCursor").asText()).get("items").isEmpty());
  }

  private Map<String, Object> week(int completed, @Nullable Boolean success, String state) {
    return week(WEEK, completed, success, state);
  }

  private Map<String, Object> week(
      LocalDate weekStart, int completed, @Nullable Boolean success, String state) {
    Map<String, Object> week = new LinkedHashMap<>();
    week.put("weekStart", weekStart.toString());
    week.put("weeklyFrequency", 3);
    week.put("completedCount", completed);
    week.put("success", success);
    week.put("state", state);
    week.put("zoneId", "Asia/Seoul");
    week.put("closesAt", weekStart.plusDays(14).atStartOfDay().minusHours(9) + ":00Z");
    week.put(
        "evaluatedAt",
        "OPEN".equals(state) ? null : weekStart.plusDays(7).atStartOfDay().minusHours(9) + ":00Z");
    return week;
  }

  @SneakyThrows
  private void recognizedRuns(TestAccount account, int count) {
    recognizedRuns(account, count, RunSamples.STARTED_AT);
  }

  @SneakyThrows
  private void recognizedRuns(TestAccount account, int count, Instant firstStart) {
    for (int i = 0; i < count; i++) {
      UUID runId = UUID.randomUUID();
      Instant startedAt = firstStart.plusSeconds(3600L * i);
      Instant endedAt = startedAt.plusSeconds(1800);
      ObjectNode[] items = {
        item(objectMapper, runId, "start", RunSamples.start(startedAt)),
        item(objectMapper, runId, "tracking", StageRegressionFixtures.completedTracking(endedAt)),
        item(
            objectMapper,
            runId,
            "judgement",
            RunSamples.judgement(JudgementStatus.NOT_APPLICABLE)
                .withFinalizedAt(endedAt.plusSeconds(20)))
      };
      MvcResult result = post(account, "/api/v1/me/runs:sync", batch(objectMapper, items), true);
      assertEquals(200, result.getResponse().getStatus());
      for (JsonNode row :
          objectMapper.readTree(result.getResponse().getContentAsString()).get("results")) {
        assertEquals("APPLIED", row.get("status").asText(), row.toString());
      }
    }
  }

  @SneakyThrows
  private JsonNode sync(TestAccount account, int best, Map<String, Object> week) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", UUID.randomUUID().toString());
    body.put("weeks", List.of(week));
    body.put("bestStreak", best);
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(SYNC)
                    .header("Authorization", "Bearer " + account.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body)))
            .andReturn();
    contract.assertValid(result);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private JsonNode list(TestAccount account, @Nullable String cursor) {
    var request =
        MockMvcRequestBuilders.get(LIST).header("Authorization", "Bearer " + account.accessToken());
    if (cursor != null) request.param("cursor", cursor);
    MvcResult result = mockMvc.perform(request).andReturn();
    contract.assertValid(result);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
