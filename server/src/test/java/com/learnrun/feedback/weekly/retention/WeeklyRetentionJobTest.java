package com.learnrun.feedback.weekly.retention;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.learnrun.auth.Secrets;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.admin.FeedbackReviewService;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.retention.FeedbackPurgeService;
import com.learnrun.feedback.retention.FeedbackRetentionJob;
import com.learnrun.feedback.weekly.WeeklyReportFixture;
import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.error.ApiException;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 018 T088: 90일 지난 주간 리포트 요청의 입력 요약·응답 원문·검사 상세와 표본 대응표를 지운다(FR-034, quickstart O4). 사용자에게 보인 리포트
 * 내용은 남기고, 배치·잠금 규칙은 010 러닝 리포트 정리와 같다.
 */
class WeeklyRetentionJobTest extends EmbeddedPostgresIntegrationTest {
  @Autowired FeedbackRetentionJob job;
  @Autowired FeedbackPurgeService purge;
  @Autowired FeedbackReviewService reviews;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired RunSyncService runSync;
  @Autowired PlatformTransactionManager transactions;

  private WeeklyReportFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void prepare() {
    jdbc.update(
        "UPDATE feedback_settings SET generation_enabled = true, weekly_generation_enabled = true, reason = NULL");
    fixture = new WeeklyReportFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 지난_주간_요청과_표본_입력만_지우고_리포트_내용과_새_요청은_남긴다() {
    TestAccount old = generated();
    TestAccount fresh = generated();
    UUID item = sampleItemOf(old);
    Map<String, Object> reportBefore = report(old);
    age(old);

    job.run();

    assertPurged(old);
    Map<String, Object> reportAfter = report(old);
    assertEquals("GENERATED", reportAfter.get("ai_status"));
    for (String column : List.of("ai_sections", "summary", "picks", "revision")) {
      assertEquals(
          String.valueOf(reportBefore.get(column)), String.valueOf(reportAfter.get(column)));
    }
    assertNull(
        jdbc.queryForObject(
            "SELECT input_summary::text FROM feedback_review_items WHERE id = ?",
            String.class,
            item));
    assertNotNull(
        jdbc.queryForObject(
            "SELECT weekly_sections::text FROM feedback_review_items WHERE id = ?",
            String.class,
            item));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM weekly_report_review_links WHERE review_item_id = ?",
            Integer.class,
            item));
    assertNotNull(request(fresh).get("input_summary"));
    assertNull(request(fresh).get("purged_at"));

    // 다시 돌려도 처음 정리 시각을 유지한다.
    Object at = request(old).get("purged_at");
    job.run();
    assertEquals(at, request(old).get("purged_at"));

    // 대응표가 정리된 표본으로는 감출 수 없다.
    ApiException expired =
        assertThrows(
            ApiException.class,
            () ->
                reviews.judge(
                    item,
                    new FeedbackReviewService.ReviewJudgement(
                        FeedbackReviewService.Verdict.UNSUITABLE, null, null, true),
                    Secrets.sha256Hex("operator@example.com")));
    assertEquals("REVIEW_LINK_EXPIRED", expired.getCode());
    assertEquals("GENERATED", report(old).get("ai_status"));
  }

  @Test
  void 잠긴_만료_요청은_건너뛰고_다음_실행에서_정리한다() {
    TestAccount account = generated();
    age(account);
    var executor = Executors.newSingleThreadExecutor();
    try {
      new TransactionTemplate(transactions)
          .executeWithoutResult(
              status -> {
                jdbc.queryForObject(
                    "SELECT id FROM weekly_report_requests WHERE user_id = ? FOR UPDATE",
                    UUID.class,
                    account.userId());
                int skipped =
                    assertDoesNotThrow(
                        () ->
                            executor
                                .submit(() -> purge.purgeExpiredWeekly(Duration.ofDays(90)))
                                .get(10, TimeUnit.SECONDS));
                assertEquals(0, skipped);
              });
      assertNotNull(request(account).get("input_summary"));
      assertEquals(1, purge.purgeExpiredWeekly(Duration.ofDays(90)));
      assertPurged(account);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void 주간_정리도_이백건씩_새_트랜잭션으로_나눠_커밋한다() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    List<UUID> first = java.util.stream.Stream.generate(UUID::randomUUID).limit(200).toList();
    when(jdbc.queryForList(anyString(), eq(UUID.class), any(Object[].class)))
        .thenReturn(first, List.of(UUID.randomUUID()), List.of());
    var service =
        new FeedbackPurgeService(
            jdbc, Clock.fixed(Instant.parse("2026-10-27T00:00:00Z"), ZoneOffset.UTC), manager);

    assertEquals(201, service.purgeExpiredWeekly(Duration.ofDays(90)));

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc, org.mockito.Mockito.times(3))
        .queryForList(sql.capture(), eq(UUID.class), any(Object[].class));
    for (String query : sql.getAllValues()) {
      assertTrue(query.contains("FROM weekly_report_requests r"), query);
      assertTrue(query.contains("weekly_report_review_links"), query);
      assertTrue(query.endsWith("LIMIT 200 FOR UPDATE SKIP LOCKED"), query);
    }
    ArgumentCaptor<TransactionDefinition> definitions =
        ArgumentCaptor.forClass(TransactionDefinition.class);
    verify(manager, org.mockito.Mockito.times(3)).getTransaction(definitions.capture());
    definitions
        .getAllValues()
        .forEach(
            definition ->
                assertEquals(
                    TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                    definition.getPropagationBehavior()));
    verify(manager, org.mockito.Mockito.times(3)).commit(any());
  }

  private TestAccount generated() {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    scheduler.runTick(WeeklyReportFixture.SEOUL_MONDAY_0305);
    fake.enqueue(WeeklyReportFixture.passingWeekly());
    assertTrue(worker.runOnce());
    assertEquals("GENERATED", report(account).get("ai_status"));
    assertNotNull(request(account).get("raw_response"));
    assertNotNull(request(account).get("validation"));
    return account;
  }

  // 표본 추출은 보관 기간 안의 요청만 고르므로 나이를 바꾸기 전에 뽑는다.
  private UUID sampleItemOf(TestAccount account) {
    var sample =
        reviews.draw(
            new FeedbackReviewService.SampleRequest(
                Instant.now().minus(Duration.ofDays(60)),
                Instant.now().plusSeconds(60),
                50,
                null,
                FeedbackReviewService.Kind.WEEKLY_REPORT),
            "test");
    UUID request =
        jdbc.queryForObject(
            "SELECT id FROM weekly_report_requests WHERE user_id = ?",
            UUID.class,
            account.userId());
    return sample.items().stream()
        .map(FeedbackReviewService.ReviewItem::reviewItemId)
        .filter(
            id ->
                jdbc.queryForObject(
                        "SELECT count(*) FROM weekly_report_review_links WHERE review_item_id = ? AND request_id = ?",
                        Integer.class,
                        id,
                        request)
                    == 1)
        .findFirst()
        .orElseThrow();
  }

  private void age(TestAccount account) {
    jdbc.update(
        "UPDATE weekly_report_requests SET created_at = now() - interval '91 days' WHERE user_id = ?",
        account.userId());
  }

  private void assertPurged(TestAccount account) {
    Map<String, Object> row = request(account);
    assertNull(row.get("input_summary"));
    assertNull(row.get("raw_response"));
    assertNull(row.get("validation"));
    assertEquals("RETENTION", row.get("purge_reason"));
    assertNotNull((Timestamp) row.get("purged_at"));
    assertNotNull(row.get("latency_ms"));
    assertEquals("GENERATED", row.get("status"));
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
