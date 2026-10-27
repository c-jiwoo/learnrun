package com.learnrun.feedback.application;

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
  public static final String REASON = InputItemsVersionPolicy.REASON;
  private final InputItemsVersionPolicy versions;
  private final FeedbackSettingsService settings;

  public boolean blocks() {
    return versions.blocks();
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    if (blocks()) {
      settings.disable(REASON, "system");
      log.warn("입력 항목과 현재 AI_FEEDBACK 동의 문구 버전이 달라 피드백 생성을 멈춘다");
    }
  }
}
