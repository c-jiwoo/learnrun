package com.learnrun.feedback.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 생성 일시 중지 설정(FR-017, data-model 5절). 바꿀 때마다 append-only 이력을 남긴다. */
@Service
@RequiredArgsConstructor
public class FeedbackSettingsService {
  private final FeedbackSettingsRepository settings;
  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Transactional(readOnly = true)
  public boolean generationEnabled() {
    return settings.current().isGenerationEnabled();
  }

  /** 생성을 멈춘다. 이미 같은 사유로 멈춰 있으면 바꾸지 않는다. */
  @Transactional
  public void disable(@Nullable String reason, String changedBy) {
    change(false, reason, changedBy);
  }

  @Transactional
  public void enable(@Nullable String reason, String changedBy) {
    change(true, reason, changedBy);
  }

  private void change(boolean enabled, @Nullable String reason, String changedBy) {
    FeedbackSettingsEntity current = settings.lockCurrent();
    if (current.isGenerationEnabled() == enabled
        && java.util.Objects.equals(current.getReason(), reason)) {
      return;
    }
    Instant now = clock.instant();
    current.setGenerationEnabled(enabled);
    current.setReason(reason);
    current.setChangedBy(changedBy);
    current.setChangedAt(now);
    // 잠근 엔티티는 영속 상태이므로 변경 감지로 저장한다. singleton 키로 새 엔티티 판정을 하지 않는다.
    jdbc.update(
        """
        INSERT INTO feedback_settings_history (id, generation_enabled, changed_at, changed_by, reason)
        VALUES (?, ?, ?, ?, ?)""",
        UUID.randomUUID(),
        enabled,
        now.atOffset(ZoneOffset.UTC),
        changedBy,
        reason);
  }
}
