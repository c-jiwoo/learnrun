package com.learnrun.feedback.application;

import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.input.InputItemsFile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 입력 항목과 현재 동의 문구 버전이 맞지 않으면 생성 중지 상태로 기동한다(T059, FR-008). */
@Slf4j
@Component
@RequiredArgsConstructor
public class InputItemsVersionGuard {
  public static final String REASON = "INPUT_ITEMS_VERSION_MISMATCH";
  private final InputItemsFile items;
  private final ConsentDocumentService documents;
  private final FeedbackSettingsService settings;

  public boolean blocks() {
    ConsentDocument current = documents.currentVersion(ConsentKind.AI_FEEDBACK);
    return current == null || !items.consentTextVersion().equals(current.textVersion());
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    if (blocks()) {
      settings.disable(REASON, "system");
      log.warn("입력 항목과 현재 AI_FEEDBACK 동의 문구 버전이 달라 피드백 생성을 멈춘다");
    }
  }
}
