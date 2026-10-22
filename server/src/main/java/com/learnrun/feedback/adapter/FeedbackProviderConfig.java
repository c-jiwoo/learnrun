package com.learnrun.feedback.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.port.FeedbackProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 설정 {@code learnrun.feedback.provider}(010 소유)로 {@link FeedbackProvider} 구현을 고른다(research R10,
 * contracts/feedback-provider.md). 기본은 fake다. gms는 endpoint·모델·credential이 모두 채워졌을 때만 켤 수 있고, 아니면
 * 기동 때 경고하고 fake를 쓴다.
 *
 * <p>GMS adapter(T067)가 들어오기 전에는 gms 값이 모두 채워져도 fake를 쓴다. 외부 전송은 확인 항목(보관·학습·국외 처리)이 끝난 뒤에만 켠다.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class FeedbackProviderConfig {
  static final String FAKE = "fake";
  static final String GMS = "gms";

  @Bean
  FeedbackProvider feedbackProvider(FeedbackProperties properties, ObjectMapper objectMapper) {
    String selected = properties.provider();
    if (!FAKE.equals(selected) && !GMS.equals(selected)) {
      throw new IllegalStateException("learnrun.feedback.provider는 fake 또는 gms여야 한다: " + selected);
    }
    if (GMS.equals(selected)) {
      if (!properties.gms().configured()) {
        log.warn(
            "learnrun.feedback.provider=gms이지만 learnrun.feedback.gms.base-url·model·api-key가 비어 있어 fake provider를"
                + " 쓴다");
      } else {
        log.warn(
            "GMS adapter는 아직 없다(tasks T067). learnrun.feedback.provider=gms여도 fake provider를 쓴다");
      }
    }
    return fake(properties, objectMapper);
  }

  private static FakeFeedbackProvider fake(
      FeedbackProperties properties, ObjectMapper objectMapper) {
    FakeFeedbackProvider provider = new FakeFeedbackProvider(objectMapper);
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
}
