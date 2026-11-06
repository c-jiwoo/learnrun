package com.learnrun.feedback.weekly;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnrun.support.MutableClock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Bug S15P31E104-485: {@code learnrun.feedback.weekly.clock-override}가 주간 리포트 시계에만, local·test
 * 프로필에서만 걸린다.
 */
class WeeklyClockConfigTest {
  private static final Instant REAL_NOW = Instant.parse("2026-11-06T03:00:00Z");
  private static final String OVERRIDE =
      "learnrun.feedback.weekly.clock-override=2026-11-09T03:05:00+09:00";
  private static final Instant OVERRIDE_AT =
      OffsetDateTime.parse("2026-11-09T03:05:00+09:00").toInstant();

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(Base.class, WeeklyClockConfig.class);

  @Test
  void local_프로필에서_설정이_있으면_주간_시계는_그_시각에서_시작해_실제_시간만큼_흐른다() {
    runner
        .withPropertyValues(OVERRIDE)
        .withInitializer(context -> context.getEnvironment().setActiveProfiles("local"))
        .run(
            context -> {
              MutableClock base = context.getBean(MutableClock.class);
              Clock weekly = context.getBean(WeeklyClockConfig.WEEKLY_CLOCK, Clock.class);
              assertThat(weekly.instant()).isEqualTo(OVERRIDE_AT);

              base.advance(Duration.ofSeconds(10));
              assertThat(weekly.instant()).isEqualTo(OVERRIDE_AT.plusSeconds(10));

              // 다른 기능이 타입으로 받는 시계는 그대로다.
              assertThat(context.getBean(Consumer.class).clock()).isSameAs(base);
              assertThat(context.getBean(Consumer.class).clock().instant())
                  .isEqualTo(REAL_NOW.plusSeconds(10));
              assertThat(context.getBean(WeeklyConsumer.class).clock()).isSameAs(weekly);
            });
  }

  @Test
  void test_프로필에서도_적용된다() {
    runner
        .withPropertyValues(OVERRIDE)
        .withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
        .run(
            context ->
                assertThat(context.getBean(WeeklyClockConfig.WEEKLY_CLOCK, Clock.class).instant())
                    .isEqualTo(OVERRIDE_AT));
  }

  @Test
  void 운영_프로필에서는_설정이_있어도_공통_시계를_쓴다() {
    runner
        .withPropertyValues(OVERRIDE)
        .withInitializer(context -> context.getEnvironment().setActiveProfiles("json-logs"))
        .run(
            context -> {
              Clock weekly = context.getBean(WeeklyClockConfig.WEEKLY_CLOCK, Clock.class);
              assertThat(weekly).isSameAs(context.getBean(MutableClock.class));
              assertThat(weekly.instant()).isEqualTo(REAL_NOW);
            });
  }

  @Test
  void 설정이_없으면_local에서도_공통_시계를_쓴다() {
    runner
        .withInitializer(context -> context.getEnvironment().setActiveProfiles("local"))
        .run(
            context ->
                assertThat(context.getBean(WeeklyClockConfig.WEEKLY_CLOCK, Clock.class))
                    .isSameAs(context.getBean(MutableClock.class)));
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(WeeklyReportProperties.class)
  static class Base {
    @Bean
    MutableClock clock() {
      return new MutableClock(REAL_NOW);
    }

    @Bean
    Consumer consumer(Clock clock) {
      return new Consumer(clock);
    }

    @Bean
    WeeklyConsumer weeklyConsumer(@Qualifier(WeeklyClockConfig.WEEKLY_CLOCK) Clock clock) {
      return new WeeklyConsumer(clock);
    }
  }

  record Consumer(Clock clock) {}

  record WeeklyConsumer(Clock clock) {}
}
