package com.learnrun.feedback.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.gms.GmsFeedbackProvider;
import com.learnrun.feedback.input.InputItemsConfig;
import com.learnrun.feedback.input.InputItemsFile;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.support.TestObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class FeedbackProviderConfigTest {
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(
              TestConfig.class, InputItemsConfig.class, FeedbackProviderConfig.class);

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
  void 현재_입력_항목이_동의_문구에_모두_반영됐으면_gms_값이_있을_때_gms를_쓴다() {
    runner
        .withPropertyValues(
            "learnrun.feedback.provider=gms",
            "learnrun.feedback.gms.base-url=https://gms.example",
            "learnrun.feedback.gms.model=model",
            "learnrun.feedback.gms.api-key=key")
        .run(
            context ->
                assertInstanceOf(
                    GmsFeedbackProvider.class, context.getBean(FeedbackProvider.class)));
  }

  @Test
  void 동의_문구_반영을_기다리는_항목이_있으면_gms_값이_있어도_gms를_고르지_않는다() {
    FeedbackProperties gms =
        properties(
            "learnrun.feedback.provider=gms",
            "learnrun.feedback.gms.base-url=https://gms.example",
            "learnrun.feedback.gms.model=model",
            "learnrun.feedback.gms.api-key=key");
    InputItemsFile pending =
        new InputItemsFile(
            "input-items-v1",
            "1.0.0",
            List.of("runKind", "intervalPassed"),
            List.of("intervalPassed"));
    InputItemsFile clean =
        new InputItemsFile(
            "input-items-v1", "1.1.0", List.of("runKind", "intervalPassed"), List.of());

    assertEquals(
        FeedbackProviderConfig.Choice.FAKE_PENDING_CONSENT_ITEMS,
        FeedbackProviderConfig.choose(gms, pending));
    assertEquals(FeedbackProviderConfig.Choice.GMS, FeedbackProviderConfig.choose(gms, clean));
    assertInstanceOf(
        GmsFeedbackProvider.class,
        new FeedbackProviderConfig().feedbackProvider(gms, clean, TestObjectMapper.instance));
    assertEquals(
        FeedbackProviderConfig.Choice.FAKE_GMS_NOT_CONFIGURED,
        FeedbackProviderConfig.choose(properties("learnrun.feedback.provider=gms"), clean));
  }

  @Test
  void 지금_입력_항목_파일은_001_동의_문구_1_1_0에_맞춰_반영_대기_항목이_없다() {
    InputItemsFile items = InputItemsFile.load(TestObjectMapper.instance);
    assertFalse(items.hasPendingConsentItems());
    assertEquals("1.1.0", items.consentTextVersion());
  }

  @Test
  void 설정_bean의_fake는_기본으로_prompt를_남기지_않는다() {
    runner.run(
        context -> {
          FakeFeedbackProvider provider =
              (FakeFeedbackProvider) context.getBean(FeedbackProvider.class);
          provider.generate(request());
          assertEquals(List.of(), provider.received());
        });
    runner
        .withPropertyValues("learnrun.feedback.fake.record-prompts=true")
        .run(
            context -> {
              FakeFeedbackProvider provider =
                  (FakeFeedbackProvider) context.getBean(FeedbackProvider.class);
              provider.generate(request());
              assertEquals(1, provider.received().size());
            });
  }

  @Test
  void 주간_provider는_fake면_러닝_리포트와_같은_fake를_쓴다() {
    runner.run(
        context ->
            assertSame(
                context.getBean("feedbackProvider"), context.getBean("weeklyReportProvider")));
  }

  @Test
  void 주간_provider는_gms면_limiter를_나눈_별도_gms_인스턴스다() {
    runner
        .withPropertyValues(
            "learnrun.feedback.provider=gms",
            "learnrun.feedback.gms.base-url=https://gms.example",
            "learnrun.feedback.gms.model=model",
            "learnrun.feedback.gms.api-key=key")
        .run(
            context -> {
              Object weekly = context.getBean("weeklyReportProvider");
              assertInstanceOf(GmsFeedbackProvider.class, weekly);
              assertNotSame(context.getBean("feedbackProvider"), weekly);
              assertInstanceOf(GmsFeedbackProvider.class, context.getBean(FeedbackProvider.class));
            });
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
                                  "feedback-v1", "지시", "입력", ResponseFormat.JSON_SENTENCES, 1000),
                              Duration.ofSeconds(1)));
              assertEquals(
                  ProviderOutcome.FailureKind.HTTP_5XX,
                  assertInstanceOf(ProviderOutcome.Failure.class, outcome).kind());
            });
  }

  private static ProviderRequest request() {
    return new ProviderRequest(
        UUID.randomUUID(),
        1,
        new RenderedPrompt("feedback-v1", "지시", "입력", ResponseFormat.JSON_SENTENCES, 1000),
        Duration.ofSeconds(1));
  }

  private static FeedbackProperties properties(String... values) {
    Map<String, String> map = new java.util.LinkedHashMap<>();
    for (String value : values) {
      String[] pair = value.split("=", 2);
      map.put(pair[0], pair[1]);
    }
    return new Binder(new MapConfigurationPropertySource(map))
        .bindOrCreate("learnrun.feedback", FeedbackProperties.class);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties({FeedbackProperties.class, WeeklyReportProperties.class})
  static class TestConfig {
    @Bean
    ObjectMapper objectMapper() {
      return TestObjectMapper.instance;
    }
  }
}
