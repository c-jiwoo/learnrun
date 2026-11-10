package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T021: run report가 서버에 반영되면 요청 행이 runId당 하나 생기고, worker가 fake provider로 문장을 만들어 결과로 남긴다. 같은 run을
 * 다시 보내거나 보강 요청을 여러 번 해도 외부 호출은 한 번이다. 시작 시각이 같아도 runId가 다르면 각각 만든다. 같은 계정은 worker 하나만 집는다.
 */
class FeedbackFlowIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant STARTED_AT = FeedbackRunFixture.STARTED_AT;
  // 018부터 getRunFeedback 응답에 formatVersion·sections가 더해진다.
  private static final OpenApiContractValidator REPORT_CONTRACT =
      OpenApiContractValidator.forSpec("018-ai-report");

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker worker;
  @Autowired DataSource dataSource;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;

  @BeforeEach
  void reset() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
  }

  @Test
  void report가_반영되면_요청_하나가_생기고_worker가_문장을_만든다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, consent(account), STARTED_AT);

    assertEquals(1, requestRows(runId));
    assertEquals("PENDING", status(runId));
    assertTrue(worker.runOnce());

    assertEquals("GENERATED", status(runId), failureReason(runId));
    JsonNode view = getFeedback(account, runId, 200);
    assertEquals("GENERATED", view.get("status").asText());
    assertEquals("오늘 목표 페이스 안에서 82% 달렸어요.", view.get("sentences").get(0).asText());
    assertTrue(view.get("displayOnResult").asBoolean());
    assertEquals("SENTENCES_V1", view.get("formatVersion").asText());
    assertTrue(view.get("sections").isNull());
    assertEquals(
        new TreeSet<>(
            Set.of(
                "runId",
                "status",
                "sentences",
                "formatVersion",
                "sections",
                "recommendationReason",
                "placement",
                "displayOnResult",
                "requestedAt",
                "generatedAt",
                "revision",
                "updatedAt")),
        fieldNames(view));
    assertEquals(1, fake.received().size());
    assertFalse(worker.runOnce());
  }

  @Test
  void 세_칸_결과는_GENERATED일_때만_칸을_내려_주고_문장은_빈_목록이다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, consent(account), STARTED_AT);

    JsonNode pending = getFeedback(account, runId, 200);
    jdbc.update(
        """
        UPDATE feedback_results SET status = 'GENERATED', format_version = 'SECTIONS_V1',
            sections = '{"good": "끝까지 완주했어요.", "shortfall": "이번엔 크게 아쉬운 점이 없었어요.",
                "next": "다음에도 이렇게 달려 봐요."}'::jsonb,
            generated_at = now(), revision = revision + 1
        WHERE run_id = ?
        """,
        runId);
    JsonNode generated = getFeedback(account, runId, 200);
    jdbc.update(
        """
        UPDATE feedback_results SET status = 'HIDDEN', sections = NULL, hidden_at = now(),
            revision = revision + 1
        WHERE run_id = ?
        """,
        runId);
    JsonNode hidden = getFeedback(account, runId, 200);

    assertEquals("PENDING", pending.get("status").asText());
    assertEquals("SENTENCES_V1", pending.get("formatVersion").asText());
    assertTrue(pending.get("sections").isNull());
    assertEquals("SECTIONS_V1", generated.get("formatVersion").asText());
    assertEquals(0, generated.get("sentences").size());
    assertEquals("끝까지 완주했어요.", generated.get("sections").get("good").asText());
    assertEquals("이번엔 크게 아쉬운 점이 없었어요.", generated.get("sections").get("shortfall").asText());
    assertEquals("다음에도 이렇게 달려 봐요.", generated.get("sections").get("next").asText());
    assertEquals(Set.of("good", "shortfall", "next"), fieldNames(generated.get("sections")));
    assertEquals("HIDDEN", hidden.get("status").asText());
    assertEquals("SECTIONS_V1", hidden.get("formatVersion").asText());
    assertTrue(hidden.get("sections").isNull());
    assertEquals(0, hidden.get("sentences").size());
  }

  @Test
  void 같은_run을_다시_보내고_보강을_세_번_해도_요청_하나_호출_한_번이다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, consent(account), STARTED_AT);
    sync(account, item(runId, "report", RunSamples.report(), 1));
    for (int i = 0; i < 3; i++) {
      mockMvc
          .perform(
              MockMvcRequestBuilders.post("/api/v1/me/runs/{runId}/feedback", runId)
                  .header("Authorization", "Bearer " + account.accessToken()))
          .andReturn();
    }
    worker.runOnce();
    worker.runOnce();

    assertEquals(1, requestRows(runId));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 시작_시각이_같아도_runId가_다르면_요청을_각각_만든다() {
    TestAccount account = createAccount();
    UUID consent = consent(account);
    UUID first = syncRun(account, consent, STARTED_AT);
    UUID second = syncRun(account, consent, STARTED_AT);

    assertEquals(1, requestRows(first));
    assertEquals(1, requestRows(second));
  }

  @Test
  void 다른_worker가_집는_중인_계정은_건너뛰고_다음_계정을_집는다() throws Exception {
    TestAccount busy = createAccount();
    TestAccount free = createAccount();
    UUID busyRun = syncRun(busy, consent(busy), STARTED_AT);
    UUID freeRun = syncRun(free, consent(free), STARTED_AT);

    // 다른 worker가 busy 계정의 claim 트랜잭션을 연 채로 있는 상황.
    try (Connection other = dataSource.getConnection()) {
      other.setAutoCommit(false);
      try (PreparedStatement lock =
          other.prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?), hashtext(?))")) {
        lock.setString(1, FeedbackWorker.CLAIM_LOCK);
        lock.setString(2, busy.userId().toString());
        lock.execute();
      }
      drainWorker();
      assertEquals("GENERATED", status(freeRun), failureReason(freeRun));
      assertEquals("PENDING", status(busyRun));
      other.rollback();
    }

    drainWorker();
    assertEquals("GENERATED", status(busyRun), failureReason(busyRun));
  }

  @Test
  void 시작_때_AI_동의가_없으면_외부_호출_없이_NO_CONSENT다() throws Exception {
    TestAccount account = createAccount();
    UUID runId = syncRun(account, null, STARTED_AT);

    assertEquals("NO_CONSENT", status(runId));
    assertFalse(worker.runOnce());
    assertEquals(0, fake.received().size());
    assertEquals("NO_CONSENT", getFeedback(account, runId, 200).get("status").asText());
  }

  @Test
  void 보강_요청은_report가_없으면_409_다른_계정_run이면_404다() throws Exception {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID consent = consent(account);
    UUID runId = UUID.randomUUID();
    sync(account, item(runId, "start", RunSamples.start(STARTED_AT, consent, null), 0));

    MvcResult notSynced =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/me/runs/{runId}/feedback", runId)
                    .header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    assertEquals(409, notSynced.getResponse().getStatus());
    assertTrue(notSynced.getResponse().getContentAsString().contains("REPORT_NOT_SYNCED"));
    getFeedback(account, runId, 404);
    getFeedback(other, syncRun(account, consent, STARTED_AT), 404);
  }

  @Test
  void 증분_조회는_cursor_뒤에_바뀐_결과만_돌려준다() throws Exception {
    TestAccount account = createAccount();
    UUID first = syncRun(account, consent(account), STARTED_AT);
    JsonNode page = listChanges(account, null);
    assertEquals(1, page.get("items").size());
    String cursor = page.get("nextCursor").asText();

    worker.runOnce();
    JsonNode next = listChanges(account, cursor);

    assertEquals(1, next.get("items").size());
    assertEquals(first.toString(), next.get("items").get(0).get("runId").asText());
    assertEquals("GENERATED", next.get("items").get(0).get("status").asText());
    assertEquals(0, listChanges(account, next.get("nextCursor").asText()).get("items").size());
  }

  private void drainWorker() {
    for (int i = 0; i < 50 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  private UUID syncRun(TestAccount account, @Nullable UUID consent, Instant startedAt) {
    return fixture.syncRun(account, consent, startedAt);
  }

  private UUID consent(TestAccount account) {
    return fixture.consent(account);
  }

  private ObjectNode item(UUID runId, String section, Object payload, long baseRevision) {
    return fixture.item(runId, section, payload, baseRevision);
  }

  private void sync(TestAccount account, ObjectNode... items) {
    fixture.sync(account, items);
  }

  private int requestRows(UUID runId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_requests WHERE run_id = ?", Integer.class, runId);
  }

  private String failureReason(UUID runId) {
    return jdbc.queryForObject(
        "SELECT coalesce(failure_reason, '') FROM feedback_requests WHERE run_id = ?",
        String.class,
        runId);
  }

  private String status(UUID runId) {
    return jdbc.queryForObject(
        "SELECT status FROM feedback_results WHERE run_id = ?", String.class, runId);
  }

  private JsonNode getFeedback(TestAccount account, UUID runId, int expectedStatus)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get("/api/v1/me/runs/{runId}/feedback", runId)
                    .header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    assertEquals(
        expectedStatus,
        result.getResponse().getStatus(),
        result.getResponse().getContentAsString());
    if (expectedStatus == 200) {
      REPORT_CONTRACT.assertValid(result);
    }
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode listChanges(TestAccount account, @Nullable String cursor) throws Exception {
    var request =
        MockMvcRequestBuilders.get("/api/v1/me/feedback")
            .header("Authorization", "Bearer " + account.accessToken());
    if (cursor != null) {
      request = request.param("cursor", cursor);
    }
    MvcResult result = mockMvc.perform(request).andReturn();
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private static Set<String> fieldNames(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
