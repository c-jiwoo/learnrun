package com.learnrun.feedback.application;

import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.InputItemsFile;
import com.learnrun.feedback.port.FeedbackProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 001 {@code AI_FEEDBACK} 동의 문구에 아직 없는 입력 항목({@code pendingConsentUpdate})이 있으면 그 항목이 든 입력을 외부로 보내지
 * 않는다(spec FR-008, research R4). provider 선택({@code FeedbackProviderConfig.choose})과 별개로 두 번 더 막는다.
 * 기동 때 gms 설정이면 생성을 멈추고, worker는 외부 호출 직전에 다시 확인한다. fake provider는 외부로 보내지 않으므로 막지 않는다.
 */
@Slf4j
@Component
public class InputItemsPendingConsentGuard {
  public static final String REASON = "INPUT_ITEMS_PENDING_CONSENT";
  private static final String FAKE = "fake";

  private final FeedbackProperties properties;
  private final InputItemsFile items;
  private final FeedbackSettingsService settings;

  public InputItemsPendingConsentGuard(
      FeedbackProperties properties, InputItemsFile items, FeedbackSettingsService settings) {
    this.properties = properties;
    this.items = items;
    this.settings = settings;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    if (properties.provider() == FeedbackProperties.Provider.GMS
        && items.hasPendingConsentItems()) {
      log.warn("동의 문구 반영을 기다리는 입력 항목 {}이 있어 피드백 생성을 멈춘다", items.pendingConsentKeys());
      settings.disable(REASON, "system");
    }
  }

  /** 이 provider로 지금 입력을 보내면 안 되는지. */
  public boolean blocks(FeedbackProvider provider) {
    return !FAKE.equals(provider.name()) && items.hasPendingConsentItems();
  }
}
