package com.learnrun.engagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V27 012 표가 PostgreSQL 16에 적용되고 data-model 제약을 지키는지 본다. */
class EngagementMigrationTest {
  private JdbcTemplate jdbc;
  private UUID userId;

  @BeforeEach
  void setUp() {
    DataSource ds = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(ds).migrate();
    jdbc = new JdbcTemplate(ds);
    userId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at,"
            + " age_verified_on, account_hint) VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), current_date,"
            + " '0123456789abcdef')",
        userId,
        "sub-" + userId);
  }

  @Test
  @DisplayName("012 표가 만들어지고 push_devices는 없다")
  void createsTables() {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
            String.class);
    assertTrue(
        tables.containsAll(
            List.of(
                "xp_awards",
                "streak_weeks",
                "streak_best",
                "notification_settings",
                "reminder_logs")),
        tables.toString());
    // push_devices는 012가 아니라 014 V34가 만든다(014 tasks.md 다른 spec 연동). 012 migration(V27)까지 올린 DB에는
    // 없다.
    DataSource upTo012 = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upTo012, "27").migrate();
    List<String> upTo012Tables =
        new JdbcTemplate(upTo012)
            .queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
                String.class);
    assertTrue(!upTo012Tables.contains("push_devices"), upTo012Tables.toString());
  }

  @Test
  @DisplayName("xp_awards는 계정·run당 한 행이고 run FK가 없다")
  void xpAwardUniquePerRun() {
    UUID runId = UUID.randomUUID();
    insertXp(UUID.randomUUID(), runId);
    assertThrows(DataAccessException.class, () -> insertXp(UUID.randomUUID(), runId));
  }

  @Test
  @DisplayName("끝난 주는 success가 있어야 하고 OPEN 주는 null을 허용한다")
  void streakWeekSuccessCheck() {
    jdbc.update(
        "INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, success, state, zone_id,"
            + " closes_at, updated_at) VALUES (?, DATE '2026-10-19', 3, 1, NULL, 'OPEN', 'Asia/Seoul', now(), now())",
        userId);
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, success, state,"
                    + " zone_id, closes_at, updated_at) VALUES (?, DATE '2026-10-12', 3, 1, NULL, 'EVALUATED',"
                    + " 'Asia/Seoul', now(), now())",
                userId));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, success, state,"
                    + " zone_id, closes_at, updated_at) VALUES (?, DATE '2026-10-14', 3, 1, NULL, 'OPEN',"
                    + " 'Asia/Seoul', now(), now())",
                userId));
  }

  @Test
  @DisplayName("켜진 알림 설정은 알림 기기가 있어야 한다")
  void enabledSettingsNeedDevice() {
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "INSERT INTO notification_settings (user_id, enabled, updated_at) VALUES (?, true, now())",
                userId));
  }

  @Test
  @DisplayName("계정을 지우면 012 행도 지워진다")
  void cascadesWithUser() {
    insertXp(UUID.randomUUID(), UUID.randomUUID());
    jdbc.update(
        "INSERT INTO notification_settings (user_id, enabled, updated_at) VALUES (?, false, now())",
        userId);
    jdbc.update("DELETE FROM users WHERE id = ?", userId);
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM xp_awards", Integer.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM notification_settings", Integer.class));
  }

  private void insertXp(UUID id, UUID runId) {
    jdbc.update(
        "INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version,"
            + " earned_at, updated_at) VALUES (?, ?, ?, 'MAINTENANCE',"
            + " '[{\"reason\":\"MAINTENANCE_COMPLETE\",\"amount\":10}]'::jsonb, 10, DATE '2026-10-19', '1.0.0',"
            + " now(), now())",
        id,
        userId,
        runId);
  }
}
