package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.ZoneOffset;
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
  private static final Instant AGREED_AT = Instant.parse("2026-10-20T00:00:00Z");
  // 동의 문서 seed 발효(2026-10-19) 뒤, 실제 현재 시각보다 앞. 테스트 토큰이 실제 시각으로 발급되므로 시계를 고정하지 않는다.
  private static final Instant STARTED_AT = Instant.parse("2026-10-21T22:00:00Z");

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker worker;
  @Autowired DataSource dataSource;

  private FakeFeedbackProvider fake;

  @BeforeEach
  void reset() {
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
    assertEquals(
        new TreeSet<>(
            Set.of(
                "runId",
                "status",
                "sentences",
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

  // 앞 테스트가 남긴 대기 요청도 함께 처리된다.
  private void drainWorker() {
    for (int i = 0; i < 50 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  private UUID syncRun(TestAccount account, @Nullable UUID consent, Instant startedAt) {
    UUID runId = UUID.randomUUID();
    sync(
        account,
        item(runId, "start", RunSamples.start(startedAt, consent, null), 0),
        item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        item(runId, "report", RunSamples.report(), 0));
    return runId;
  }

  private UUID consent(TestAccount account) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, '1.0.0', ?, NULL, NULL, ?)""",
        id,
        account.userId(),
        ConsentKind.AI_FEEDBACK.name(),
        AGREED_AT.atOffset(ZoneOffset.UTC),
        AGREED_AT.atOffset(ZoneOffset.UTC));
    return id;
  }

  private ObjectNode item(UUID runId, String section, Object payload, long baseRevision) {
    return RunSamples.item(objectMapper, runId, section, payload, baseRevision);
  }

  private List<BatchItemResult> sync(TestAccount account, ObjectNode... items) {
    RunBatch body;
    try {
      body = objectMapper.treeToValue(RunSamples.batch(objectMapper, items), RunBatch.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    List<BatchItemResult> results = runSync.sync(account.userId(), body, "test").results();
    // 표본이 001 검사에서 거절되면 피드백 흐름이 아니라 표본이 틀린 것이다.
    for (BatchItemResult result : results) {
      assertEquals(BatchItemStatus.APPLIED, result.status(), result.toString());
    }
    return results;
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
