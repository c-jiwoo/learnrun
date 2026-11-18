package com.learnrun.feedback;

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

/** V24 feedback 표(010 data-model). 새 DB와 V23에서 올리는 DB 모두에 적용되고, 핵심 제약과 계정 삭제 cascade를 지킨다. */
class FeedbackMigrationEmbeddedPostgresTest {
  private static final List<String> TABLES =
      List.of(
          "feedback_reactions",
          "feedback_requests",
          "feedback_results",
          "feedback_review_history",
          "feedback_review_items",
          "feedback_review_links",
          "feedback_review_samples",
          "feedback_settings",
          "feedback_settings_history");

  @Test
  void 새_DB와_V23_DB_모두에_적용되고_운영_설정_한_행을_만든다() {
    DataSource fresh = EmbeddedPostgresSupport.newDatabase();
    var result = EmbeddedPostgresSupport.flyway(fresh).migrate();
    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("24")));
    assertFeedbackTables(new JdbcTemplate(fresh));

    DataSource upgrade = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upgrade, "23").migrate();
    var upgraded = EmbeddedPostgresSupport.flyway(upgrade).migrate();

    assertTrue(upgraded.migrations.stream().anyMatch(it -> it.version.equals("24")));
    JdbcTemplate jdbc = new JdbcTemplate(upgrade);
    assertFeedbackTables(jdbc);
    assertEquals(
        Boolean.TRUE,
        jdbc.queryForObject("SELECT generation_enabled FROM feedback_settings", Boolean.class));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "INSERT INTO feedback_settings (generation_enabled, changed_at, changed_by)"
                    + " VALUES (false, now(), 'op')"));
  }

  @Test
  void run당_요청은_하나이고_다른_계정_run이나_틀린_상태는_거절한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID other = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);

    insertRequest(jdbc, run, owner, "PENDING", null);

    assertThrows(DataAccessException.class, () -> insertRequest(jdbc, run, owner, "PENDING", null));
    assertThrows(
        DataAccessException.class,
        () -> insertRequest(jdbc, insertRun(jdbc, owner), other, "PENDING", null));
    assertThrows(
        DataAccessException.class,
        () -> insertRequest(jdbc, insertRun(jdbc, owner), owner, "HIDDEN", null));
    // 최종 상태는 completed_at이 있어야 한다.
    assertThrows(
        DataAccessException.class,
        () -> insertRequest(jdbc, insertRun(jdbc, owner), owner, "GENERATED", null));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE feedback_requests SET purged_at = now(), purge_reason = 'OTHER' WHERE run_id = ?",
                run));
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE feedback_requests SET attempts = 3 WHERE run_id = ?", run));
  }

  @Test
  void 계정을_지우면_피드백_행이_모두_지워지고_다른_계정은_그대로다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID other = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID otherRun = insertRun(jdbc, other);
    UUID request = insertRequest(jdbc, run, owner, "GENERATED", "now()");
    insertRequest(jdbc, otherRun, other, "GENERATED", "now()");
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, sentences, display_on_result,
            revision, updated_at, change_seq)
        VALUES (?, ?, 'GENERATED', '["오늘 잘 달렸어요."]', true, 0, now(), 1)
        """,
        run,
        owner);
    jdbc.update(
        "INSERT INTO feedback_reactions (run_id, user_id, result_opened_at, revision, updated_at)"
            + " VALUES (?, ?, now(), 0, now())",
        run,
        owner);
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'hash', now() - interval '7 days', now(), 1)
        """,
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, sentences, input_summary, prompt_version, validator_version)
        VALUES (?, ?, '["오늘 잘 달렸어요."]', '{}', 'feedback-v1', 'validator-v1')
        """,
        item,
        sample);
    jdbc.update(
        "INSERT INTO feedback_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);

    jdbc.update("DELETE FROM users WHERE id = ?", owner);

    assertEquals(
        List.of(other), jdbc.queryForList("SELECT user_id FROM feedback_requests", UUID.class));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM feedback_results", Integer.class));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM feedback_reactions", Integer.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM feedback_review_links", Integer.class));
    // 계정 식별자가 없는 표본 항목도 요청과 함께 지워진다(입력 요약 사본이 남지 않는다).
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM feedback_review_items", Integer.class));
    assertEquals(
        1, jdbc.queryForObject("SELECT count(*) FROM feedback_review_samples", Integer.class));
  }

  @Test
  void 링크만_지우는_보관_정리에서는_표본_항목과_판정이_남는다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID request = insertRequest(jdbc, insertRun(jdbc, owner), owner, "GENERATED", "now()");
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'hash', now() - interval '7 days', now(), 1)
        """,
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, sentences, input_summary, prompt_version,
            validator_version, verdict, reason, judged_at)
        VALUES (?, ?, '["오늘 잘 달렸어요."]', '{}', 'feedback-v1', 'validator-v1', 'UNSUITABLE', 'TONE', now())
        """,
        item,
        sample);
    jdbc.update(
        "INSERT INTO feedback_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);

    jdbc.update("DELETE FROM feedback_review_links WHERE request_id = ?", request);
    jdbc.update("UPDATE feedback_review_items SET input_summary = NULL WHERE id = ?", item);

    assertEquals(
        "UNSUITABLE",
        jdbc.queryForObject(
            "SELECT verdict FROM feedback_review_items WHERE id = ?", String.class, item));
    // 표본 묶음을 지우면 항목도 함께 지워지고 오류가 없다.
    jdbc.update("DELETE FROM feedback_review_samples WHERE id = ?", sample);
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM feedback_review_items", Integer.class));
  }

  private static void assertFeedbackTables(JdbcTemplate jdbc) {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables"
                + " WHERE table_schema = 'public' AND table_name LIKE 'feedback%' ORDER BY table_name",
            String.class);
    assertEquals(TABLES, tables);
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM feedback_settings", Integer.class));
  }

  private static UUID insertRequest(
      JdbcTemplate jdbc, UUID run, UUID user, String status, String completedAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_requests (id, run_id, user_id, status, prompt_version, input_items_version,
            validator_version, coach_rules_version, attempts, created_at, completed_at, provider_name)
        VALUES (?, ?, ?, ?, 'feedback-v1', 'input-items-v1', 'validator-v1', 'coach-v1', 0, now(), %s, 'fake')
        """
            .formatted(completedAt == null ? "NULL" : completedAt),
        id,
        run,
        user,
        status);
    return id;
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
        "feedback-" + id);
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
