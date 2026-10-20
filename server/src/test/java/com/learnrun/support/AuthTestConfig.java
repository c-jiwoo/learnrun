package com.learnrun.support;

import com.learnrun.auth.GoogleKeySource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class AuthTestConfig {
  @Bean
  @Primary
  public MutableClock testClock() {
    return new MutableClock(EmbeddedPostgresSpringTest.START);
  }

  @Bean
  @Primary
  public GoogleKeySource testGoogleKeySource() {
    return TestGoogleTokens.keySource;
  }

  @Bean
  public DeletionEventCollector deletionEventCollector() {
    return new DeletionEventCollector();
  }
}
