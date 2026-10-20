package com.learnrun.shared.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 서버 시각은 이 bean으로만 얻는다. 테스트는 고정 Clock으로 바꾼다. */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {
  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }
}
