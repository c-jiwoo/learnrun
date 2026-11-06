package com.learnrun.feedback.weekly.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.consent.ConsentService;
import com.learnrun.consent.ConsentWithdraw;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.retention.FeedbackRetentionJob;
import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T078: AI_FEEDBACK 동의를 철회하면 그 사용자의 주간 요청에서 입력 요약·응답 원문·검사 상세·표본 링크와 표본 항목의 입력 요약을 지운다(spec FR-034,
 * quickstart C4). 리포트의 수치·AI 글·상태와 요청 상태는 남기고 다른 계정은 건드리지 않는다. 철회 이벤트를 놓쳐도 매시 job이 같은 결과를 내므로 24시간
 * 안에 처리된다.
 */
class WeeklyConsentPurgeIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  private static final Instant MONDAY_0305 = seoul("2026-10-26T03:05");
  private static final Instant WITHDRAWN_AT = seoul("2026-10-26T10:00");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired ConsentService consents;
  @Autowired FeedbackRetentionJob job;
  @Autowired WeeklyReportPurgeService purge;
  @Autowired DataSource dataSource;

  private FeedbackRunFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @AfterEach
  void cleanSamples() {
    // 표본은 계정 식별자가 없어 users 삭제로 지워지지 않는다.
    jdbc.update("DELETE FROM feedback_review_samples");
  }

  @Test
  void 철회하면_그_사용자_주간_요청의_운영_기록만_지우고_리포트와_다른_계정은_남긴다() {
    TestAccount account = createAccount();
    UUID consent = generated(account);
    TestAccount other = createAccount();
    generated(other);
    UUID item = reviewItem(account);
    UUID otherItem = reviewItem(other);

    withdraw(account, consent);

    assertPurged(account);
    assertEquals(0, links(item));
    assertNull(itemSummary(item));
    assertReportKept(account);

    assertKept(other);
    assertEquals(1, links(otherItem));
    assertNotNull(itemSummary(otherItem));
  }

  @Test
  void 철회_이벤트를_놓쳐도_매시_job이_같은_결과를_낸다() {
    TestAccount account = createAccount();
    UUID consent = generated(account);
    UUID item = reviewItem(account);
    // 001 철회 이벤트 없이 동의 행만 철회 상태가 됐다.
    jdbc.update(
        "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE id = ?",
        WITHDRAWN_AT.atOffset(ZoneOffset.UTC),
        WITHDRAWN_AT.atOffset(ZoneOffset.UTC),
        consent);

    job.run();

    assertPurged(account);
    assertEquals(0, links(item));
    assertNull(itemSummary(item));
    assertReportKept(account);
    assertEquals(0, purge.purgeWithdrawn());
  }

  @Test
  void 다른_트랜잭션이_요청_행을_잡고_있으면_이벤트_정리는_건너뛰고_매시_job_경로가_잠금이_풀린_뒤_정리한다() throws SQLException {
    TestAccount account = createAccount();
    UUID consent = generated(account);
    UUID item = reviewItem(account);

    // worker가 요청 행을 잡고 있는 것처럼 별도 연결의 트랜잭션에서 행을 잠근 채로 철회한다.
    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement(
              "SELECT id FROM weekly_report_requests WHERE user_id = ? FOR UPDATE")) {
        lock.setObject(1, account.userId());
        lock.executeQuery().close();
      }

      withdraw(account, consent);

      // SKIP LOCKED라 이벤트 정리는 0건으로 끝나고 운영 기록이 그대로 남는다.
      assertKept(account);
      assertEquals(1, links(item));
      assertNotNull(itemSummary(item));
      holder.rollback();
    }

    assertEquals(1, purge.purgeWithdrawn());

    assertPurged(account);
    assertEquals(0, links(item));
    assertNull(itemSummary(item));
    assertReportKept(account);
  }

  @Test
  void 이미_보관_기간으로_정리한_요청의_사유는_바꾸지_않는다() {
    TestAccount account = createAccount();
    UUID consent = generated(account);
    reviewItem(account);
    jdbc.update(
        """
        UPDATE weekly_report_requests
        SET input_summary = NULL, raw_response = NULL, validation = NULL,
            purged_at = now(), purge_reason = 'RETENTION'
        WHERE user_id = ?""",
        account.userId());

    withdraw(account, consent);

    Map<String, Object> request = request(account);
    assertEquals("RETENTION", request.get("purge_reason"));
    assertEquals(0, count("weekly_report_review_links"));
  }

  // 지난주 run 둘로 주간 리포트를 만들고 fake provider로 AI 글까지 받는다.
  private UUID generated(TestAccount account) {
    UUID consent = fixture.consent(account);
    run(account, consent, seoul("2026-10-21T07:00"));
    run(account, consent, seoul("2026-10-23T07:00"));
    scheduler.runTick(MONDAY_0305);
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주에도 꾸준히 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요."),
            List.of("이번 주도 지금처럼 달려요.", "가볍게 시작해요.")));
    assertTrue(worker.runOnce());
    assertEquals("GENERATED", report(account).get("ai_status"));
    assertKept(account);
    return consent;
  }

  private void run(TestAccount account, UUID consent, Instant startedAt) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(SEOUL).toLocalDate();
    RunStart start =
        RunSamples.start(startedAt, consent, null)
            .withZoneId(SEOUL.getId())
            .withLocalDate(local)
            .withBelongingWeek(local.with(DayOfWeek.MONDAY));
    fixture.sync(
        account,
        fixture.item(runId, "start", start, 0),
        fixture.item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        fixture.item(runId, "report", RunSamples.report(), 0));
    jdbc.update("UPDATE runs SET judgement_status = 'PASSED' WHERE id = ?", runId);
  }

  // 운영 점검 표본에 이 사용자의 주간 요청을 하나 담는다(US6이 만들 표본과 같은 모양).
  private UUID reviewItem(TestAccount account) {
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'reviewer', now() - interval '1 day', now(), 1)""",
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, kind, sentences, weekly_sections, input_summary,
            prompt_version, validator_version)
        SELECT ?, ?, 'WEEKLY_REPORT', '[]'::jsonb, w.ai_sections, r.input_summary, r.prompt_version,
            r.validator_version
        FROM weekly_report_requests r
        JOIN weekly_reports w ON w.user_id = r.user_id AND w.week_start = r.week_start
        WHERE r.user_id = ?""",
        item,
        sample,
        account.userId());
    jdbc.update(
        """
        INSERT INTO weekly_report_review_links (review_item_id, request_id)
        SELECT ?, id FROM weekly_report_requests WHERE user_id = ?""",
        item,
        account.userId());
    return item;
  }

  private void withdraw(TestAccount account, UUID consent) {
    consents.withdraw(
        account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), WITHDRAWN_AT));
  }

  private void assertPurged(TestAccount account) {
    Map<String, Object> row = request(account);
    assertNull(row.get("input_summary"));
    assertNull(row.get("raw_response"));
    assertNull(row.get("validation"));
    assertNotNull(row.get("purged_at"));
    assertEquals("CONSENT_WITHDRAWN", row.get("purge_reason"));
    assertEquals("GENERATED", row.get("status"));
    assertNotNull(row.get("latency_ms"));
  }

  private void assertKept(TestAccount account) {
    Map<String, Object> row = request(account);
    assertNotNull(row.get("input_summary"));
    assertNotNull(row.get("raw_response"));
    assertNotNull(row.get("validation"));
    assertNull(row.get("purged_at"));
  }

  private void assertReportKept(TestAccount account) {
    Map<String, Object> report = report(account);
    assertEquals("GENERATED", report.get("ai_status"));
    assertNotNull(report.get("ai_sections"));
    assertNotNull(report.get("summary"));
  }

  private Map<String, Object> request(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_report_requests WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WEEK);
  }

  private Map<String, Object> report(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WEEK);
  }

  private int links(UUID item) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM weekly_report_review_links WHERE review_item_id = ?",
        Integer.class,
        item);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  private String itemSummary(UUID item) {
    return jdbc.queryForObject(
        "SELECT input_summary::text FROM feedback_review_items WHERE id = ?", String.class, item);
  }

  private static Instant seoul(String localDateTime) {
    return LocalDateTime.parse(localDateTime).atZone(SEOUL).toInstant();
  }
}
