package com.learnrun.engagement.notification;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기기의 알림 발송 기록 append(012 research R14, T059). PK(userId, deviceId, localDate, firedAt)가 같으면 무시하고,
 * SENT면 notification_settings.lastSentOn을 늦은 날짜로만 올린다. 새 알림 기기가 그날 이미 보냈는지 판단할 때 쓴다(research R9).
 */
@Service
public class ReminderLogService {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public ReminderLogService(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  public record LogInput(
      UUID deviceId,
      LocalDate localDate,
      Instant scheduledFor,
      Instant firedAt,
      @Nullable Instant postedAt,
      String outcome,
      @Nullable String runKindShown,
      boolean lookbackIncluded,
      boolean exact) {}

  public record Result(int accepted, @Nullable LocalDate lastSentOn) {}

  @Transactional
  public Result append(UUID userId, List<LogInput> logs) {
    Instant now = clock.instant();
    int accepted = 0;
    LocalDate latestSent = null;
    for (LogInput log : logs) {
      accepted +=
          jdbc.update(
              """
              INSERT INTO reminder_logs (user_id, device_id, local_date, fired_at, scheduled_for, posted_at, outcome,
                                         run_kind_shown, lookback_included, exact, received_at)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
              ON CONFLICT (user_id, device_id, local_date, fired_at) DO NOTHING""",
              userId,
              log.deviceId(),
              log.localDate(),
              java.sql.Timestamp.from(log.firedAt()),
              java.sql.Timestamp.from(log.scheduledFor()),
              log.postedAt() == null ? null : java.sql.Timestamp.from(log.postedAt()),
              log.outcome(),
              log.runKindShown(),
              log.lookbackIncluded(),
              log.exact(),
              java.sql.Timestamp.from(now));
      if ("SENT".equals(log.outcome())
          && (latestSent == null || log.localDate().isAfter(latestSent))) {
        latestSent = log.localDate();
      }
    }
    if (latestSent != null) {
      // 설정 행이 없으면(한 번도 저장하지 않았는데 다른 기기 기록이 먼저 온 경우) 꺼진 행을 만들어 날짜만 둔다.
      jdbc.update(
          """
          INSERT INTO notification_settings (user_id, enabled, last_sent_on, updated_at)
          VALUES (?, false, ?, ?)
          ON CONFLICT (user_id) DO UPDATE
            SET last_sent_on = GREATEST(coalesce(notification_settings.last_sent_on, EXCLUDED.last_sent_on),
                                        EXCLUDED.last_sent_on)""",
          userId,
          latestSent,
          java.sql.Timestamp.from(now));
    }
    List<LocalDate> stored =
        jdbc.queryForList(
            "SELECT last_sent_on FROM notification_settings WHERE user_id = ?",
            LocalDate.class,
            userId);
    return new Result(accepted, stored.isEmpty() ? null : stored.get(0));
  }
}
