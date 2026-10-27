package com.learnrun.engagement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.engagement.notification.NotificationSettingsService;
import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T072: 계정 삭제는 001 purge가 users 행을 지울 때 012 표 5개가 FK cascade로 함께 지워진다. 012가 따로 지우는 handler는 두지 않는다.
 */
class EngagementAccountPurgeIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final List<String> TABLES =
      List.of("xp_awards", "streak_weeks", "streak_best", "notification_settings", "reminder_logs");

  @Autowired private AccountPurgeJob purgeJob;
  @Autowired private NotificationSettingsService settings;

  @Test
  @DisplayName("삭제 기한이 지나 users 행이 지워지면 012 표도 비고 다른 계정 행은 남는다")
  void purgeCascadesEngagementTables() {
    TestAccount deleted = createAccount();
    TestAccount kept = createAccount();
    fill(deleted);
    fill(kept);
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now() - interval '31 days',"
            + " purge_at = now() - interval '1 day' WHERE id = ?",
        deleted.userId());

    assertEquals(1, purgeJob.purgeDue());

    for (String table : TABLES) {
      assertEquals(0, count(table, deleted.userId()), table);
      assertEquals(1, count(table, kept.userId()), table);
    }
  }

  private void fill(TestAccount account) {
    UUID userId = account.userId();
    jdbc.update(
        "INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version,"
            + " earned_at, updated_at) VALUES (?, ?, ?, 'MAINTENANCE', CAST(? AS jsonb), 30, DATE '2026-10-19',"
            + " 'test', now(), now())",
        UUID.randomUUID(),
        userId,
        UUID.randomUUID(),
        "[{\"reason\":\"MAINTENANCE_COMPLETED\",\"amount\":30}]");
    jdbc.update(
        "INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, success, state,"
            + " zone_id, closes_at, updated_at) VALUES (?, DATE '2026-10-19', 3, 3, true, 'EVALUATED',"
            + " 'Asia/Seoul', now(), now())",
        userId);
    jdbc.update(
        "INSERT INTO streak_best (user_id, best_streak, updated_at) VALUES (?, 1, now())", userId);
    UUID device = UUID.randomUUID();
    settings.save(userId, true, LocalTime.of(7, 0), List.of(1, 3, 5), device);
    jdbc.update(
        "INSERT INTO reminder_logs (user_id, device_id, local_date, fired_at, scheduled_for, posted_at, outcome,"
            + " run_kind_shown, lookback_included, exact, received_at) VALUES (?, ?, DATE '2026-10-19', now(),"
            + " now(), now(), 'SENT', 'MAINTENANCE', false, true, now())",
        userId,
        device);
  }

  private int count(String table, UUID userId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, userId);
  }
}
