package com.learnrun.admin.auth;

import java.time.Instant;
import org.springframework.lang.Nullable;

/** contracts/openapi.yaml Operator. */
public record OperatorView(@Nullable String email, Instant expiresAt) {
  static OperatorView of(AuthenticatedOperator operator) {
    return new OperatorView(operator.email(), operator.expiresAt());
  }

  /** contracts/openapi.yaml OperatorSession. */
  public record Session(String token, OperatorView operator) {
    @Override
    public String toString() {
      return "Session(token=***, operator=" + operator + ")";
    }
  }
}
