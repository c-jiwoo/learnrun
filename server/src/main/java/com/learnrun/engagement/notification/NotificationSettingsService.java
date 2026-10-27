package com.learnrun.engagement.notification;

import com.learnrun.shared.error.BusinessRuleException;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 012 알림 설정(research R12, T065). 시간·요일은 001 {@code user_profiles}, 켜짐·알림 기기는 {@code
 * notification_settings}에 한 트랜잭션으로 쓴다. 저장한 기기가 알림 기기다(FR-026). 충돌은 서버 수신 순서 last-write다. 다른 기기에 따로
 * 신호를 보내지 않는다. profile revision은 올리지 않는다. 앱 001 profile 동기화가 오래된 revision으로 409를 받지 않게 하고, 다른 기기는 이
 * API를 다시 읽어 맞춘다.
 */
@Service
public class NotificationSettingsService {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public NotificationSettingsService(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  public record Settings(
      boolean enabled,
      @Nullable LocalTime notificationTime,
      List<Integer> notificationDays,
      @Nullable UUID notificationDeviceId,
      @Nullable LocalDate lastSentOn,
      long revision,
      Instant updatedAt) {}

  public Settings get(UUID userId) {
    Map<String, Object> profile =
        jdbc.queryForMap(
            "SELECT notification_time, notification_days FROM user_profiles WHERE user_id = ?",
            userId);
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT enabled, notification_device_id, last_sent_on, revision, updated_at"
                + " FROM notification_settings WHERE user_id = ?",
            userId);
    LocalTime time = toTime(profile.get("notification_time"));
    List<Integer> days = toDays(profile.get("notification_days"));
    if (rows.isEmpty()) {
      return new Settings(false, time, days, null, null, 0, clock.instant());
    }
    Map<String, Object> row = rows.get(0);
    return new Settings(
        Boolean.TRUE.equals(row.get("enabled")),
        time,
        days,
        (UUID) row.get("notification_device_id"),
        row.get("last_sent_on") == null
            ? null
            : ((java.sql.Date) row.get("last_sent_on")).toLocalDate(),
        ((Number) row.get("revision")).longValue(),
        ((Timestamp) row.get("updated_at")).toInstant());
  }

  @Transactional
  public Settings save(
      UUID userId,
      boolean enabled,
      @Nullable LocalTime time,
      List<Integer> days,
      @Nullable UUID deviceId) {
    List<Integer> sorted = days.stream().distinct().sorted().toList();
    if (sorted.stream().anyMatch(d -> d < 1 || d > 7)) {
      throw new BusinessRuleException("DAYS_INVALID", "요일은 1(월)부터 7(일)까지예요.");
    }
    if (enabled && time == null) throw new BusinessRuleException("TIME_REQUIRED", "알림 시간을 골라 주세요.");
    if (enabled && sorted.isEmpty()) {
      throw new BusinessRuleException("DAYS_REQUIRED", "켜려면 요일을 하루 이상 골라 주세요.");
    }
    if (enabled && deviceId == null)
      throw new BusinessRuleException("DEVICE_REQUIRED", "알림 기기가 없어요.");
    // 001 profile 규칙: 요일이 없으면 시간도 두지 않는다.
    LocalTime storedTime = sorted.isEmpty() ? null : time;
    Instant now = clock.instant();
    jdbc.update(
        "UPDATE user_profiles SET notification_time = ?, notification_days = CAST(? AS smallint[]) WHERE user_id = ?",
        storedTime,
        "{" + String.join(",", sorted.stream().map(String::valueOf).toList()) + "}",
        userId);
    jdbc.update(
        """
        INSERT INTO notification_settings (user_id, enabled, notification_device_id, revision, updated_at)
        VALUES (?, ?, ?, 1, ?)
        ON CONFLICT (user_id) DO UPDATE
          SET enabled = EXCLUDED.enabled,
              notification_device_id = EXCLUDED.notification_device_id,
              revision = notification_settings.revision + 1,
              updated_at = EXCLUDED.updated_at""",
        userId,
        enabled,
        deviceId,
        Timestamp.from(now));
    return get(userId);
  }

  @Nullable
  private static LocalTime toTime(@Nullable Object value) {
    if (value == null) return null;
    if (value instanceof java.sql.Time t) return t.toLocalTime();
    return LocalTime.parse(value.toString());
  }

  private static List<Integer> toDays(@Nullable Object value) {
    if (value == null) return List.of();
    try {
      Object[] raw = (Object[]) ((Array) value).getArray();
      return Arrays.stream(raw).map(it -> ((Number) it).intValue()).sorted().toList();
    } catch (java.sql.SQLException e) {
      throw new IllegalStateException(e);
    }
  }
}
