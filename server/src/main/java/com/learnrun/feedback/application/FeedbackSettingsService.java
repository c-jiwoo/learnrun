package com.learnrun.feedback.application;

import com.learnrun.shared.error.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 러닝 리포트 생성 일시 중지 설정(FR-017, data-model 5절). 바꿀 때마다 append-only 이력을 {@code target=RUN_REPORT}로 남긴다.
 * 주간 리포트는 {@code WeeklyGenerationSettings}가 따로 다룬다(018 FR-027).
 */
@Service
@RequiredArgsConstructor
public class FeedbackSettingsService {
  private final FeedbackSettingsRepository settings;
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final InputItemsVersionPolicy versions;

  @Transactional(readOnly = true)
  public boolean generationEnabled() {
    return settings.current().isGenerationEnabled();
  }

  /** 생성을 멈춘다. 이미 같은 사유로 멈춰 있으면 바꾸지 않는다. */
  @Transactional
  public void disable(@Nullable String reason, String changedBy) {
    change(settings.lockCurrent(), false, reason, changedBy);
  }

  /** 설정 행을 잠근 뒤 재개 조건을 확인한다. 외부 호출 직전의 재검사는 worker가 맡는다. */
  @Transactional
  public void enable(@Nullable String reason, String changedBy) {
    FeedbackSettingsEntity current = settings.lockCurrent();
    if (versions.blocks()) {
      throw new ApiException(
          HttpStatus.CONFLICT, InputItemsVersionPolicy.REASON, "입력 항목과 동의 문구 버전을 먼저 맞춰 주세요.");
    }
    change(current, true, reason, changedBy);
  }

  private void change(
      FeedbackSettingsEntity current, boolean enabled, @Nullable String reason, String changedBy) {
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
        INSERT INTO feedback_settings_history (id, generation_enabled, changed_at, changed_by, reason, target)
        VALUES (?, ?, ?, ?, ?, 'RUN_REPORT')""",
        UUID.randomUUID(),
        enabled,
        now.atOffset(ZoneOffset.UTC),
        changedBy,
        reason);
  }
}
