package com.learnrun.feedback.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.gms.GmsFeedbackProvider;
import com.learnrun.feedback.input.InputItemsFile;
import com.learnrun.feedback.port.FeedbackProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 설정 {@code learnrun.feedback.provider}(010 소유)로 {@link FeedbackProvider} 구현을 고른다(research R4·R10,
 * contracts/feedback-provider.md). 기본은 fake다. gms는 아래를 모두 지나야 켜진다. 하나라도 걸리면 기동 때 경고하고 fake를 쓴다.
 *
 * <ol>
 *   <li>endpoint·모델·credential이 모두 채워졌다.
 *   <li>입력 항목 파일에 001 동의 문구 반영을 기다리는 항목({@code pendingConsentUpdate})이 없다(spec FR-008). 문구에 없는 항목이
 *       든 입력을 외부로 보내지 않는다.
 * </ol>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class FeedbackProviderConfig {
  @Bean
  FeedbackProvider feedbackProvider(
      FeedbackProperties properties, InputItemsFile items, ObjectMapper objectMapper) {
    Choice choice = choose(properties, items);
    if (choice == Choice.GMS) return new GmsFeedbackProvider(properties.gms(), objectMapper);
    if (choice != Choice.FAKE) {
      log.warn("learnrun.feedback.provider=gms이지만 fake provider를 쓴다: {}", choice.reason);
    }
    return fake(properties, objectMapper);
  }

  /** provider 선택. 외부 전송을 막는 조건을 먼저 본다. */
  static Choice choose(FeedbackProperties properties, InputItemsFile items) {
    if (properties.provider() == FeedbackProperties.Provider.FAKE) {
      return Choice.FAKE;
    }
    if (!properties.gms().configured()) {
      return Choice.FAKE_GMS_NOT_CONFIGURED;
    }
    if (items.hasPendingConsentItems()) {
      return Choice.FAKE_PENDING_CONSENT_ITEMS;
    }
    return Choice.GMS;
  }

  private static FakeFeedbackProvider fake(
      FeedbackProperties properties, ObjectMapper objectMapper) {
    FakeFeedbackProvider provider =
        new FakeFeedbackProvider(
            objectMapper, FakeFeedbackProvider.Sleeper.REAL, properties.fake().recordPrompts());
    String script = properties.fake().script();
    if (!script.isBlank()) {
      try {
        provider.enqueueFrom(Path.of(script));
      } catch (IOException e) {
        throw new UncheckedIOException("fake script를 읽지 못했다: " + script, e);
      }
      log.info("fake feedback script를 읽었다: {}", script);
    }
    return provider;
  }

  /** 고른 provider와 GMS를 못 쓴 이유. */
  enum Choice {
    FAKE("설정이 fake다"),
    FAKE_GMS_NOT_CONFIGURED("learnrun.feedback.gms.base-url·model·api-key가 비어 있다"),
    FAKE_PENDING_CONSENT_ITEMS(
        "input-items의 pendingConsentUpdate 항목이 001 AI_FEEDBACK 동의 문구에 아직 없다(spec FR-008)"),
    GMS("GMS 설정과 동의 항목 검사를 통과했다");

    final String reason;

    Choice(String reason) {
      this.reason = reason;
    }
  }
}
