package com.learnrun.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class FeedbackPropertiesTest {
  @Test
  void 값이_없으면_research_초안_값을_쓴다() {
    FeedbackProperties properties = bind(Map.of());

    assertEquals(FeedbackProperties.Provider.FAKE, properties.provider());
    assertEquals(Duration.ofSeconds(15), properties.displayDeadline());
    assertEquals(2, properties.maxAttempts());
    assertEquals(Duration.ofSeconds(60), properties.worker().lease());
    assertEquals(Duration.ofDays(90), properties.retention().period());
    assertEquals("0 0 * * * *", properties.retention().cron());
    assertEquals(Duration.ofSeconds(20), properties.gms().timeout());
    assertEquals(
        "https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses", properties.gms().baseUrl());
    assertFalse(properties.gms().configured());
    assertEquals("", properties.gms().reasoningEffort());
    assertEquals(90, properties.report().maxSectionLength());
  }

  @Test
  void gms는_endpoint_모델_키가_모두_있어야_켤_수_있고_키는_문자열에_나오지_않는다() {
    FeedbackProperties partial =
        bind(
            Map.of(
                "learnrun.feedback.gms.base-url",
                "https://gms.example",
                "learnrun.feedback.gms.model",
                "m"));
    FeedbackProperties full =
        bind(
            Map.of(
                "learnrun.feedback.gms.base-url", "https://gms.example",
                "learnrun.feedback.gms.model", "m",
                "learnrun.feedback.gms.api-key", "secret-key"));

    assertFalse(partial.gms().configured());
    assertTrue(full.gms().configured());
    assertFalse(full.toString().contains("secret-key"));
  }

  @Test
  void provider는_대소문자와_관계없이_fake_gms만_받는다() {
    assertEquals(
        FeedbackProperties.Provider.GMS,
        bind(Map.of("learnrun.feedback.provider", "gms")).provider());
    assertEquals(
        FeedbackProperties.Provider.GMS,
        bind(Map.of("learnrun.feedback.provider", "GMS")).provider());
    assertThrows(BindException.class, () -> bind(Map.of("learnrun.feedback.provider", "openai")));
  }

  @Test
  void 범위를_벗어난_시간_횟수는_바인딩에서_거절한다() {
    for (Map<String, String> invalid :
        new Map[] {
          Map.of("learnrun.feedback.display-deadline", "0s"),
          Map.of("learnrun.feedback.max-attempts", "0"),
          Map.of("learnrun.feedback.max-attempts", "3"),
          Map.of("learnrun.feedback.worker.lease", "-1s"),
          Map.of("learnrun.feedback.worker.concurrency", "0"),
          Map.of("learnrun.feedback.retention.period", "0d"),
          Map.of("learnrun.feedback.retention.cron", " "),
          Map.of("learnrun.feedback.gms.timeout", "0s"),
          Map.of("learnrun.feedback.gms.requests-per-second", "0"),
          Map.of("learnrun.feedback.report.max-section-length", "0"),
        }) {
      assertThrows(BindException.class, () -> bind(invalid), invalid.toString());
    }
  }

  private static FeedbackProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("learnrun.feedback", FeedbackProperties.class);
  }
}
