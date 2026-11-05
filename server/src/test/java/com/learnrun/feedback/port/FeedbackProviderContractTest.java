package com.learnrun.feedback.port;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;

/**
 * 모든 {@link FeedbackProvider} 구현이 지키는 공통 계약(contracts/feedback-provider.md "규칙", "계약 테스트"). 구현마다 이
 * class를 상속해 시나리오를 만드는 방법만 채운다. fake는 script로, GMS는 가짜 HTTP 서버로 같은 상황을 만든다.
 */
public abstract class FeedbackProviderContractTest {
  /** 로그에 나오면 안 되는 표식. prompt와 응답 본문에 넣는다. */
  protected static final String SECRET = "BODY-MARKER-7f3a";

  private static final Duration TIMEOUT = Duration.ofMillis(300);
  private static final Duration TIMEOUT_MARGIN = Duration.ofSeconds(2);

  private ListAppender<ILoggingEvent> logs;

  /** 응답 본문으로 {@code rawBody}를 바로 돌려주는 provider. */
  protected abstract FeedbackProvider respondingWith(String rawBody);

  /** {@code delay} 뒤에야 정상 응답하는 provider. */
  protected abstract FeedbackProvider respondingAfter(Duration delay);

  /** HTTP {@code status}로 실패하는 provider. 429면 {@code retryAfter}를 알려 준다. */
  protected abstract FeedbackProvider failingWithStatus(int status, @Nullable Duration retryAfter);

  /** 연결 자체가 실패하는 provider. */
  protected abstract FeedbackProvider failingToConnect();

  @BeforeEach
  void captureLogs() {
    logs = new ListAppender<>();
    logs.start();
    ((Logger) LoggerFactory.getLogger("com.learnrun.feedback")).addAppender(logs);
  }

  @AfterEach
  void releaseLogs() {
    ((Logger) LoggerFactory.getLogger("com.learnrun.feedback")).detachAppender(logs);
  }

  @Test
  void JSON_응답은_문장과_다음_행동으로_읽는다() {
    ProviderOutcome outcome =
        generate(
            respondingWith(
                "{\"sentences\":[\"오늘 목표 페이스 안에서 92% 달렸어요.\",\"후반에도 잘 버텼어요.\"],"
                    + "\"nextAction\":\"MAINTENANCE\"}"));

    ProviderOutcome.Success success = assertInstanceOf(ProviderOutcome.Success.class, outcome);
    assertNotNull(success.parsed());
    assertEquals(
        List.of("오늘 목표 페이스 안에서 92% 달렸어요.", "후반에도 잘 버텼어요."), sentences(success).sentences());
    assertEquals("MAINTENANCE", sentences(success).nextAction());
    assertFalse(success.latency().isNegative());
  }

  @Test
  void JSON을_찾지_못하면_원문을_두고_parsed는_null이다() {
    ProviderOutcome outcome = generate(respondingWith("Great job!"));

    ProviderOutcome.Success success = assertInstanceOf(ProviderOutcome.Success.class, outcome);
    assertNull(success.parsed());
    assertEquals("Great job!", success.rawText());
  }

  @Test
  void timeout을_넘기면_예외_없이_TIMEOUT으로_돌려준다() {
    long started = System.nanoTime();

    ProviderOutcome outcome = generate(respondingAfter(TIMEOUT.multipliedBy(10)));

    Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
    ProviderOutcome.Failure failure = assertInstanceOf(ProviderOutcome.Failure.class, outcome);
    assertEquals(ProviderOutcome.FailureKind.TIMEOUT, failure.kind());
    assertTrue(elapsed.compareTo(TIMEOUT.plus(TIMEOUT_MARGIN)) < 0, "걸린 시간 " + elapsed);
  }

  @Test
  void HTTP_오류를_재시도_판단에_맞게_나눈다() {
    assertEquals(
        ProviderOutcome.FailureKind.HTTP_4XX, failureOf(failingWithStatus(400, null)).kind());
    assertEquals(
        ProviderOutcome.FailureKind.HTTP_4XX, failureOf(failingWithStatus(401, null)).kind());
    assertEquals(
        ProviderOutcome.FailureKind.HTTP_5XX, failureOf(failingWithStatus(503, null)).kind());

    ProviderOutcome.Failure limited = failureOf(failingWithStatus(429, Duration.ofSeconds(3)));
    assertEquals(ProviderOutcome.FailureKind.HTTP_429, limited.kind());
    assertEquals(Duration.ofSeconds(3), limited.retryAfter());
  }

  @Test
  void 연결_실패는_NETWORK다() {
    assertEquals(ProviderOutcome.FailureKind.NETWORK, failureOf(failingToConnect()).kind());
  }

  @Test
  void 로그에는_prompt와_응답_본문을_남기지_않는다() {
    generate(
        respondingWith("{\"sentences\":[\"" + SECRET + " 오늘 잘 달렸어요.\"],\"nextAction\":\"NONE\"}"));
    generate(failingWithStatus(503, null));

    assertFalse(logs.list.isEmpty(), "provider는 결과 한 줄을 남긴다");
    for (ILoggingEvent event : logs.list) {
      assertFalse(event.getFormattedMessage().contains(SECRET), event.getFormattedMessage());
    }
  }

  private static ProviderOutcome.Failure failureOf(FeedbackProvider provider) {
    return assertInstanceOf(ProviderOutcome.Failure.class, generate(provider));
  }

  private static ProviderOutcome generate(FeedbackProvider provider) {
    ProviderRequest request =
        new ProviderRequest(
            UUID.randomUUID(),
            1,
            new RenderedPrompt(
                "feedback-v1", "코치 지시문", "입력 요약 " + SECRET, ResponseFormat.JSON_SENTENCES, 1000),
            TIMEOUT);
    return assertDoesNotThrow(() -> provider.generate(request));
  }

  private static ProviderOutput.Sentences sentences(ProviderOutcome.Success success) {
    return assertInstanceOf(ProviderOutput.Sentences.class, success.parsed());
  }
}
