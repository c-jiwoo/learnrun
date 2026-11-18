package com.learnrun.feedback.weekly;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V42 018 AI 러닝 리포트(data-model 1~6절). V41 DB에서 올려도 기존 010 결과가 그대로 보이고, 새 표의 제약과 삭제 cascade를 지킨다.
 */
class AiReportMigrationTest {
  private static final String WEEK = "DATE '2026-10-19'";

  @Test
  void V41에서_올리면_기존_결과는_문장형으로_남고_설정은_기본값이다() {
    DataSource dataSource = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(dataSource, "41").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    UUID owner = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    insertResult(jdbc, run, owner, "GENERATED", "'[\"오늘 잘 달렸어요.\"]'");
    UUID sample = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'hash', now() - interval '7 days', now(), 1)
        """,
        sample);
    UUID item = insertReviewItem(jdbc, sample);

    var result = EmbeddedPostgresSupport.flyway(dataSource).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("42")));
    assertEquals(
        "SENTENCES_V1",
        jdbc.queryForObject(
            "SELECT format_version FROM feedback_results WHERE run_id = ?", String.class, run));
    assertEquals(
        "[\"오늘 잘 달렸어요.\"]",
        jdbc.queryForObject(
            "SELECT sentences::text FROM feedback_results WHERE run_id = ?", String.class, run));
    assertEquals(
        Boolean.TRUE,
        jdbc.queryForObject(
            "SELECT sections IS NULL FROM feedback_results WHERE run_id = ?", Boolean.class, run));
    assertEquals(
        Boolean.TRUE,
        jdbc.queryForObject(
            "SELECT weekly_generation_enabled FROM feedback_settings", Boolean.class));
    assertEquals(
        "RUN_REPORT",
        jdbc.queryForObject(
            "SELECT kind FROM feedback_review_items WHERE id = ?", String.class, item));
    assertEquals(
        Boolean.TRUE,
        jdbc.queryForObject(
            "SELECT weekly_report_notification_receive FROM user_profiles WHERE user_id = ?",
            Boolean.class,
            owner));
  }

  @Test
  void 세_칸_결과는_문장이_없고_GENERATED일_때만_칸이_있다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    String sections = "'{\"good\": \"a\", \"shortfall\": \"b\", \"next\": \"c\"}'";

    UUID run = insertRun(jdbc, owner);
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, format_version, sections, revision,
            updated_at, change_seq)
        VALUES (?, ?, 'GENERATED', 'SECTIONS_V1', %s, 0, now(), 1)
        """
            .formatted(sections),
        run,
        owner);
    // 감추면 칸을 비운다. 비운 행은 그대로 받는다.
    jdbc.update(
        "UPDATE feedback_results SET status = 'HIDDEN', hidden_at = now(), sections = NULL WHERE run_id = ?",
        run);

    // SECTIONS_V1에 문장이 있으면 실패
    assertThrows(
        DataAccessException.class,
        () ->
            insertSectionsResult(
                jdbc, owner, "GENERATED", "SECTIONS_V1", "'[\"문장\"]'", sections, null));
    // 문장형에 칸이 있으면 실패
    assertThrows(
        DataAccessException.class,
        () ->
            insertSectionsResult(jdbc, owner, "GENERATED", "SENTENCES_V1", "'[]'", sections, null));
    // GENERATED가 아니면 칸이 있으면 실패
    assertThrows(
        DataAccessException.class,
        () ->
            insertSectionsResult(jdbc, owner, "HIDDEN", "SECTIONS_V1", "'[]'", sections, "now()"));
    // 키가 모자라거나 객체가 아니면 실패
    assertThrows(
        DataAccessException.class,
        () ->
            insertSectionsResult(
                jdbc,
                owner,
                "GENERATED",
                "SECTIONS_V1",
                "'[]'",
                "'{\"good\": \"a\", \"next\": \"c\"}'",
                null));
    assertThrows(
        DataAccessException.class,
        () -> insertSectionsResult(jdbc, owner, "GENERATED", "SECTIONS_V1", "'[]'", "'[]'", null));
    // 목록 밖 형식 버전
    assertThrows(
        DataAccessException.class,
        () -> insertSectionsResult(jdbc, owner, "GENERATED", "SECTIONS_V2", "'[]'", "NULL", null));
  }

  @Test
  void 주간_리포트는_사용자_주당_하나이고_상태_제약을_지킨다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);

    insertWeeklyReport(jdbc, owner, WEEK, "GENERATED", "'{\"summary\": [\"요약\"]}'", 1);

    // (user, week) 중복
    assertThrows(
        DataAccessException.class,
        () -> insertWeeklyReport(jdbc, owner, WEEK, "PENDING", "NULL", 2));
    // 월요일이 아닌 주 시작
    assertThrows(
        DataAccessException.class,
        () -> insertWeeklyReport(jdbc, owner, "DATE '2026-10-20'", "PENDING", "NULL", 2));
    // GENERATED인데 AI 글 없음, GENERATED가 아닌데 AI 글 있음
    assertThrows(
        DataAccessException.class,
        () -> insertWeeklyReport(jdbc, owner, "DATE '2026-10-12'", "GENERATED", "NULL", 2));
    assertThrows(
        DataAccessException.class,
        () ->
            insertWeeklyReport(
                jdbc, owner, "DATE '2026-10-12'", "REJECTED", "'{\"summary\": []}'", 2));
    // 목록 밖 AI 상태
    assertThrows(
        DataAccessException.class,
        () -> insertWeeklyReport(jdbc, owner, "DATE '2026-10-12'", "DONE", "NULL", 2));
    // 계정 안 change_seq 중복
    assertThrows(
        DataAccessException.class,
        () -> insertWeeklyReport(jdbc, owner, "DATE '2026-10-12'", "PENDING", "NULL", 1));
    // 감춤·알림·다시 만들기 횟수
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE weekly_reports SET ai_status = 'HIDDEN', ai_sections = NULL WHERE user_id = ?",
                owner));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE weekly_reports SET notify_state = 'SENT' WHERE user_id = ?", owner));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE weekly_reports SET regenerated_count = 2 WHERE user_id = ?", owner));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE weekly_reports SET picks = '[{}, {}, {}]'::jsonb WHERE user_id = ?",
                owner));
    jdbc.update(
        """
        UPDATE weekly_reports SET ai_status = 'HIDDEN', ai_sections = NULL, hidden_at = now(),
            notify_state = 'SENT', notified_at = now(), regenerated_count = 1
        WHERE user_id = ?
        """,
        owner);

    // 요청: 생성 회차 중복, 시도 수 범위, 최종 상태의 완료 시각
    insertWeeklyRequest(jdbc, owner, 0, "PENDING", null);
    assertThrows(
        DataAccessException.class, () -> insertWeeklyRequest(jdbc, owner, 0, "PENDING", null));
    assertThrows(
        DataAccessException.class, () -> insertWeeklyRequest(jdbc, owner, 1, "GENERATED", null));
    assertThrows(
        DataAccessException.class, () -> insertWeeklyRequest(jdbc, owner, 1, "HIDDEN", "now()"));
    assertThrows(
        DataAccessException.class, () -> insertWeeklyRequest(jdbc, owner, 2, "PENDING", null));
    insertWeeklyRequest(jdbc, owner, 1, "GENERATED", "now()");
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update("UPDATE weekly_report_requests SET attempts = 4 WHERE user_id = ?", owner));
    // 리포트 없는 주의 요청
    UUID other = insertUser(jdbc);
    assertThrows(
        DataAccessException.class, () -> insertWeeklyRequest(jdbc, other, 0, "PENDING", null));
  }

  @Test
  void 주간_요청을_지우면_묶인_주간_표본_항목도_지워진다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    insertWeeklyReport(jdbc, owner, WEEK, "PENDING", "NULL", 1);
    UUID request = insertWeeklyRequest(jdbc, owner, 0, "PENDING", null);
    UUID sample = insertSample(jdbc);
    UUID item = insertWeeklyReviewItem(jdbc, sample);
    UUID unlinked = insertWeeklyReviewItem(jdbc, sample);
    jdbc.update(
        "INSERT INTO weekly_report_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);

    jdbc.update("DELETE FROM weekly_report_requests WHERE id = ?", request);

    assertEquals(
        List.of(unlinked), jdbc.queryForList("SELECT id FROM feedback_review_items", UUID.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM weekly_report_review_links", Integer.class));
  }

  @Test
  void 표본은_종류에_맞는_복사본만_갖고_숫자_불일치_사유를_받는다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID sample = insertSample(jdbc);
    UUID item = insertWeeklyReviewItem(jdbc, sample);

    jdbc.update(
        "UPDATE feedback_review_items SET verdict = 'UNSUITABLE', reason = 'NUMBER_MISMATCH',"
            + " judged_at = now() WHERE id = ?",
        item);
    jdbc.update(
        """
        INSERT INTO feedback_review_history (id, review_item_id, actor_subject_hash, judged_at, verdict,
            reason, hide_requested)
        VALUES (?, ?, repeat('a', 64), now(), 'UNSUITABLE', 'NUMBER_MISMATCH', false)
        """,
        UUID.randomUUID(),
        item);

    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE feedback_review_items SET sections = '{\"good\": \"a\"}'::jsonb WHERE id = ?",
                item));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE feedback_review_items SET kind = 'MONTHLY_REPORT' WHERE id = ?", item));
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE feedback_review_items SET reason = 'LENGTH' WHERE id = ?", item));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                """
                INSERT INTO feedback_settings_history (id, generation_enabled, changed_at, changed_by, target)
                VALUES (?, false, now(), 'op', 'MONTHLY_REPORT')
                """,
                UUID.randomUUID()));
    jdbc.update(
        """
        INSERT INTO feedback_settings_history (id, generation_enabled, changed_at, changed_by, target)
        VALUES (?, false, now(), 'op', 'WEEKLY_REPORT')
        """,
        UUID.randomUUID());
  }

  @Test
  void 계정을_지우면_주간_리포트_요청_표본이_지워지고_다른_계정은_그대로다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID other = insertUser(jdbc);
    insertWeeklyReport(jdbc, owner, WEEK, "PENDING", "NULL", 1);
    insertWeeklyReport(jdbc, other, WEEK, "PENDING", "NULL", 1);
    UUID request = insertWeeklyRequest(jdbc, owner, 0, "PENDING", null);
    insertWeeklyRequest(jdbc, other, 0, "PENDING", null);
    UUID sample = insertSample(jdbc);
    UUID item = insertWeeklyReviewItem(jdbc, sample);
    jdbc.update(
        "INSERT INTO weekly_report_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);

    jdbc.update("DELETE FROM users WHERE id = ?", owner);

    assertEquals(
        List.of(other), jdbc.queryForList("SELECT user_id FROM weekly_reports", UUID.class));
    assertEquals(
        List.of(other),
        jdbc.queryForList("SELECT user_id FROM weekly_report_requests", UUID.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM feedback_review_items", Integer.class));
    assertEquals(
        1, jdbc.queryForObject("SELECT count(*) FROM feedback_review_samples", Integer.class));
  }

  private static void insertResult(
      JdbcTemplate jdbc, UUID run, UUID owner, String status, String sentences) {
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, sentences, revision, updated_at, change_seq)
        VALUES (?, ?, ?, %s, 0, now(), 1)
        """
            .formatted(sentences),
        run,
        owner,
        status);
  }

  private static void insertSectionsResult(
      JdbcTemplate jdbc,
      UUID owner,
      String status,
      String formatVersion,
      String sentences,
      String sections,
      String hiddenAt) {
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, format_version, sentences, sections,
            hidden_at, revision, updated_at, change_seq)
        VALUES (?, ?, ?, ?, %s, %s, %s, 0, now(), 99)
        """
            .formatted(sentences, sections, hiddenAt == null ? "NULL" : hiddenAt),
        insertRun(jdbc, owner),
        owner,
        status,
        formatVersion);
  }

  private static void insertWeeklyReport(
      JdbcTemplate jdbc,
      UUID owner,
      String weekStart,
      String aiStatus,
      String aiSections,
      long changeSeq) {
    jdbc.update(
        """
        INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, ai_sections, aggregated_at, first_generated_at, notify_state, revision,
            change_seq, updated_at)
        VALUES (?, %s, 'Asia/Seoul', '{"runCount": 1}', '[]', ARRAY[]::uuid[], ?, %s, now(), now(),
            'WAITING', 0, ?, now())
        """
            .formatted(weekStart, aiSections),
        owner,
        aiStatus,
        changeSeq);
  }

  private static UUID insertWeeklyRequest(
      JdbcTemplate jdbc, UUID owner, int generation, String status, String completedAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO weekly_report_requests (id, user_id, week_start, generation, status, prompt_version,
            input_items_version, validator_version, coach_rules_version, created_at, completed_at,
            deadline_at, provider_name)
        VALUES (?, ?, %s, ?, ?, 'weekly-v1', 'weekly-input-items-v1', 'weekly-validator-v1', 'coach-v1',
            now(), %s, now() + interval '30 minutes', 'fake')
        """
            .formatted(WEEK, completedAt == null ? "NULL" : completedAt),
        id,
        owner,
        generation,
        status);
    return id;
  }

  private static UUID insertSample(JdbcTemplate jdbc) {
    UUID sample = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'hash', now() - interval '7 days', now(), 1)
        """,
        sample);
    return sample;
  }

  private static UUID insertReviewItem(JdbcTemplate jdbc, UUID sample) {
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, sentences, input_summary, prompt_version, validator_version)
        VALUES (?, ?, '["오늘 잘 달렸어요."]', '{}', 'feedback-v1', 'validator-v1')
        """,
        item,
        sample);
    return item;
  }

  private static UUID insertWeeklyReviewItem(JdbcTemplate jdbc, UUID sample) {
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, kind, sentences, weekly_sections, input_summary,
            prompt_version, validator_version)
        VALUES (?, ?, 'WEEKLY_REPORT', '[]', '{"summary": ["요약"]}', '{}', 'weekly-v1', 'weekly-validator-v1')
        """,
        item,
        sample);
    return item;
  }

  private static UUID insertUser(JdbcTemplate jdbc) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "ai-report-" + id);
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, revision, updated_at)
        VALUES (?, 0, now())
        """,
        id);
    return id;
  }

  private static UUID insertRun(JdbcTemplate jdbc, UUID owner) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())
        """,
        run,
        owner);
    return run;
  }
}
