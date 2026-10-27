package com.learnrun.feedback.retention;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.application.TestWorkers;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** T054: 90일 정리와 응답 저장이 겹쳐도 지운 운영 정보가 되살아나지 않는다. */
class FeedbackRetentionJobTest extends EmbeddedPostgresIntegrationTest {
  @Autowired FeedbackRetentionJob job;
  @Autowired FeedbackWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired RunSyncService runSync;
  @Autowired ApplicationContext context;
  @Autowired Clock clock;
  @Autowired FeedbackPurgeService purge;
  @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
  private FeedbackRunFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void prepare() {
    jdbc.update("UPDATE feedback_settings SET generation_enabled = true, reason = NULL");
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 지난_운영_기록과_표본_입력만_지우고_문장과_신규_기록을_보존한다() {
    UUID old = pending();
    assertTrue(worker.runOnce());
    UUID fresh = pending();
    assertTrue(worker.runOnce());
    jdbc.update(
        "UPDATE feedback_requests SET created_at = now() - interval '91 days' WHERE run_id = ?",
        old);
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples(id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'test', now() - interval '100 days', now(), 1)
        """,
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items(id, sample_id, sentences, input_summary, prompt_version, validator_version)
        SELECT ?, ?, result.sentences, r.input_summary, r.prompt_version, r.validator_version
        FROM feedback_requests r JOIN feedback_results result ON result.run_id = r.run_id WHERE r.run_id = ?
        """,
        item,
        sample,
        old);
    jdbc.update(
        "INSERT INTO feedback_review_links(review_item_id, request_id) SELECT ?, id FROM feedback_requests WHERE run_id = ?",
        item,
        old);

    job.run();

    assertPurged(old);
    assertNull(
        jdbc.queryForObject(
            "SELECT input_summary::text FROM feedback_review_items WHERE id = ?",
            String.class,
            item));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_review_links WHERE review_item_id = ?",
            Integer.class,
            item));
    assertNotNull(
        jdbc.queryForObject(
            "SELECT input_summary::text FROM feedback_requests WHERE run_id = ?",
            String.class,
            fresh));
    var at =
        jdbc.queryForObject(
            "SELECT purged_at FROM feedback_requests WHERE run_id = ?",
            java.sql.Timestamp.class,
            old);
    job.run();
    assertEquals(
        at,
        jdbc.queryForObject(
            "SELECT purged_at FROM feedback_requests WHERE run_id = ?",
            java.sql.Timestamp.class,
            old));
  }

  @Test
  void 호출_중_보관_정리돼도_늦은_응답이_민감_컬럼을_다시_채우지_않는다() {
    UUID run = pending();
    FeedbackProvider delayed =
        new FeedbackProvider() {
          public String name() {
            return "fake";
          }

          public ProviderOutcome generate(ProviderRequest request) {
            jdbc.update(
                "UPDATE feedback_requests SET created_at = now() - interval '91 days' WHERE run_id = ?",
                run);
            job.run();
            return fake.generate(request);
          }
        };
    FeedbackWorker controlled = TestWorkers.create(context, delayed, clock);
    try {
      assertTrue(controlled.runOnce());
    } finally {
      TestWorkers.close(controlled);
    }
    assertPurged(run);
  }

  @Test
  void 잠긴_만료_요청은_다른_정리를_막지_않고_다음_실행에서_정리한다() {
    UUID run = pending();
    assertTrue(worker.runOnce());
    jdbc.update(
        "UPDATE feedback_requests SET created_at = now() - interval '91 days' WHERE run_id = ?",
        run);
    var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      new org.springframework.transaction.support.TransactionTemplate(transactions)
          .executeWithoutResult(
              status -> {
                jdbc.queryForObject(
                    "SELECT id FROM feedback_requests WHERE run_id = ? FOR UPDATE",
                    UUID.class,
                    run);
                int skipped =
                    assertDoesNotThrow(
                        () ->
                            executor
                                .submit(() -> purge.purgeExpired(java.time.Duration.ofDays(90)))
                                .get(10, java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(0, skipped);
                assertNotNull(
                    jdbc.queryForObject(
                        "SELECT input_summary::text FROM feedback_requests WHERE run_id = ?",
                        String.class,
                        run));
              });
      assertEquals(1, purge.purgeExpired(java.time.Duration.ofDays(90)));
      assertPurged(run);
    } finally {
      executor.shutdownNow();
    }
  }

  private UUID pending() {
    var account = createAccount();
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    return fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
  }

  private void assertPurged(UUID run) {
    var row =
        jdbc.queryForMap(
            "SELECT input_summary, raw_response, validation, purge_reason, purged_at, latency_ms FROM feedback_requests WHERE run_id = ?",
            run);
    assertNull(row.get("input_summary"));
    assertNull(row.get("raw_response"));
    assertNull(row.get("validation"));
    assertEquals("RETENTION", row.get("purge_reason"));
    assertNotNull(row.get("purged_at"));
    assertNotNull(row.get("latency_ms"));
    assertEquals(
        "GENERATED",
        jdbc.queryForObject(
            "SELECT status FROM feedback_results WHERE run_id = ?", String.class, run));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT jsonb_array_length(sentences) FROM feedback_results WHERE run_id = ?",
            Integer.class,
            run));
  }
}
