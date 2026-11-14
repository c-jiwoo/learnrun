package com.learnrun.admin;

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

/** V33 어드민 표(016 data-model 1·2절). 감사 로그 CHECK 세 개와 유저 삭제 뒤 보존을 확인한다. */
class AdminMigrationEmbeddedPostgresTest {

  @Test
  void 새_DB와_V32_DB_모두에_적용되고_index가_있다() {
    DataSource fresh = EmbeddedPostgresSupport.newDatabase();
    var result = EmbeddedPostgresSupport.flyway(fresh).migrate();
    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("33")));
    assertTables(new JdbcTemplate(fresh));

    DataSource upgrade = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upgrade, "32").migrate();
    var upgraded = EmbeddedPostgresSupport.flyway(upgrade).migrate();
    assertTrue(upgraded.migrations.stream().anyMatch(it -> it.version.equals("33")));
    assertTables(new JdbcTemplate(upgrade));
  }

  @Test
  void 조치에는_사유가_있어야_한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID target = UUID.randomUUID();

    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "REVOKE_SESSIONS", target, null, "SUCCEEDED", null));
    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "REQUEST_DELETION", target, null, "SUCCEEDED", null));
    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "REQUEST_DELETION", target, "가".repeat(201), "SUCCEEDED", null));
    insertAudit(jdbc, "REVOKE_SESSIONS", target, "기기 분실", "SUCCEEDED", null);
    insertAudit(jdbc, "VIEW_USER", target, null, "SUCCEEDED", null);
  }

  @Test
  void 푸시_조작도_감사_종류이고_사유가_있어야_한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID target = UUID.randomUUID();

    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "SEND_WEEKLY_REPORT", target, null, "SUCCEEDED", null));
    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "SEND_TEST_PUSH", target, null, "SUCCEEDED", null));
    insertAudit(jdbc, "SEND_WEEKLY_REPORT", target, "QA 확인", "SUCCEEDED", null);
    insertAudit(jdbc, "SEND_TEST_PUSH", target, "QA 확인", "SUCCEEDED", null);
  }

  @Test
  void 검색에는_대상이_없고_실패에는_오류_code가_있다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());

    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "SEARCH", UUID.randomUUID(), null, "SUCCEEDED", null));
    assertThrows(
        DataAccessException.class,
        () -> insertAudit(jdbc, "VIEW_USER", UUID.randomUUID(), null, "FAILED", null));
    insertAudit(jdbc, "SEARCH", null, null, "SUCCEEDED", null);
    insertAudit(jdbc, "VIEW_USER", UUID.randomUUID(), null, "FAILED", "USER_NOT_FOUND");
  }

  @Test
  void 유저가_지워져도_감사_행은_남는다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID user = insertUser(jdbc);
    insertAudit(jdbc, "VIEW_USER", user, null, "SUCCEEDED", null);

    jdbc.update("DELETE FROM users WHERE id = ?", user);

    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_audit_log WHERE target_user_id = ?", Integer.class, user));
  }

  @Test
  void 운영자_세션은_만료가_생성보다_뒤다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());

    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "INSERT INTO operator_sessions (id, subject_hash, created_at, expires_at) VALUES (?, 'h', now(), now())",
                UUID.randomUUID()));
  }

  private static void assertTables(JdbcTemplate jdbc) {
    List<String> indexes =
        jdbc.queryForList(
            "SELECT indexname FROM pg_indexes WHERE tablename IN ('operator_sessions', 'admin_audit_log')",
            String.class);
    assertTrue(
        indexes.containsAll(
            List.of(
                "operator_sessions_subject_hash_idx",
                "admin_audit_log_occurred_at_idx",
                "admin_audit_log_target_idx",
                "admin_audit_log_operator_idx")),
        indexes.toString());
  }

  private static void insertAudit(
      JdbcTemplate jdbc,
      String kind,
      UUID target,
      String reason,
      String outcome,
      String failureCode) {
    jdbc.update(
        """
        INSERT INTO admin_audit_log (id, occurred_at, operator_subject_hash, kind, target_user_id,
            reason, outcome, failure_code)
        VALUES (?, now(), 'operator-hash', ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID(),
        kind,
        target,
        reason,
        outcome,
        failureCode);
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
        "admin-" + id);
    return id;
  }
}
