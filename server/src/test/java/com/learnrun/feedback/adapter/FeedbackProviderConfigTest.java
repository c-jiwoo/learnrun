package com.learnrun.feedback.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.support.TestObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class FeedbackProviderConfigTest {
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(TestConfig.class, FeedbackProviderConfig.class);

  @Test
  void 기본은_fake다() {
    runner.run(context -> assertEquals("fake", context.getBean(FeedbackProvider.class).name()));
  }

  @Test
  void gms_값이_비어_있으면_fake를_쓴다() {
    runner
        .withPropertyValues("learnrun.feedback.provider=gms")
        .run(
            context ->
                assertInstanceOf(
                    FakeFeedbackProvider.class, context.getBean(FeedbackProvider.class)));
  }

  @Test
  void gms_adapter가_들어오기_전에는_gms_값이_있어도_외부로_보내지_않는다() {
    runner
        .withPropertyValues(
            "learnrun.feedback.provider=gms",
            "learnrun.feedback.gms.base-url=https://gms.example",
            "learnrun.feedback.gms.model=model",
            "learnrun.feedback.gms.api-key=key")
        .run(
            context ->
                assertInstanceOf(
                    FakeFeedbackProvider.class, context.getBean(FeedbackProvider.class)));
  }

  @Test
  void 모르는_provider면_기동하지_않는다() {
    runner
        .withPropertyValues("learnrun.feedback.provider=openai")
        .run(context -> assertNotNull(context.getStartupFailure()));
  }

  @Test
  void fake_script_파일을_읽어_첫_응답으로_쓴다(@TempDir Path dir) throws Exception {
    Path script = dir.resolve("script.yaml");
    Files.writeString(script, "- {type: ERROR, kind: HTTP_5XX}\n");

    runner
        .withPropertyValues("learnrun.feedback.fake.script=" + script)
        .run(
            context -> {
              ProviderOutcome outcome =
                  context
                      .getBean(FeedbackProvider.class)
                      .generate(
                          new ProviderRequest(
                              UUID.randomUUID(),
                              1,
                              new RenderedPrompt(
                                  "feedback-v1", "지시", "입력", ResponseFormat.JSON_SENTENCES),
                              Duration.ofSeconds(1)));
              assertEquals(
                  ProviderOutcome.FailureKind.HTTP_5XX,
                  assertInstanceOf(ProviderOutcome.Failure.class, outcome).kind());
            });
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(FeedbackProperties.class)
  static class TestConfig {
    @Bean
    ObjectMapper objectMapper() {
      return TestObjectMapper.instance;
    }
  }
}
