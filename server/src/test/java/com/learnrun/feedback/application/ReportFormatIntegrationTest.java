package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T017: 출력 형식은 외부 호출 시점의 활성 템플릿으로 정한다(018 research R1, quickstart R1·R8·R9). {@code report-v1}이
 * 활성이면 세 칸으로 만들고, {@code feedback-v1}로 만든 결과는 문장형 그대로 둔다. 재조회·보강 요청으로 다시 만들지 않고, 감추면 칸도 비운다.
 */
class ReportFormatIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final OpenApiContractValidator REPORT_CONTRACT =
      OpenApiContractValidator.forSpec("018-ai-report");
  private static final String GOOD = "오늘 목표 페이스 안에서 82% 달렸어요.";
  private static final String SHORTFALL = "중간에 페이스가 조금 흔들렸어요.";
  private static final String NEXT = "다음에도 같은 페이스를 지켜 봐요.";

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker sentencesWorker;
  @Autowired ApplicationContext context;
  @Autowired CoachRules coachRules;
  @Autowired FeedbackResultWriter resultWriter;
  @Autowired TransactionTemplate transaction;
  @Autowired Clock serverClock;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;
  private FeedbackWorker reportWorker;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    PromptTemplateRegistry reportPrompts =
        new PromptTemplateRegistry(
            new Binder(
                    new MapConfigurationPropertySource(
                        Map.of("learnrun.feedback.prompt-version", "report-v1")))
                .bindOrCreate("learnrun.feedback", FeedbackProperties.class),
            coachRules,
            objectMapper);
    assertEquals(ResponseFormat.JSON_SECTIONS, reportPrompts.responseFormat());
    reportWorker = TestWorkers.create(context, provider, serverClock, reportPrompts);
  }

  @AfterEach
  void tearDown() {
    TestWorkers.close(reportWorker);
  }

  @Test
  void report_v1이_활성이면_세_칸으로_저장하고_문장은_비운다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    fake.enqueue(FakeScript.sections(GOOD, SHORTFALL, NEXT, "MAINTENANCE"));

    assertTrue(reportWorker.runOnce());

    assertEquals("GENERATED", requestValue(runId, "status"), requestValue(runId, "failure_reason"));
    assertEquals("report-v1", requestValue(runId, "prompt_version"));
    assertEquals("validator-v7", requestValue(runId, "validator_version"));
    assertEquals("SECTIONS_V1", resultValue(runId, "format_version"));
    assertEquals("[]", resultValue(runId, "sentences::text"));
    JsonNode view = getFeedback(account, runId);
    assertEquals("GENERATED", view.get("status").asText());
    assertEquals("SECTIONS_V1", view.get("formatVersion").asText());
    assertEquals(0, view.get("sentences").size());
    assertEquals(GOOD, view.get("sections").get("good").asText());
    assertEquals(SHORTFALL, view.get("sections").get("shortfall").asText());
    assertEquals(NEXT, view.get("sections").get("next").asText());
  }

  @Test
  void 세_칸_검사에_걸리면_REJECTED이고_칸을_남기지_않는다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    // 고칠 점 VARIATION·추천 MAINTENANCE에 기록 도전(quickstart R2)
    fake.enqueue(FakeScript.sections(GOOD, SHORTFALL, "다음엔 기록 도전해 봐요.", "CHALLENGE"));

    reportWorker.runOnce();

    assertEquals("REJECTED", requestValue(runId, "status"));
    assertEquals("ACTION_MISMATCH", requestValue(runId, "failure_reason"));
    JsonNode view = getFeedback(account, runId);
    assertEquals("REJECTED", view.get("status").asText());
    assertTrue(view.get("sections").isNull());
    assertEquals(0, view.get("sentences").size());
  }

  @Test
  void feedback_v1로_만든_결과는_문장형_그대로이고_다시_만들지_않는다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    sentencesWorker.runOnce();
    assertEquals("SENTENCES_V1", resultValue(runId, "format_version"));

    // 배포 뒤(report-v1 활성) 재조회·보강 요청을 해도 새 요청·호출이 없다.
    postFeedback(account, runId);
    postFeedback(account, runId);
    assertFalse(reportWorker.runOnce());

    JsonNode view = getFeedback(account, runId);
    assertEquals("SENTENCES_V1", view.get("formatVersion").asText());
    assertEquals("오늘 목표 페이스 안에서 82% 달렸어요.", view.get("sentences").get(0).asText());
    assertTrue(view.get("sections").isNull());
    assertEquals("feedback-v1", requestValue(runId, "prompt_version"));
    assertEquals(1, fake.received().size());
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_requests WHERE run_id = ?", Integer.class, runId));
  }

  @Test
  void feedback_v1_시절_대기_요청을_report_v1_활성_뒤_처리하면_세_칸이다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    // 요청 행은 배포 전 활성 템플릿(feedback-v1)으로 만들어졌다.
    assertEquals("feedback-v1", requestValue(runId, "prompt_version"));
    assertEquals("PENDING", requestValue(runId, "status"));
    fake.enqueue(FakeScript.sections(GOOD, SHORTFALL, NEXT, "MAINTENANCE"));

    reportWorker.runOnce();

    assertEquals("GENERATED", requestValue(runId, "status"), requestValue(runId, "failure_reason"));
    assertEquals("report-v1", requestValue(runId, "prompt_version"));
    assertEquals("SECTIONS_V1", resultValue(runId, "format_version"));
    assertEquals(GOOD, getFeedback(account, runId).get("sections").get("good").asText());
    // 보내진 prompt도 세 칸 형식이었다.
    assertEquals(ResponseFormat.JSON_SECTIONS, fake.received().get(0).responseFormat());
  }

  @Test
  void 세_칸_결과를_감추면_칸도_비운다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    fake.enqueue(FakeScript.sections(GOOD, SHORTFALL, NEXT, "MAINTENANCE"));
    reportWorker.runOnce();

    transaction.executeWithoutResult(
        status -> resultWriter.hide(runId, account.userId(), serverClock.instant()));

    assertNull(resultValue(runId, "sections::text"));
    JsonNode view = getFeedback(account, runId);
    assertEquals("HIDDEN", view.get("status").asText());
    assertEquals("SECTIONS_V1", view.get("formatVersion").asText());
    assertTrue(view.get("sections").isNull());
    assertEquals(0, view.get("sentences").size());
  }

  private String requestValue(UUID runId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }

  private String resultValue(UUID runId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM feedback_results WHERE run_id = ?", String.class, runId);
  }

  private void postFeedback(TestAccount account, UUID runId) throws Exception {
    mockMvc
        .perform(
            MockMvcRequestBuilders.post("/api/v1/me/runs/{runId}/feedback", runId)
                .header("Authorization", "Bearer " + account.accessToken()))
        .andReturn();
  }

  private JsonNode getFeedback(TestAccount account, UUID runId) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get("/api/v1/me/runs/{runId}/feedback", runId)
                    .header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    REPORT_CONTRACT.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
