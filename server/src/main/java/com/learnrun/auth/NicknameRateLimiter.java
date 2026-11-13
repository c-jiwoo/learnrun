package com.learnrun.auth;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 인증 없이 부르는 {@code GET /nicknames/availability}를 주소별 분당 30회로 막는다(019 research R3). */
@Component
public class NicknameRateLimiter extends TokenBucketRateLimiter {
  public static final int DEFAULT_PER_MINUTE = 30;

  public NicknameRateLimiter(
      Clock clock,
      @Value("${learnrun.auth.nickname-rate-limit.per-minute:" + DEFAULT_PER_MINUTE + "}")
          int perMinute) {
    super(clock, perMinute, perMinute);
  }
}
