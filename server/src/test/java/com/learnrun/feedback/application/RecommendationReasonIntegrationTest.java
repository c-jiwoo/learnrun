package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.LevelGuidanceReader;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.LevelGuidance;
import com.learnrun.run.LevelGuidanceKind;
import com.learnrun.run.Recommendation;
import com.learnrun.run.RecommendationKind;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.run.Tracking;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.JourneyKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.ApplicationContext;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T101: report-v2 추천 이유(018 US7, research R19·R20, quickstart R1·R2·R5·R6). 세 칸이 통과하면 이유를 따로 검사해
 * 저장하고, 이유만 탈락해도 세 칸은 남긴다. 세 칸이 탈락하면 이유도 남기지 않는다.
 */
class RecommendationReasonIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final OpenApiContractValidator REPORT_CONTRACT =
      OpenApiContractValidator.forSpec("018-ai-report");
  private static final String GOOD = "오늘 목표 페이스 안에서 82% 달렸어요.";
  private static final String SHORTFALL = "중간에 페이스가 조금 흔들렸어요.";
  private static final String NEXT = "다음에도 같은 페이스를 지켜 봐요.";

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired ApplicationContext context;
  @Autowired CoachRules coachRules;
  @Autowired FeedbackResultWriter resultWriter;
  @Autowired TransactionTemplate transaction;
  @Autowired Clock serverClock;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;
  private FeedbackWorker v2Worker;
  private FeedbackWorker v1Worker;
  private FeedbackWorker v3Worker;
  private FeedbackWorker v3PlainWorker;

  /** 사다리 대신 정해 둔 근거를 돌려주는 읽기. report에 안내가 없으면 null이다. */
  private static final LevelGuidanceReader EXTEND_LEVEL =
      new LevelGuidanceReader(null) {
        @Override
        public FeedbackInput.LevelGuidance read(
            UUID userId, RunStart start, Tracking tracking, @Nullable Report report) {
          if (report == null
              || report.recommendation() == null
              || report.recommendation().levelGuidance() == null) {
            return null;
          }
          return new FeedbackInput.LevelGuidance(
              LevelGuidanceKind.CAN_CLEAR_HIGHER,
              report.recommendation().levelGuidance().stageNumber(),
              JourneyKind.EXTEND,
              null,
              4_321.0,
              1_800_000L,
              4_300.0,
              null);
        }
      };

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    v2Worker = TestWorkers.create(context, provider, serverClock, prompts("report-v2"));
    v1Worker = TestWorkers.create(context, provider, serverClock, prompts("report-v1"));
    v3Worker =
        TestWorkers.create(context, provider, serverClock, prompts("report-v3"), EXTEND_LEVEL);
    v3PlainWorker = TestWorkers.create(context, provider, serverClock, prompts("report-v3"));
  }

  @AfterEach
  void tearDown() {
    TestWorkers.close(v2Worker);
    TestWorkers.close(v1Worker);
    TestWorkers.close(v3Worker);
    TestWorkers.close(v3PlainWorker);
  }

  @Test
  void report_v3는_결과_수준_안내_이유를_검사해_안내_단계와_함께_저장한다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, levelReport(7));
    String reason = "오늘 30분 동안 4.32km를 달려 7단계 목표 4.30km를 넘었으니 다음엔 7단계까지 도전해 봐도 괜찮아요.";
    fake.enqueue(response(reason, null));

    v3Worker.runOnce();

    assertEquals("GENERATED", requestValue(runId, "status"), requestValue(runId, "failure_reason"));
    assertEquals("report-v3", requestValue(runId, "prompt_version"));
    JsonNode input = objectMapper.readTree(requestValue(runId, "input_summary::text"));
    assertEquals(7, input.get("levelGuidance").get("stageNumber").asInt());
    assertEquals(4_321.0, input.get("levelGuidance").get("todayDistanceMeters").asDouble());
    assertEquals("GENERATED", resultValue(runId, "recommendation_reason_status"));
    JsonNode view = getFeedback(account, runId);
    JsonNode saved = view.get("recommendationReason");
    assertEquals(reason, saved.get("text").asText());
    assertEquals(7, saved.get("basis").get("levelStageNumber").asInt());
  }

  @Test
  void report_v3에서_안내_단계를_말하지_않은_이유는_REJECTED() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, levelReport(7));
    fake.enqueue(response("오늘 30분 동안 4.32km를 달려 목표 4.30km를 넘었어요.", null));

    v3Worker.runOnce();

    assertEquals("REJECTED", resultValue(runId, "recommendation_reason_status"));
    JsonNode validation = objectMapper.readTree(requestValue(runId, "validation::text"));
    assertEquals(
        "REASON_BASIS_MISMATCH", validation.get("recommendationReason").get("failed").asText());
  }

  @Test
  void report_v3에서_근거를_못_읽은_안내와_NOT_CHALLENGE만인_기록_유지는_이유를_받지_않는다() throws Exception {
    TestAccount account = createAccount();
    UUID levelRun = syncRun(account, levelReport(7));
    fake.enqueue(response("7단계도 깰 수 있어요.", null));
    v3PlainWorker.runOnce();

    JsonNode input = objectMapper.readTree(requestValue(levelRun, "input_summary::text"));
    assertTrue(input.get("levelGuidance").get("journeyKind").isNull());
    assertNull(resultValue(levelRun, "recommendation_reason_status"));

    UUID plainRun = syncRun(createAccount(), maintenance("NOT_CHALLENGE"));
    fake.enqueue(response("기록 유지 달리기였어요."));
    v3PlainWorker.runOnce();

    assertNull(resultValue(plainRun, "recommendation_reason_status"));
    JsonNode validation = objectMapper.readTree(requestValue(plainRun, "validation::text"));
    assertEquals(
        "REASON_UNEXPECTED", validation.get("recommendationReason").get("failed").asText());
  }

  private static Report levelReport(int stage) {
    return RunSamples.report()
        .withRecommendation(
            new Recommendation(
                RecommendationKind.CHALLENGE,
                null,
                null,
                null,
                new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, stage)));
  }

  @Test
  void 세_칸과_이유가_통과하면_이유와_basis를_저장하고_API로_내린다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, maintenance("BELOW_THRESHOLD,RPE_HIGH"));
    fake.enqueue(response("체감 강도가 높아 같은 단계를 한 번 더 다져요."));

    assertTrue(v2Worker.runOnce());

    assertEquals("GENERATED", requestValue(runId, "status"), requestValue(runId, "failure_reason"));
    assertEquals("report-v2", requestValue(runId, "prompt_version"));
    assertEquals("input-items-v3", requestValue(runId, "input_items_version"));
    assertEquals("validator-v5", requestValue(runId, "validator_version"));
    JsonNode input = objectMapper.readTree(requestValue(runId, "input_summary::text"));
    assertEquals("BELOW_THRESHOLD", input.get("recommendationReasons").get(0).asText());
    assertEquals("RPE_HIGH", input.get("recommendationReasons").get(1).asText());
    assertEquals(95, input.get("challengeThresholdPercent").asInt());
    assertEquals("GENERATED", resultValue(runId, "recommendation_reason_status"));

    JsonNode view = getFeedback(account, runId);
    assertEquals(GOOD, view.get("sections").get("good").asText());
    JsonNode reason = view.get("recommendationReason");
    assertEquals("체감 강도가 높아 같은 단계를 한 번 더 다져요.", reason.get("text").asText());
    assertEquals("MAINTENANCE", reason.get("basis").get("kind").asText());
    assertEquals(2, reason.get("basis").get("reasons").size());
  }

  @Test
  void 이유만_탈락하면_세_칸은_남기고_이유는_REJECTED() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, maintenance("RPE_HIGH"));
    fake.enqueue(response("체감 강도는 높았지만 다음엔 도전해 봐요."));

    v2Worker.runOnce();

    assertEquals("GENERATED", requestValue(runId, "status"));
    assertEquals("REJECTED", resultValue(runId, "recommendation_reason_status"));
    assertNull(resultValue(runId, "recommendation_reason"));
    JsonNode validation = objectMapper.readTree(requestValue(runId, "validation::text"));
    assertEquals(
        "REASON_ACTION_MISMATCH", validation.get("recommendationReason").get("failed").asText());
    JsonNode view = getFeedback(account, runId);
    assertEquals(NEXT, view.get("sections").get("next").asText());
    assertTrue(view.get("recommendationReason").isNull());
  }

  @Test
  void 세_칸이_탈락하면_이유도_남기지_않는다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, maintenance("RPE_HIGH"));
    fake.enqueue(
        FakeScript.raw(
            """
            {"sections": {"good": "%s", "next": "%s"}, "nextAction": "MAINTENANCE",
             "recommendationReason": "체감 강도가 높아 같은 단계를 한 번 더 다져요."}"""
                .formatted(GOOD, NEXT)));

    v2Worker.runOnce();

    assertEquals("REJECTED", requestValue(runId, "status"));
    assertNull(resultValue(runId, "recommendation_reason_status"));
    assertTrue(getFeedback(account, runId).get("recommendationReason").isNull());
  }

  @Test
  void report_v1이_활성이면_이유_열을_쓰지_않는다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, maintenance("RPE_HIGH"));
    fake.enqueue(response("체감 강도가 높아 같은 단계를 한 번 더 다져요."));

    v1Worker.runOnce();

    assertEquals("GENERATED", requestValue(runId, "status"));
    assertNull(resultValue(runId, "recommendation_reason_status"));
    assertNull(resultValue(runId, "recommendation_basis::text"));
  }

  @Test
  void 결과_수준_안내가_있는_run은_이유를_저장하지_않는다() throws Exception {
    TestAccount account = createAccount();
    Report report =
        RunSamples.report()
            .withRecommendation(
                new Recommendation(
                    RecommendationKind.CHALLENGE,
                    null,
                    null,
                    null,
                    new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)));
    UUID runId = syncRun(account, report);
    fake.enqueue(response("목표 페이스를 82% 지켰어요.", null));

    v2Worker.runOnce();

    assertEquals("GENERATED", requestValue(runId, "status"));
    assertNull(resultValue(runId, "recommendation_reason_status"));
    // report-v2는 안내 이유를 받지 않으므로 입력에 안내를 넣지 않는다.
    JsonNode input = objectMapper.readTree(requestValue(runId, "input_summary::text"));
    assertTrue(input.get("levelGuidance").isNull());
    JsonNode validation = objectMapper.readTree(requestValue(runId, "validation::text"));
    assertEquals(
        "REASON_UNEXPECTED", validation.get("recommendationReason").get("failed").asText());
  }

  @Test
  void 결과를_감추면_이유도_비우고_이유만_감출_수도_있다() throws Exception {
    TestAccount account = createAccount();
    UUID first = syncRun(account, maintenance("RPE_HIGH"));
    fake.enqueue(response("체감 강도가 높아 같은 단계를 한 번 더 다져요."));
    v2Worker.runOnce();

    transaction.executeWithoutResult(
        status -> resultWriter.hideRecommendationReason(first, account.userId(), now()));

    assertEquals("HIDDEN", resultValue(first, "recommendation_reason_status"));
    assertNull(resultValue(first, "recommendation_reason"));
    JsonNode view = getFeedback(account, first);
    assertEquals("GENERATED", view.get("status").asText());
    assertEquals(GOOD, view.get("sections").get("good").asText());
    assertTrue(view.get("recommendationReason").isNull());

    TestAccount other = createAccount();
    UUID second = syncRun(other, maintenance("RPE_HIGH"));
    fake.enqueue(response("체감 강도가 높아 같은 단계를 한 번 더 다져요."));
    v2Worker.runOnce();
    transaction.executeWithoutResult(status -> resultWriter.hide(second, other.userId(), now()));

    assertEquals("HIDDEN", resultValue(second, "recommendation_reason_status"));
    assertNull(resultValue(second, "recommendation_reason"));
    assertFalse(getFeedback(other, second).get("status").asText().equals("GENERATED"));
  }

  private java.time.Instant now() {
    return serverClock.instant();
  }

  private static Report maintenance(String reasons) {
    return RunSamples.report()
        .withRecommendation(
            new Recommendation(RecommendationKind.MAINTENANCE, reasons, null, null, null));
  }

  private static FakeScript response(@Nullable String reason) {
    return response(reason, "MAINTENANCE");
  }

  private static FakeScript response(@Nullable String reason, @Nullable String nextAction) {
    return FakeScript.raw(
        """
        {"sections": {"good": "%s", "shortfall": "%s", "next": "%s"}, "nextAction": %s,
         "recommendationReason": %s}"""
            .formatted(
                GOOD,
                SHORTFALL,
                NEXT,
                nextAction == null ? "null" : "\"" + nextAction + "\"",
                reason == null ? "null" : "\"" + reason + "\""));
  }

  private UUID syncRun(TestAccount account, Report report) {
    UUID runId = UUID.randomUUID();
    fixture.sync(
        account,
        fixture.item(
            runId,
            "start",
            RunSamples.start(FeedbackRunFixture.STARTED_AT, fixture.consent(account), null),
            0),
        fixture.item(
            runId,
            "tracking",
            RunSamples.tracking(FeedbackRunFixture.STARTED_AT.plusSeconds(1800), true),
            0),
        fixture.item(runId, "report", report, 0));
    return runId;
  }

  private PromptTemplateRegistry prompts(String version) {
    return new PromptTemplateRegistry(
        new Binder(
                new MapConfigurationPropertySource(
                    Map.of("learnrun.feedback.prompt-version", version)))
            .bindOrCreate("learnrun.feedback", FeedbackProperties.class),
        coachRules,
        objectMapper);
  }

  private String requestValue(UUID runId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }

  private String resultValue(UUID runId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM feedback_results WHERE run_id = ?", String.class, runId);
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
