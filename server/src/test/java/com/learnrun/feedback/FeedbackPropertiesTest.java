package com.learnrun.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class FeedbackPropertiesTest {
  @Test
  void 값이_없으면_research_초안_값을_쓴다() {
    FeedbackProperties properties = bind(Map.of());

    assertEquals("fake", properties.provider());
    assertEquals(Duration.ofSeconds(8), properties.displayDeadline());
    assertEquals(2, properties.maxAttempts());
    assertEquals(Duration.ofSeconds(60), properties.worker().lease());
    assertEquals(Duration.ofDays(90), properties.retention().period());
    assertEquals("0 0 * * * *", properties.retention().cron());
    assertEquals(Duration.ofSeconds(20), properties.gms().timeout());
    assertFalse(properties.gms().configured());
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

  private static FeedbackProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("learnrun.feedback", FeedbackProperties.class);
  }
}
