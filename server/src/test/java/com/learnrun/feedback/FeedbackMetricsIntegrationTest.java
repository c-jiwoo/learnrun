package com.learnrun.feedback;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.lang.Nullable;

/** 운영 SQL을 실제 PostgreSQL에서 실행해 분모·15초 경계·빈 표본을 확인한다. */
class FeedbackMetricsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;

  @Test
  void anonymousReviewSamplesAreRemovedBySharedCleanup() throws IOException {
    UUID sample = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples(id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'cleanup-regression', now(), now(), 1)
        """,
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items(id, sample_id, sentences, prompt_version, validator_version,
            verdict, reason, judged_at)
        VALUES (?, ?, '["잘 달렸어요."]', 'feedback-v1', 'validator-v1',
            'UNSUITABLE', 'FACT_MISMATCH', now())
        """,
        UUID.randomUUID(),
        sample);
    try {
      // 다음 테스트가 시작될 때 실행되는 공통 정리 경로를 그대로 검증한다.
      cleanDatabase();
      assertEquals(0L, metrics().get(2).get("reviewed_count"));
      assertEquals(
          0L, jdbc.queryForObject("SELECT count(*) FROM feedback_review_samples", Long.class));
    } finally {
      jdbc.update("DELETE FROM feedback_review_samples WHERE id = ?", sample);
    }
  }

  @Test
  void 데이터가_없으면_비율은_null이고_표본은_부족하다() throws IOException {
    List<Map<String, Object>> metrics = metrics();
    assertNull(metrics.get(0).get("within_15s_ratio"));
    assertNull(metrics.get(1).get("helpful_ratio"));
    assertNull(metrics.get(2).get("unsuitable_ratio"));
    assertEquals(false, metrics.get(2).get("sample_sufficient"));
    assertNull(metrics.get(3).get("server_display_ratio"));
    assertNull(metrics.get(4).get("mean_sync_delay_seconds"));
    assertNull(metrics.get(5).get("sections_within_15s_ratio"));
    assertNull(metrics.get(6).get("on_time_ratio"));
    assertEquals(0L, metrics.get(7).get("number_mismatch_count"));
    assertNull(metrics.get(8).get("run_unsuitable_ratio"));
    assertNull(metrics.get(8).get("weekly_unsuitable_ratio"));
    assertEquals(false, metrics.get(8).get("weekly_sample_sufficient"));
    assertEquals(0L, metrics.get(9).get("duplicate_weekly_report_count"));
    assertEquals(0L, metrics.get(10).get("sent_while_off_count"));
    assertNull(metrics.get(11).get("read_in_week_ratio"));
  }

  @Test
  void 열다섯_초_경계와_실패_이탈_시계_오차를_구분한다() throws IOException {
    var account = createAccount();
    var fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    UUID consent = fixture.consent(account);
    List<UUID> runs = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      UUID run =
          fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT.plusSeconds(i * 3600L));
      runs.add(run);
      jdbc.update(
          """
          INSERT INTO feedback_reactions(run_id, user_id, result_opened_at,
              shown_on_result_at, helpful_at, revision, updated_at)
          VALUES (?, ?, TIMESTAMPTZ '2026-10-27 00:00:00Z',
              CASE WHEN ? = 3 THEN NULL ELSE TIMESTAMPTZ '2026-10-27 00:00:00Z'
                  + (? * interval '1 second') END,
              CASE WHEN ? = 0 THEN TIMESTAMPTZ '2026-10-27 00:00:12Z' ELSE NULL END, 0, now())
          """,
          run,
          account.userId(),
          i,
          new int[] {0, 15, 16, 0, -1}[i],
          i);
      jdbc.update(
          """
          UPDATE runs SET ended_at = TIMESTAMPTZ '2026-10-27 00:00:00Z' WHERE id = ?
          """,
          run);
      jdbc.update(
          """
          UPDATE feedback_requests SET created_at = TIMESTAMPTZ '2026-10-27 00:00:10Z' WHERE run_id = ?
          """,
          run);
      if (i == 0)
        jdbc.update(
            """
          UPDATE feedback_results SET status = 'GENERATED', sentences = '["잘 달렸어요."]',
              display_on_result = true WHERE run_id = ?
          """,
            run);
    }
    List<Map<String, Object>> metrics = metrics();
    assertEquals(5L, metrics.get(0).get("opened_count"));
    assertEquals(2L, metrics.get(0).get("within_15s_count"));
    assertEquals(0.4, number(metrics.get(0), "within_15s_ratio"), 0.0001);
    assertEquals(1L, metrics.get(0).get("invalid_clock_count"));
    assertEquals(4L, metrics.get(1).get("shown_count"));
    assertEquals(0.25, number(metrics.get(1), "helpful_ratio"), 0.0001);
    assertEquals(0.2, number(metrics.get(3), "server_display_ratio"), 0.0001);
    assertEquals(10.0, number(metrics.get(4), "mean_sync_delay_seconds"), 0.0001);

    // 018 SC-001은 세 칸 템플릿으로 호출한 요청만 본다(0초·15초·16초 run).
    jdbc.update("UPDATE feedback_requests SET prompt_version = 'feedback-v1'");
    for (UUID run : runs.subList(0, 3))
      jdbc.update(
          "UPDATE feedback_requests SET prompt_version = 'report-v1' WHERE run_id = ?", run);
    Map<String, Object> sections = metrics().get(5);
    assertEquals(3L, sections.get("sections_opened_count"));
    assertEquals(2L, sections.get("sections_within_15s_count"));
    assertEquals(2.0 / 3, number(sections, "sections_within_15s_ratio"), 0.0001);
  }

  @Test
  void 주간_리포트_마감_알림_열람을_사용자_zone_기준으로_센다() throws IOException {
    var runner = createAccount();
    var off = createAccount();
    var noReport = createAccount();
    // 제때 만들고 알림 뒤 그 주 안에 연 리포트, 마감 뒤에 만든 리포트 두 개(같은 주에 알림 두 번).
    weeklyReport(
        runner.userId(),
        "2026-10-19",
        "2026-10-26 08:59+09",
        "2026-10-26 09:00+09",
        "2026-11-01 23:00+09");
    weeklyReport(runner.userId(), "2026-10-12", "2026-10-19 09:30+09", "2026-10-19 09:30+09", null);
    weeklyReport(runner.userId(), "2026-10-05", "2026-10-19 09:40+09", "2026-10-19 09:40+09", null);
    // 알림을 끈 뒤 보낸 리포트. 그 주가 지난 다음에 열었다.
    jdbc.update(
        """
        UPDATE user_profiles SET weekly_report_notification_receive = false,
            updated_at = TIMESTAMPTZ '2026-10-20 00:00:00+09' WHERE user_id = ?""",
        off.userId());
    weeklyReport(
        off.userId(),
        "2026-10-19",
        "2026-10-26 03:10+09",
        "2026-10-26 09:00+09",
        "2026-11-02 00:30+09");
    // 대상 run이 있는데 리포트가 없는 주.
    new FeedbackRunFixture(runSync, objectMapper, jdbc)
        .syncRun(noReport, null, FeedbackRunFixture.STARTED_AT);

    List<Map<String, Object>> metrics = metrics();
    Map<String, Object> deadline = metrics.get(6);
    assertEquals(5L, deadline.get("target_count"));
    assertEquals(2L, deadline.get("on_time_count"));
    assertEquals(2L, deadline.get("late_count"));
    assertEquals(1L, deadline.get("missing_count"));
    assertEquals(0.4, number(deadline, "on_time_ratio"), 0.0001);
    assertEquals(0L, metrics.get(9).get("duplicate_weekly_report_count"));
    Map<String, Object> notify = metrics.get(10);
    assertEquals(4L, notify.get("sent_count"));
    assertEquals(1L, notify.get("sent_while_off_count"));
    assertEquals(1L, notify.get("sent_twice_in_week_count"));
    Map<String, Object> read = metrics.get(11);
    assertEquals(4L, read.get("notified_count"));
    assertEquals(1L, read.get("read_in_week_count"));
    assertEquals(0.25, number(read, "read_in_week_ratio"), 0.0001);
  }

  @Test
  void 미판정은_제외하고_오십_건_표본과_부적합_사유를_구분한다() throws IOException {
    UUID sample = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples(id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'metrics-test', now(), now(), 51)
        """,
        sample);
    for (int i = 0; i < 51; i++) {
      jdbc.update(
          """
          INSERT INTO feedback_review_items(id, sample_id, sentences, prompt_version, validator_version,
              verdict, reason, judged_at)
          VALUES (?, ?, '["잘 달렸어요."]', 'feedback-v1', 'validator-v1', ?, ?,
              CASE WHEN ? THEN NULL ELSE now() END)
          """,
          UUID.randomUUID(),
          sample,
          i == 50 ? null : i < 2 ? "UNSUITABLE" : "SUITABLE",
          i == 0 ? "FACT_MISMATCH" : i == 1 ? "TONE" : null,
          i == 50);
    }
    try {
      Map<String, Object> quality = metrics().get(2);
      assertEquals(50L, quality.get("reviewed_count"));
      assertEquals(0.04, number(quality, "unsuitable_ratio"), 0.0001);
      assertEquals(0.02, number(quality, "sc004_unsuitable_ratio"), 0.0001);
      assertEquals(true, quality.get("sample_sufficient"));
    } finally {
      // 계정 식별자가 없는 운영 표본은 users 정리 대상이 아니다.
      jdbc.update("DELETE FROM feedback_review_samples WHERE id = ?", sample);
    }
  }

  private void weeklyReport(
      UUID userId,
      String weekStart,
      String generatedAt,
      @Nullable String notifiedAt,
      @Nullable String readAt) {
    jdbc.update(
        """
        INSERT INTO weekly_reports(user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, aggregated_at, first_generated_at, notify_state, notified_at, read_at,
            revision, change_seq, updated_at)
        VALUES (?, CAST(? AS date), 'Asia/Seoul', '{}', '[]', '{}', 'FAILED',
            CAST(? AS timestamptz), CAST(? AS timestamptz),
            CASE WHEN CAST(? AS text) IS NULL THEN 'SKIPPED_OFF' ELSE 'SENT' END, CAST(? AS timestamptz),
            CAST(? AS timestamptz), 0,
            (SELECT coalesce(max(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?), now())
        """,
        userId,
        weekStart,
        generatedAt,
        generatedAt,
        notifiedAt,
        notifiedAt,
        readAt,
        userId);
  }

  private List<Map<String, Object>> metrics() throws IOException {
    String sql =
        new ClassPathResource("feedback/metrics.sql").getContentAsString(StandardCharsets.UTF_8);
    return Arrays.stream(sql.split(";"))
        .filter(statement -> !statement.isBlank())
        .map(jdbc::queryForMap)
        .toList();
  }

  private static double number(Map<String, Object> row, String key) {
    return ((Number) row.get(key)).doubleValue();
  }
}
