package com.learnrun.feedback.weekly;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 주간 리포트 scheduler·worker·notifier가 쓰는 시계(quickstart "주간 리포트를 바로 돌리려면"). {@code
 * learnrun.feedback.weekly.clock-override}가 있고 활성 프로필에 local·test가 있으면 서버가 뜬 순간을 그 시각으로 옮기고, 그 뒤로는
 * 실제 시간만큼 흘러간다. 그 밖에는 서버 공통 {@link Clock} 그대로다.
 *
 * <p>{@code defaultCandidate = false}라 타입으로 {@link Clock}을 받는 다른 기능에는 주입되지 않고, {@link
 * #WEEKLY_CLOCK} 이름으로 받는 곳에만 들어간다. 운영·dev 서버 프로필에서는 설정이 있어도 쓰지 않는다({@link
 * WeeklyReportProperties#clockOverrideFor}).
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class WeeklyClockConfig {
  public static final String WEEKLY_CLOCK = "weeklyReportClock";

  @Bean(name = WEEKLY_CLOCK, defaultCandidate = false)
  public Clock weeklyReportClock(
      Clock clock, WeeklyReportProperties properties, Environment environment) {
    return weeklyClock(
        clock, properties.clockOverrideFor(List.of(environment.getActiveProfiles())));
  }

  /** {@code override}가 있으면 지금 {@code base} 시각을 그 시각으로 옮긴 시계, 없으면 {@code base}. */
  static Clock weeklyClock(Clock base, Optional<OffsetDateTime> override) {
    if (override.isEmpty()) {
      return base;
    }
    Duration offset = Duration.between(base.instant(), override.get().toInstant());
    log.warn("주간 리포트 시계를 {}부터 흐르게 바꾼다(clock-override, local·test 전용).", override.get());
    return Clock.offset(base, offset);
  }
}
