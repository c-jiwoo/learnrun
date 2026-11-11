package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.rule.Vdot;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.time.Duration;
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

/**
 * T126: 첫 측정 배치 요약(018 US8, FR-043·FR-046·FR-047). report-v5가 활성이면 유효한 첫 측정 run은 첫 여정이 만들어질 때까지 집지
 * 않고, 여정이 생기면 배치 근거를 넣어 만든 뒤 {@code placement=true}로 내린다. 10분 안에 여정이 없으면 근거 없이 일반 세 칸으로 만든다.
 */
class PlacementIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final OpenApiContractValidator REPORT_CONTRACT =
      OpenApiContractValidator.forSpec("018-ai-report");
  private static final String GOAL = "'{\"axis\": \"DURATION\", \"durationMs\": 1800000}'";
  private static final String PACE = "'{\"fastSecPerKm\": 438.4, \"slowSecPerKm\": 468.4}'";

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired ApplicationContext context;
  @Autowired CoachRules coachRules;
  @Autowired Clock serverClock;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;
  private PromptTemplateRegistry prompts;
  private FeedbackWorker worker;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    prompts =
        new PromptTemplateRegistry(
            new Binder(
                    new MapConfigurationPropertySource(
                        Map.of("learnrun.feedback.prompt-version", "report-v5")))
                .bindOrCreate("learnrun.feedback", FeedbackProperties.class),
            coachRules,
            objectMapper);
    assertTrue(prompts.explainsPlacement());
    worker = TestWorkers.create(context, provider, serverClock, prompts);
  }

  @AfterEach
  void tearDown() {
    TestWorkers.close(worker);
  }

  @Test
  void 첫_여정이_생길_때까지_기다렸다가_배치_근거를_넣어_만들고_placement로_내린다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = firstAssessment(account);

    assertFalse(worker.runOnce(), "여정이 없으면 집지 않는다");
    assertEquals("PENDING", requestValue(runId, "status"));

    insertFirstJourney(account.userId(), runId);
    // 갈 수 있는 거리는 측정(3km/20분) VDOT으로 구한다(Bug 513).
    String reachable =
        String.format("%.1f", Vdot.distanceFor(Vdot.of(3_000, 1_200_000), 1_800_000) / 1000);
    fake.enqueue(
        FakeScript.sections(
            "쉬지 않고 20분 동안 3km를 달렸어요.",
            "이 페이스면 30분에 " + reachable + "km쯤 갈 수 있어서, 조금 여유를 두고 3.97km부터 시작해요.",
            "1단계는 1km당 7분 18초~7분 48초로 30분을 채워 봐요.",
            null));
    assertTrue(worker.runOnce());

    assertEquals(
        "GENERATED", requestValue(runId, "status"), requestValue(runId, "validation::text"));
    assertEquals("report-v5", requestValue(runId, "prompt_version"));
    assertEquals("input-items-v4", requestValue(runId, "input_items_version"));
    assertEquals("EXTEND", requestValue(runId, "input_summary->'placement'->>'journeyKind'"));
    assertEquals(
        "3970.0", requestValue(runId, "input_summary->'placement'->>'stage1DistanceMeters'"));
    JsonNode view = getFeedback(account, runId);
    assertTrue(view.get("placement").asBoolean());
    assertEquals("1단계는 1km당 7분 18초~7분 48초로 30분을 채워 봐요.", view.get("sections").get("next").asText());
  }

  @Test
  void 십분_안에_여정이_없으면_배치_근거_없이_일반_세_칸으로_만든다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = firstAssessment(account);
    FeedbackWorker later =
        TestWorkers.create(
            context, provider, Clock.offset(serverClock, Duration.ofMinutes(11)), prompts);
    try {
      fake.enqueue(
          FakeScript.sections(
              "편한 페이스로 측정을 마쳤어요.", "이번엔 크게 아쉬운 점이 없었어요.", "다음에도 편한 페이스로 달려 봐요.", null));
      assertTrue(later.runOnce());
    } finally {
      TestWorkers.close(later);
    }

    assertEquals(
        "GENERATED", requestValue(runId, "status"), requestValue(runId, "validation::text"));
    assertEquals("t", requestValue(runId, "(input_summary->'placement') = 'null'::jsonb"));
    assertFalse(getFeedback(account, runId).get("placement").asBoolean());
  }

  // 유효한 첫 측정 run. 동기화 표본(기록 유지)을 측정 run으로 바꾸고 측정 결과를 붙인다.
  private UUID firstAssessment(TestAccount account) {
    UUID runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    jdbc.update(
        "UPDATE runs SET kind = 'ASSESSMENT',"
            + " start_snapshot = jsonb_set(start_snapshot, '{kind}', '\"ASSESSMENT\"') WHERE id = ?",
        runId);
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms,
            distance_meters, end_reason, perceived_exertion, valid, measured_at, axis, goal, revision,
            updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1200000, 3000, 'USER', 3, true, now(), 'DURATION',
            %s, 0, now())
        """
            .formatted(GOAL),
        UUID.randomUUID(),
        account.userId(),
        runId);
    return runId;
  }

  /** 3km/20분 측정으로 만든 30분 늘리기 첫 여정(1단계 3.97km, VDOT 22.95). */
  private void insertFirstJourney(UUID userId, UUID runId) {
    UUID measurement =
        jdbc.queryForObject(
            "SELECT id FROM measurement_results WHERE run_id = ?", UUID.class, runId);
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, goal, recommended_first_goal,
            reason, recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', %s, %s, 'MEASURED', %s, 'INITIAL_SELECTION',
            'AWAITING_SELECTION', 0, now())
        """
            .formatted(GOAL, GOAL, PACE),
        reservation,
        userId,
        measurement);
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            ladder_reservation_id, basis_run_id, basis_measurement_id, first_stage_number,
            first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, revision, updated_at, journey_id, journey_index, kind, fixed_duration_ms,
            final_target_distance_meters, final_target_record_ms, journey_goal, intermediate_goal,
            previous_ladder_id, start_vdot, first_gap)
        VALUES (?, ?, 'DURATION', NULL, 'FIRST_ASSESSMENT', ?, ?, ?, 1,
            '{"axis": "DURATION", "durationMs": 1800000, "distanceMeters": 3970}', %s::jsonb, 17,
            'stage-2.0.0', now(), now(), 0, now(), ?, 1, 'EXTEND', 1800000, 5000, NULL,
            '{"axis": "DURATION", "durationMs": 1800000, "distanceMeters": 5000}', false, NULL,
            22.95, 0.53)
        """
            .formatted(PACE),
        UUID.randomUUID(),
        userId,
        reservation,
        runId,
        measurement,
        UUID.randomUUID());
  }

  private String requestValue(UUID runId, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM feedback_requests WHERE run_id = ?", String.class, runId);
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
