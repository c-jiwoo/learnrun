package com.learnrun.auth;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 인증 없이 부르는 {@code POST /auth/challenges}의 발급 횟수를 주소별로 막는다. */
@Component
public class ChallengeRateLimiter extends TokenBucketRateLimiter {
  public static final int DEFAULT_CAPACITY = 10;
  public static final int DEFAULT_REFILL_PER_MINUTE = 10;

  public ChallengeRateLimiter(
      Clock clock,
      @Value("${learnrun.auth.challenge-rate-limit.capacity:" + DEFAULT_CAPACITY + "}")
          int capacity,
      @Value(
              "${learnrun.auth.challenge-rate-limit.refill-per-minute:"
                  + DEFAULT_REFILL_PER_MINUTE
                  + "}")
          int refillPerMinute) {
    super(clock, capacity, refillPerMinute);
  }
}
