package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.auth.OperatorTokenService;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.weekly.WeeklyReportFixture;
import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 018 T086: 운영자가 러닝 리포트와 주간 리포트 표본을 종류별로 뽑아 판정하고, 주간 리포트 AI 글을 감춘다(FR-033, quickstart O1·O2). 표본에는
 * 계정 식별자·runId·weekStart·날짜가 없고, 감추면 AI 글만 사라지고 수치·카드는 남는다.
 */
class WeeklyReviewIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String BASE = "/api/v1/admin/feedback";
  private final OpenApiContractValidator feedbackContract =
      OpenApiContractValidator.forSpec("010-ai-feedback");

  @Autowired RunSyncService runSync;
  @Autowired OperatorTokenService tokens;
  @Autowired Clock clock;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker weeklyWorker;
  @Autowired FeedbackWorker runWorker;
  @Autowired FeedbackProvider provider;
  @Autowired CoachRules coachRules;

  private WeeklyReportFixture fixture;
  private FakeFeedbackProvider fake;
  private String operator;

  @BeforeEach
  void prepare() {
    reset();
    fixture = new WeeklyReportFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    operator = FeedbackOperatorFixture.token(jdbc, tokens, clock);
  }

  @AfterEach
  void reset() {
    jdbc.update(
        "UPDATE feedback_settings SET generation_enabled = true, weekly_generation_enabled = true, reason = NULL");
  }

  @Test
  void 주간_표본은_AI_글과_입력_요약_수치_요약_상태_버전을_담고_식별자와_날짜가_없다() throws Exception {
    TestAccount account = createAccount();
    List<UUID> runs = generatedWeekly(account);
    Map<String, Object> report = report(account);

    JsonNode items = draw("WEEKLY_REPORT").get("items");

    assertEquals(1, items.size());
    JsonNode item = items.get(0);
    assertEquals("WEEKLY_REPORT", item.get("kind").asText());
    assertEquals("GENERATED", item.get("status").asText());
    assertEquals(
        objectMapper.readTree(report.get("ai_sections").toString()), item.get("weeklySections"));
    assertTrue(item.get("sentences").isEmpty());
    assertTrue(item.get("sections").isNull());
    JsonNode summary = item.get("inputSummary").get("summary");
    assertEquals(3, summary.get("runCount").asInt());
    assertEquals(
        objectMapper.readTree(report.get("summary").toString()).get("distanceMeters"),
        summary.get("distanceMeters"));
    assertTrue(item.get("latencyMs").isNumber());
    assertTrue(item.get("failureReason").isNull());
    assertEquals("weekly-v1", item.get("promptVersion").asText());
    assertEquals("weekly-validator-v1", item.get("validatorVersion").asText());
    assertEquals(coachRules.getVersion(), item.get("coachRulesVersion").asText());
    for (String forbidden :
        List.of("userId", "runId", "requestId", "weekStart", "createdAt", "generatedAt")) {
      assertFalse(item.has(forbidden), forbidden);
    }
    String text = item.toString();
    assertFalse(text.contains(account.userId().toString()));
    runs.forEach(run -> assertFalse(text.contains(run.toString()), run.toString()));
    assertFalse(text.contains("2026-10-"), "날짜가 들어가면 안 된다: " + text);

    // 추출 뒤 원 요청·리포트가 바뀌어도 표본은 추출 당시 값을 보여 준다.
    JsonNode before = item.get("inputSummary");
    jdbc.update(
        "UPDATE weekly_report_requests SET input_summary = '{}'::jsonb WHERE user_id = ?",
        account.userId());
    JsonNode judged = judge(item.get("reviewItemId").asText(), "SUITABLE", null, false, 200);
    assertEquals(before, judged.get("inputSummary"));
    assertEquals(item.get("weeklySections"), judged.get("weeklySections"));
  }

  @Test
  void kind가_없으면_러닝_리포트만_뽑고_세_칸_결과는_sections를_복사한다() throws Exception {
    TestAccount account = createAccount();
    generatedWeekly(account);
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    assertTrue(runWorker.runOnce());
    UUID run =
        jdbc.queryForObject(
            "SELECT run_id FROM feedback_results WHERE user_id = ? AND status = 'GENERATED'",
            UUID.class,
            account.userId());

    JsonNode sentences = draw(null).get("items");
    assertEquals(1, sentences.size());
    assertEquals("RUN_REPORT", sentences.get(0).get("kind").asText());
    assertEquals(1, sentences.get(0).get("sentences").size());
    assertTrue(sentences.get(0).get("sections").isNull());
    assertTrue(sentences.get(0).get("weeklySections").isNull());

    // 세 칸 결과(SECTIONS_V1)는 문장이 비어 있고 칸만 있다.
    jdbc.update(
        """
        UPDATE feedback_results SET format_version = 'SECTIONS_V1', sentences = '[]'::jsonb,
            sections = '{"good":"끝까지 잘 달렸어요.","shortfall":"후반에 조금 느려졌어요.","next":"다음엔 가볍게 시작해요."}'::jsonb
        WHERE run_id = ?""",
        run);
    JsonNode sections = draw("RUN_REPORT").get("items").get(0);
    assertTrue(sections.get("sentences").isEmpty());
    assertEquals("끝까지 잘 달렸어요.", sections.get("sections").get("good").asText());
    assertEquals("후반에 조금 느려졌어요.", sections.get("sections").get("shortfall").asText());
    assertEquals("다음엔 가볍게 시작해요.", sections.get("sections").get("next").asText());
  }

  @Test
  void 주간_항목을_부적합으로_감추면_AI_글만_비우고_수치와_카드는_남기며_이력을_저장한다() throws Exception {
    TestAccount account = createAccount();
    generatedWeekly(account);
    Map<String, Object> before = report(account);
    String id = draw("WEEKLY_REPORT").get("items").get(0).get("reviewItemId").asText();

    JsonNode judged = judge(id, "UNSUITABLE", "NUMBER_MISMATCH", true, 200);

    assertEquals("UNSUITABLE", judged.get("verdict").asText());
    assertEquals("NUMBER_MISMATCH", judged.get("reason").asText());
    Map<String, Object> hidden = report(account);
    assertEquals("HIDDEN", hidden.get("ai_status"));
    assertNotNull(hidden.get("hidden_at"));
    assertNull(hidden.get("ai_sections"));
    assertEquals(before.get("summary").toString(), hidden.get("summary").toString());
    assertEquals(before.get("picks").toString(), hidden.get("picks").toString());
    assertEquals((Long) before.get("revision") + 1, hidden.get("revision"));
    assertTrue((Long) hidden.get("change_seq") > (Long) before.get("change_seq"));
    assertEquals(
        1,
        jdbc.queryForObject(
            """
            SELECT count(*) FROM feedback_review_history
            WHERE review_item_id = ? AND verdict = 'UNSUITABLE' AND reason = 'NUMBER_MISMATCH' AND hide_requested
            """,
            Integer.class,
            UUID.fromString(id)));

    // 다시 감춰도 바뀌지 않고, 적합 판정으로 되돌리지도 않는다.
    judge(id, "UNSUITABLE", null, true, 200);
    judge(id, "SUITABLE", null, false, 200);
    assertEquals(hidden.get("revision"), report(account).get("revision"));
    assertEquals("HIDDEN", report(account).get("ai_status"));
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_review_history WHERE review_item_id = ?",
            Integer.class,
            UUID.fromString(id)));

    JsonNode view =
        objectMapper.readTree(
            mockMvc
                .perform(
                    MockMvcRequestBuilders.get(
                            "/api/v1/me/weekly-reports/{week}", WeeklyReportFixture.WEEK)
                        .header("Authorization", "Bearer " + account.accessToken()))
                .andReturn()
                .getResponse()
                .getContentAsString());
    assertEquals("HIDDEN", view.get("aiStatus").asText());
    assertTrue(view.get("aiSections") == null || view.get("aiSections").isNull());
    assertEquals(3, view.get("summary").get("runCount").asInt());
  }

  @Test
  void 계정을_지우면_연결된_주간_표본과_판정_이력도_지운다() throws Exception {
    TestAccount account = createAccount();
    generatedWeekly(account);
    UUID item =
        UUID.fromString(draw("WEEKLY_REPORT").get("items").get(0).get("reviewItemId").asText());
    judge(item.toString(), "SUITABLE", null, false, 200);

    jdbc.update("DELETE FROM users WHERE id = ?", account.userId());

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_review_items WHERE id = ?", Integer.class, item));
  }

  private List<UUID> generatedWeekly(TestAccount account) {
    List<UUID> runs = fixture.threeRuns(account);
    scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305);
    fake.enqueue(WeeklyReportFixture.passingWeekly());
    assertTrue(weeklyWorker.runOnce());
    assertEquals("GENERATED", report(account).get("ai_status"));
    return runs;
  }

  private Map<String, Object> report(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WeeklyReportFixture.WEEK);
  }

  private JsonNode draw(@Nullable String kind) throws Exception {
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("from", Instant.now().minusSeconds(100 * 86400L).toString());
    input.put("to", Instant.now().plusSeconds(60).toString());
    input.put("size", 50);
    if (kind != null) input.put("kind", kind);
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(BASE + "/samples")
                    .header("Authorization", "Bearer " + operator)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(input)))
            .andReturn();
    assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    // 018 계약의 kind·weeklySections는 010 스키마(additionalProperties: false)를 allOf로 넓혀 검사기로 확인할 수 없다.
    // 010 모양만 확인한다.
    if (kind == null) feedbackContract.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode judge(
      String id, String verdict, @Nullable String reason, boolean hide, int expected)
      throws Exception {
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("verdict", verdict);
    input.put("reason", reason);
    input.put("note", null);
    input.put("hide", hide);
    MvcResult result =
        mockMvc
            .perform(
                put(BASE + "/review-items/" + id)
                    .header("Authorization", "Bearer " + operator)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(input)))
            .andReturn();
    assertEquals(
        expected, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
