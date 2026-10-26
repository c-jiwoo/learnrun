package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.InputItemsFile;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * T073: 동의 문구 반영을 기다리는 입력 항목이 있으면 외부 provider로 보내지 않는다(spec FR-008, research R4). 기동 때 gms 설정이면 생성을
 * 멈추고, worker는 호출 직전 실제 provider가 외부(fake가 아님)이면 막는다.
 */
class InputItemsPendingConsentGuardTest {
  private static final InputItemsFile PENDING =
      new InputItemsFile(
          "input-items-v1",
          "1.0.0",
          List.of("runKind", "intervalPassed"),
          List.of("intervalPassed"));
  private static final InputItemsFile CLEAN =
      new InputItemsFile(
          "input-items-v1", "1.1.0", List.of("runKind", "intervalPassed"), List.of());

  private final FeedbackSettingsService settings = mock(FeedbackSettingsService.class);

  @Test
  void gms_설정에_대기_항목이_있으면_기동_때_생성을_멈춘다() {
    guard("gms", PENDING).onApplicationReady();

    verify(settings).disable(InputItemsPendingConsentGuard.REASON, "system");
  }

  @Test
  void fake이거나_대기_항목이_없으면_기동_때_멈추지_않는다() {
    guard("fake", PENDING).onApplicationReady();
    guard("gms", CLEAN).onApplicationReady();

    verify(settings, never()).disable(anyString(), anyString());
  }

  @Test
  void 외부_provider에_대기_항목이_있으면_호출을_막고_fake면_막지_않는다() {
    assertTrue(guard("gms", PENDING).blocks(provider("gms")));
    assertFalse(guard("gms", PENDING).blocks(provider("fake")));
    assertFalse(guard("gms", CLEAN).blocks(provider("gms")));
  }

  private InputItemsPendingConsentGuard guard(String providerSetting, InputItemsFile items) {
    FeedbackProperties properties =
        new Binder(
                new MapConfigurationPropertySource(
                    Map.of("learnrun.feedback.provider", providerSetting)))
            .bindOrCreate("learnrun.feedback", FeedbackProperties.class);
    return new InputItemsPendingConsentGuard(properties, items, settings);
  }

  private static FeedbackProvider provider(String name) {
    return new FeedbackProvider() {
      @Override
      public String name() {
        return name;
      }

      @Override
      public ProviderOutcome generate(ProviderRequest request) {
        throw new AssertionError("호출하면 안 된다");
      }
    };
  }
}
