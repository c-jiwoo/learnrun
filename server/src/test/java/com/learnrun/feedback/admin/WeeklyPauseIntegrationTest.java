package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.auth.OperatorTokenService;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.weekly.WeeklyReportFixture;
import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 018 T087: 러닝 리포트와 주간 리포트 생성을 따로 멈춘다(FR-027). 주간을 멈추면 수치·카드는 만들고 AI 글은 PAUSED이며 외부 호출이 없다. 다시 켜도
 * 멈춘 주를 소급해 만들지 않는다. 이력에는 바꾼 대상이 남는다.
 */
class WeeklyPauseIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired OperatorTokenService tokens;
  @Autowired Clock clock;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker weeklyWorker;
  @Autowired FeedbackWorker runWorker;
  @Autowired FeedbackProvider provider;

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
  void 주간만_멈추면_수치와_카드는_만들고_AI_글은_PAUSED이며_러닝_리포트는_그대로_만든다() throws Exception {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    JsonNode view = change(Map.of("weeklyGenerationEnabled", false), 200);
    assertTrue(view.get("generationEnabled").asBoolean());
    assertFalse(view.get("weeklyGenerationEnabled").asBoolean());

    assertEquals(1, scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305));

    Map<String, Object> report = report(account);
    assertEquals("PAUSED", report.get("ai_status"));
    assertEquals(
        3, objectMapper.readTree(report.get("summary").toString()).get("runCount").asInt());
    assertEquals(2, objectMapper.readTree(report.get("picks").toString()).size());
    assertEquals("PAUSED", request(account).get("status"));
    assertFalse(weeklyWorker.runOnce());
    assertEquals(0, calls(ResponseFormat.JSON_WEEKLY));

    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    assertTrue(runWorker.runOnce());
    assertEquals(1, runResults(account, "GENERATED"));
    assertEquals(1, calls(ResponseFormat.JSON_SENTENCES));
  }

  @Test
  void 러닝_리포트만_멈추면_주간_리포트는_그대로_만든다() throws Exception {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    change(Map.of("generationEnabled", false), 200);

    assertTrue(runWorker.runOnce());
    assertEquals(1, runResults(account, "PAUSED"));
    scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305);
    assertEquals("PENDING", report(account).get("ai_status"));
    fake.enqueue(WeeklyReportFixture.passingWeekly());
    assertTrue(weeklyWorker.runOnce());

    assertEquals("GENERATED", report(account).get("ai_status"));
    assertEquals(1, calls(ResponseFormat.JSON_WEEKLY));
    assertEquals(0, calls(ResponseFormat.JSON_SENTENCES));
  }

  @Test
  void 만든_뒤_호출_전에_멈추면_worker가_PAUSED로_닫고_다시_켜도_소급하지_않는다() throws Exception {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305);
    assertEquals("PENDING", report(account).get("ai_status"));

    change(Map.of("weeklyGenerationEnabled", false), 200);
    assertTrue(weeklyWorker.runOnce());
    assertEquals("PAUSED", report(account).get("ai_status"));

    change(Map.of("weeklyGenerationEnabled", true), 200);
    assertEquals(0, scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305.plusSeconds(600)));
    assertFalse(weeklyWorker.runOnce());
    assertEquals("PAUSED", report(account).get("ai_status"));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM weekly_report_requests WHERE user_id = ?",
            Integer.class,
            account.userId()));
    assertEquals(0, calls(ResponseFormat.JSON_WEEKLY));
  }

  @Test
  void 바꾼_대상마다_이력을_남기고_같은_값은_다시_남기지_않는다() throws Exception {
    long before = history("WEEKLY_REPORT");
    long runBefore = history("RUN_REPORT");

    change(Map.of("weeklyGenerationEnabled", false), 200);
    change(Map.of("weeklyGenerationEnabled", false), 200);
    assertEquals(before + 1, history("WEEKLY_REPORT"));
    assertEquals(runBefore, history("RUN_REPORT"));

    JsonNode both =
        change(Map.of("generationEnabled", false, "weeklyGenerationEnabled", true), 200);
    assertFalse(both.get("generationEnabled").asBoolean());
    assertTrue(both.get("weeklyGenerationEnabled").asBoolean());
    assertEquals(before + 2, history("WEEKLY_REPORT"));
    assertEquals(runBefore + 1, history("RUN_REPORT"));
    assertEquals(
        com.learnrun.auth.Secrets.sha256Hex(FeedbackOperatorFixture.SUBJECT),
        jdbc.queryForObject(
            "SELECT changed_by FROM feedback_settings_history WHERE target = 'WEEKLY_REPORT' ORDER BY changed_at DESC LIMIT 1",
            String.class));

    var read =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/admin/feedback/settings")
                    .header("Authorization", "Bearer " + operator))
            .andReturn()
            .getResponse();
    JsonNode current = objectMapper.readTree(read.getContentAsString());
    assertFalse(current.get("generationEnabled").asBoolean());
    assertTrue(current.get("weeklyGenerationEnabled").asBoolean());

    Map<String, Object> empty = new LinkedHashMap<>();
    empty.put("reason", "점검");
    change(empty, 422);
  }

  private JsonNode change(Map<String, Object> body, int expected) throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(
                put("/api/v1/admin/feedback/settings")
                    .header("Authorization", "Bearer " + operator)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body)))
            .andReturn()
            .getResponse();
    assertEquals(expected, response.getStatus(), response.getContentAsString());
    return objectMapper.readTree(response.getContentAsString());
  }

  private long calls(ResponseFormat format) {
    return fake.received().stream().filter(p -> p.responseFormat() == format).count();
  }

  private long history(String target) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_settings_history WHERE target = ?", Long.class, target);
  }

  private int runResults(TestAccount account, String status) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_results WHERE user_id = ? AND status = ?",
        Integer.class,
        account.userId(),
        status);
  }

  private Map<String, Object> report(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WeeklyReportFixture.WEEK);
  }

  private Map<String, Object> request(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_report_requests WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WeeklyReportFixture.WEEK);
  }
}
