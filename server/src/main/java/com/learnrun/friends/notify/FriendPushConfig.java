package com.learnrun.friends.notify;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** FCM 구현(014 Phase 6)이 없으면 로그 구현을 쓴다. */
@Configuration
public class FriendPushConfig {
  @Bean
  @ConditionalOnMissingBean(FriendPushPublisher.class)
  public LoggingFriendPushPublisher loggingFriendPushPublisher(Clock clock) {
    return new LoggingFriendPushPublisher(clock);
  }
}
