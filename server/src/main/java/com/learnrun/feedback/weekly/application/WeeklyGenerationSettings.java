package com.learnrun.feedback.weekly.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주간 리포트 생성 일시 중지(FR-027, data-model 6절). 러닝 리포트의 {@code generation_enabled}와 따로 {@code
 * feedback_settings.weekly_generation_enabled}를 쓰고, 바꿀 때마다 이력 표에 {@code target=WEEKLY_REPORT} 줄을
 * 남긴다. 운영자 API는 US6이 더한다.
 */
@Service
@RequiredArgsConstructor
public class WeeklyGenerationSettings {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Transactional(readOnly = true)
  public boolean enabled() {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT weekly_generation_enabled FROM feedback_settings WHERE singleton",
            Boolean.class));
  }

  /** 주간 생성을 멈춘다. 이미 멈춰 있으면 바꾸지 않는다. */
  @Transactional
  public void disable(@Nullable String reason, String changedBy) {
    change(false, reason, changedBy);
  }

  /** 주간 생성을 다시 켠다. 멈춘 동안의 주를 소급해 만들지 않는다(FR-027). */
  @Transactional
  public void enable(@Nullable String reason, String changedBy) {
    change(true, reason, changedBy);
  }

  private void change(boolean enabled, @Nullable String reason, String changedBy) {
    Boolean current =
        jdbc.queryForObject(
            "SELECT weekly_generation_enabled FROM feedback_settings WHERE singleton FOR UPDATE",
            Boolean.class);
    if (Objects.equals(current, enabled)) {
      return;
    }
    Instant now = clock.instant();
    jdbc.update(
        "UPDATE feedback_settings SET weekly_generation_enabled = ? WHERE singleton", enabled);
    jdbc.update(
        """
        INSERT INTO feedback_settings_history (id, generation_enabled, changed_at, changed_by, reason, target)
        VALUES (?, ?, ?, ?, ?, 'WEEKLY_REPORT')""",
        UUID.randomUUID(),
        enabled,
        now.atOffset(ZoneOffset.UTC),
        changedBy,
        reason);
  }
}
