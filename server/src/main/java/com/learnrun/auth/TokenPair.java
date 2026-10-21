package com.learnrun.auth;

import java.util.UUID;

/** openapi TokenPair. */
public record TokenPair(
    String accessToken,
    String refreshToken,
    String tokenType,
    long expiresIn,
    UUID userId,
    String accountHint) {
  public static final String BEARER = "Bearer";

  @Override
  public String toString() {
    return "TokenPair(accessToken=***, refreshToken=***, userId=" + userId + ")";
  }
}
