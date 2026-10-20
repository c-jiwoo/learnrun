package com.learnrun.auth;

import com.learnrun.shared.error.ApiException;
import java.time.Duration;
import java.util.Map;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class RateLimitedException extends ApiException {
  private final Duration retryAfter;

  public RateLimitedException(Duration retryAfter) {
    super(
        HttpStatus.TOO_MANY_REQUESTS,
        AuthErrorCodes.RATE_LIMITED,
        "요청이 너무 많아요. 잠시 뒤 다시 시도해 주세요.",
        Map.of());
    this.retryAfter = retryAfter;
  }
}
