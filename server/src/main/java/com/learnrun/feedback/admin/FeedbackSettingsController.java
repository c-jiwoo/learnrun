package com.learnrun.feedback.admin;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.feedback.application.FeedbackSettingsRepository;
import com.learnrun.feedback.application.FeedbackSettingsService;
import com.learnrun.feedback.application.InputItemsVersionGuard;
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

/** 운영 설정만 노출한다. 변경과 append-only 이력은 기존 서비스의 같은 트랜잭션에서 처리한다. */
@RestController
@RequestMapping("/api/v1/admin/feedback/settings")
@RequiredArgsConstructor
public class FeedbackSettingsController {
  private final FeedbackSettingsRepository repository;
  private final FeedbackSettingsService settings;
  private final OperatorIdentity operators;
  private final InputItemsVersionGuard versionGuard;

  @GetMapping
  @Transactional(readOnly = true)
  public SettingsView get() {
    return current();
  }

  @PutMapping
  @Transactional
  public SettingsView put(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody SettingsPut input) {
    if (input.generationEnabled() == null
        || (input.reason() != null
            && input.reason().codePointCount(0, input.reason().length()) > 200)) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "운영 설정 값을 확인해 주세요.");
    }
    String actor = operators.hash(user);
    if (input.generationEnabled() && versionGuard.blocks()) {
      throw new ApiException(
          HttpStatus.CONFLICT, InputItemsVersionGuard.REASON, "입력 항목과 동의 문구 버전을 먼저 맞춰 주세요.");
    }
    if (input.generationEnabled()) settings.enable(input.reason(), actor);
    else settings.disable(input.reason(), actor);
    return current();
  }

  private SettingsView current() {
    var row = repository.current();
    return new SettingsView(row.isGenerationEnabled(), row.getChangedAt(), row.getReason());
  }

  public record SettingsPut(@Nullable Boolean generationEnabled, @Nullable String reason) {}

  public record SettingsView(
      boolean generationEnabled, Instant changedAt, @Nullable String reason) {}
}
