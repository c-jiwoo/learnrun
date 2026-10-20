package com.learnrun.feedback.port;

import java.time.Duration;
import org.springframework.lang.Nullable;

public sealed interface ProviderOutcome {
  record Success(
      String rawText, @Nullable ProviderOutput parsed, @Nullable String model, Duration latency)
      implements ProviderOutcome {}

  record Failure(FailureKind kind, @Nullable Duration retryAfter, Duration latency)
      implements ProviderOutcome {}

  enum FailureKind {
    TIMEOUT,
    NETWORK,
    HTTP_429,
    HTTP_5XX,
    HTTP_4XX,
    UNAVAILABLE
  }
}
