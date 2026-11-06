package com.learnrun.feedback.admin;

import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.feedback.application.FeedbackSettingsRepository;
import com.learnrun.feedback.application.FeedbackSettingsService;
import com.learnrun.feedback.weekly.application.WeeklyConsentGate;
import com.learnrun.feedback.weekly.application.WeeklyGenerationSettings;
import com.learnrun.shared.error.ApiException;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 운영 설정만 노출한다. 변경과 append-only 이력은 기존 서비스의 같은 트랜잭션에서 처리한다. 러닝 리포트({@code generationEnabled})와 주간
 * 리포트({@code weeklyGenerationEnabled})는 따로 멈추고, 바꾼 대상마다 이력 한 줄을 남긴다(018 FR-027).
 */
@RestController
@RequestMapping("/api/v1/admin/feedback/settings")
@RequiredArgsConstructor
public class FeedbackSettingsController {
  private final FeedbackSettingsRepository repository;
  private final FeedbackSettingsService settings;
  private final WeeklyGenerationSettings weeklySettings;
  private final WeeklyConsentGate weeklyConsent;

  @GetMapping
  @Transactional(readOnly = true)
  public SettingsView get() {
    return current();
  }

  @PutMapping
  @Transactional
  public SettingsView put(
      @AuthenticationPrincipal AuthenticatedOperator operator, @RequestBody SettingsPut input) {
    if ((input.generationEnabled() == null && input.weeklyGenerationEnabled() == null)
        || (input.reason() != null
            && input.reason().codePointCount(0, input.reason().length()) > 200)) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "운영 설정 값을 확인해 주세요.");
    }
    String actor = operator.subjectHash();
    if (input.generationEnabled() != null) {
      if (input.generationEnabled()) settings.enable(input.reason(), actor);
      else settings.disable(input.reason(), actor);
    }
    if (input.weeklyGenerationEnabled() != null) {
      if (input.weeklyGenerationEnabled()) {
        // 러닝 리포트 재개와 같은 조건이다. 입력 항목과 동의 문구가 어긋나면 켜지 않는다(FR-023).
        if (weeklyConsent.itemsVersionBlocks()) {
          throw new ApiException(
              HttpStatus.CONFLICT,
              WeeklyConsentGate.ITEMS_VERSION_REASON,
              "주간 입력 항목과 동의 문구 버전을 먼저 맞춰 주세요.");
        }
        weeklySettings.enable(input.reason(), actor);
      } else {
        weeklySettings.disable(input.reason(), actor);
      }
    }
    return current();
  }

  private SettingsView current() {
    var row = repository.current();
    return new SettingsView(
        row.isGenerationEnabled(), weeklySettings.enabled(), row.getChangedAt(), row.getReason());
  }

  /** 둘 중 하나 이상을 보낸다. 보내지 않은 대상은 바꾸지 않는다. */
  public record SettingsPut(
      @Nullable Boolean generationEnabled,
      @Nullable Boolean weeklyGenerationEnabled,
      @Nullable String reason) {}

  /**
   * @param changedAt 러닝 리포트 설정을 마지막으로 바꾼 시각. 주간 설정 변경 시각은 이력 표({@code target=WEEKLY_REPORT})에 있다
   */
  public record SettingsView(
      boolean generationEnabled,
      boolean weeklyGenerationEnabled,
      Instant changedAt,
      @Nullable String reason) {}
}
