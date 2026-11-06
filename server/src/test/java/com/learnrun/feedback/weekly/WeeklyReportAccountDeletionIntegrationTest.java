package com.learnrun.feedback.weekly;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T079: 탈퇴(001 FR-004)한 계정의 삭제 기한이 지나 계정 행을 지우면 주간 리포트·요청이 cascade로, 그 요청에서 뽑은 품질 점검 표본 항목과 대응표가 요청
 * 삭제 trigger로 함께 지워진다(018 FR-035, research R13). 다른 계정의 리포트와 표본은 남는다.
 */
class WeeklyReportAccountDeletionIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired AccountPurgeJob purgeJob;
  @Autowired Clock clock;

  @AfterEach
  void cleanSamples() {
    // 표본은 계정 식별자가 없어 users 삭제로 지워지지 않는다.
    jdbc.update("DELETE FROM feedback_review_samples");
  }

  @Test
  void 삭제_기한이_지난_계정의_주간_리포트_요청_표본을_모두_지우고_다른_계정은_남긴다() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID sample = sample();
    UUID item = weeklyReport(account, sample);
    UUID otherItem = weeklyReport(other, sample);
    Instant now = clock.instant();
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = ?, purge_at = ? WHERE id = ?",
        now.minus(Duration.ofDays(31)).atOffset(ZoneOffset.UTC),
        now.minus(Duration.ofDays(1)).atOffset(ZoneOffset.UTC),
        account.userId());

    purgeJob.purgeDue();

    assertEquals(0, count("weekly_reports", account));
    assertEquals(0, count("weekly_report_requests", account));
    assertEquals(0, items(item));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM weekly_report_review_links WHERE review_item_id = ?",
            Integer.class,
            item));

    assertEquals(1, count("weekly_reports", other));
    assertEquals(1, count("weekly_report_requests", other));
    assertEquals(1, items(otherItem));
  }

  private UUID sample() {
    UUID sample = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'reviewer', now() - interval '1 day', now(), 2)""",
        sample);
    return sample;
  }

  // 주간 리포트 한 행과 그 요청, 그 요청에서 뽑은 표본 항목 하나.
  private UUID weeklyReport(TestAccount account, UUID sample) {
    jdbc.update(
        """
        INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, aggregated_at, first_generated_at, notify_state, revision, change_seq, updated_at)
        VALUES (?, DATE '2026-10-19', 'Asia/Seoul', '{}'::jsonb, '[]'::jsonb, ARRAY[]::uuid[],
            'NO_CONSENT', now(), now(), 'WAITING', 0, 1, now())""",
        account.userId());
    UUID request = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO weekly_report_requests (id, user_id, week_start, generation, status, prompt_version,
            input_items_version, validator_version, coach_rules_version, created_at, completed_at,
            deadline_at, provider_name)
        VALUES (?, ?, DATE '2026-10-19', 0, 'NO_CONSENT', 'p1', 'i1', 'v1', 'c1', now(), now(), now(), 'fake')""",
        request,
        account.userId());
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, kind, sentences, prompt_version, validator_version)
        VALUES (?, ?, 'WEEKLY_REPORT', '[]'::jsonb, 'p1', 'v1')""",
        item,
        sample);
    jdbc.update(
        "INSERT INTO weekly_report_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);
    return item;
  }

  private int count(String table, TestAccount account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, account.userId());
  }

  private int items(UUID item) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_review_items WHERE id = ?", Integer.class, item);
  }
}
