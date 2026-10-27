package com.learnrun.feedback.adapter.gms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.ProviderOutputParser;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.Failure;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderOutcome.Success;
import com.learnrun.feedback.port.ProviderRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;

/**
 * T067 chat-completion 초안 adapter. base-url은 전체 POST endpoint다. Bearer 인증·응답 envelope는 운영 GMS 문서와
 * 대조하기 전까지 임시 계약이며, 기본 provider는 fake로 유지한다. 재시도·동의·저장은 worker가 맡는다. 리다이렉트는 credential 유출을 막기 위해
 * 따르지 않는다.
 */
@Slf4j
public final class GmsFeedbackProvider implements FeedbackProvider {
  private final FeedbackProperties.Gms config;
  private final ObjectMapper mapper;
  private final ProviderOutputParser parser;
  private final HttpClient client;
  private final Semaphore permits;
  private final Object rateLock = new Object();
  private long nextStart = System.nanoTime();

  public GmsFeedbackProvider(FeedbackProperties.Gms config, ObjectMapper mapper) {
    this.config = config;
    this.mapper = mapper;
    parser = new ProviderOutputParser(mapper);
    permits = new Semaphore(config.concurrency(), true);
    client =
        HttpClient.newBuilder()
            .connectTimeout(config.timeout())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  @Override
  public String name() {
    return "gms";
  }

  @Override
  public ProviderOutcome generate(ProviderRequest request) {
    long started = System.nanoTime();
    ProviderOutcome outcome = execute(request, started);
    // port 계약에서 허용한 운영 메타데이터만 기록한다. 예외 메시지에도 URL·본문·키가 섞일 수 있어 남기지 않는다.
    log.info(
        "feedback provider requestId={} attempt={} outcome={} latencyMs={}",
        request.requestId(),
        request.attempt(),
        outcome instanceof Success ? "SUCCESS" : ((Failure) outcome).kind(),
        elapsed(started).toMillis());
    return outcome;
  }

  private ProviderOutcome execute(ProviderRequest request, long started) {
    if (!config.configured() || request.timeout().isNegative() || request.timeout().isZero())
      return failed(FailureKind.UNAVAILABLE, null, started);
    boolean acquired = false;
    CompletableFuture<HttpResponse<String>> pending = null;
    try {
      Duration limit =
          request.timeout().compareTo(config.timeout()) < 0 ? request.timeout() : config.timeout();
      long deadline = started + limit.toNanos();
      acquired = permits.tryAcquire(remaining(deadline), TimeUnit.NANOSECONDS);
      if (!acquired || !awaitRate(deadline)) return failed(FailureKind.UNAVAILABLE, null, started);
      URI endpoint = URI.create(config.baseUrl());
      if (!safeEndpoint(endpoint)) return failed(FailureKind.UNAVAILABLE, null, started);
      var body = mapper.createObjectNode();
      body.put("model", config.model());
      body.put("temperature", 0.3);
      body.put("max_tokens", 200);
      var messages = body.putArray("messages");
      messages.addObject().put("role", "system").put("content", request.prompt().system());
      messages.addObject().put("role", "user").put("content", request.prompt().user());
      long left = remaining(deadline);
      if (left == 0) return failed(FailureKind.UNAVAILABLE, null, started);
      HttpRequest http =
          HttpRequest.newBuilder(endpoint)
              .timeout(Duration.ofNanos(left))
              .header("Authorization", "Bearer " + config.apiKey())
              .header("Content-Type", "application/json")
              .POST(
                  HttpRequest.BodyPublishers.ofString(
                      mapper.writeValueAsString(body), StandardCharsets.UTF_8))
              .build();
      pending = client.sendAsync(http, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      HttpResponse<String> response = pending.get(remaining(deadline), TimeUnit.NANOSECONDS);
      int status = response.statusCode();
      if (status == 429)
        return failed(
            FailureKind.HTTP_429,
            retryAfter(response.headers().firstValue("Retry-After").orElse(null)),
            started);
      if (status >= 500) return failed(FailureKind.HTTP_5XX, null, started);
      if (status >= 300) return failed(FailureKind.HTTP_4XX, null, started);
      JsonNode envelope;
      try {
        envelope = mapper.readTree(response.body());
      } catch (IOException malformed) {
        return new Success(response.body(), null, config.model(), elapsed(started));
      }
      JsonNode content =
          envelope == null
              ? null
              : envelope.path("choices").path(0).path("message").path("content");
      String raw = content != null && content.isTextual() ? content.textValue() : response.body();
      // envelope 오류를 모델 문장 JSON으로 오인하지 않는다.
      var parsed = content != null && content.isTextual() ? parser.parse(raw) : null;
      return new Success(raw, parsed, config.model(), elapsed(started));
    } catch (TimeoutException e) {
      return failed(FailureKind.TIMEOUT, null, started);
    } catch (ExecutionException e) {
      return failed(
          e.getCause() instanceof HttpTimeoutException ? FailureKind.TIMEOUT : FailureKind.NETWORK,
          null,
          started);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return failed(FailureKind.UNAVAILABLE, null, started);
    } catch (IOException | IllegalArgumentException | ArithmeticException e) {
      return failed(FailureKind.UNAVAILABLE, null, started);
    } finally {
      if (pending != null && !pending.isDone()) pending.cancel(true);
      if (acquired) permits.release();
    }
  }

  private boolean awaitRate(long deadline) throws InterruptedException {
    long wait;
    synchronized (rateLock) {
      long now = System.nanoTime();
      wait = Math.max(0, nextStart - now);
      if (wait >= remaining(deadline)) return false;
      nextStart =
          now + wait + Math.max(1, TimeUnit.SECONDS.toNanos(1) / config.requestsPerSecond());
    }
    if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
    return remaining(deadline) > 0;
  }

  private static boolean safeEndpoint(URI uri) {
    if (uri.getUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getFragment() != null
        || uri.getHost() == null) return false;
    if ("https".equalsIgnoreCase(uri.getScheme())) return true;
    // 평문 HTTP는 가짜 서버 계약 테스트의 loopback 주소에만 허용한다.
    return "http".equalsIgnoreCase(uri.getScheme())
        && ("localhost".equalsIgnoreCase(uri.getHost())
            || "127.0.0.1".equals(uri.getHost())
            || "[::1]".equals(uri.getHost()));
  }

  private static long remaining(long deadline) {
    return Math.max(0, deadline - System.nanoTime());
  }

  private static Duration elapsed(long started) {
    return Duration.ofNanos(System.nanoTime() - started);
  }

  private static Failure failed(FailureKind kind, @Nullable Duration retryAfter, long started) {
    return new Failure(kind, retryAfter, elapsed(started));
  }

  @Nullable
  private static Duration retryAfter(@Nullable String header) {
    if (header == null) return null;
    try {
      return Duration.ofSeconds(Math.max(0, Long.parseLong(header.trim())));
    } catch (NumberFormatException notSeconds) {
      try {
        Duration delay =
            Duration.between(
                Instant.now(),
                ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
        return delay.isNegative() ? Duration.ZERO : delay;
      } catch (java.time.DateTimeException invalid) {
        return null;
      }
    }
  }
}
