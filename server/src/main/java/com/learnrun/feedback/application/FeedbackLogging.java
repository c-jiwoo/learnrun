package com.learnrun.feedback.application;

import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 피드백 worker·provider 로그(T044, spec FR-007·plan 운영 로그).
 * requestId·attempt·provider·outcome·latency·HTTP 상태 종류만 남긴다. 입력 요약·prompt·응답 문장·예외 메시지는 남기지 않는다.
 * 응답 원문은 {@code feedback_requests.raw_response}에만 둔다.
 */
public final class FeedbackLogging {
  private static final Logger log = LoggerFactory.getLogger("com.learnrun.feedback");

  private FeedbackLogging() {}

  /** provider 구현이 호출마다 한 줄 남긴다(contracts/feedback-provider.md 5번). */
  public static void providerOutcome(
      ProviderRequest request, String provider, ProviderOutcome outcome) {
    log.info(
        "feedback attempt requestId={} attempt={} provider={} outcome={} latencyMs={}",
        request.requestId(),
        request.attempt(),
        provider,
        outcomeName(outcome),
        latency(outcome).toMillis());
  }

  static void leaseExpired(UUID requestId, int attempts) {
    log.warn("feedback lease expired requestId={} attempts={}", requestId, attempts);
  }

  // 예외 메시지에는 입력이나 응답 일부가 들어갈 수 있어 종류만 남긴다.
  static void workerError(UUID requestId, RuntimeException error) {
    log.warn(
        "feedback worker error requestId={} error={}", requestId, error.getClass().getSimpleName());
  }

  // 실패는 종류(TIMEOUT·NETWORK·HTTP_429·HTTP_5XX·HTTP_4XX·UNAVAILABLE)가 곧 HTTP 상태 범주다.
  private static String outcomeName(ProviderOutcome outcome) {
    return switch (outcome) {
      case ProviderOutcome.Success success -> success.parsed() == null ? "UNPARSED" : "SUCCESS";
      case ProviderOutcome.Failure failure -> failure.kind().name();
    };
  }

  private static Duration latency(ProviderOutcome outcome) {
    return switch (outcome) {
      case ProviderOutcome.Success success -> success.latency();
      case ProviderOutcome.Failure failure -> failure.latency();
    };
  }
}
