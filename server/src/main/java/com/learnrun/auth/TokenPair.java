package com.learnrun.auth;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** openapi TokenPair. */
public record TokenPair(
    String accessToken,
    String refreshToken,
    String tokenType,
    long expiresIn,
    UUID userId,
    String accountHint,
    // 001 US7 마지막 기록 초기화 시각. 초기화한 적이 없으면 null이다.
    @Nullable Instant dataResetAt) {
  public static final String BEARER = "Bearer";

  @Override
  public String toString() {
    return "TokenPair(accessToken=***, refreshToken=***, userId=" + userId + ")";
  }
}
