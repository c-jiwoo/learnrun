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
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

  /** 형식별 정상 응답. 로그 검사는 {@code BODY}를 {@link #SECRET}으로 바꿔 쓴다. */
  private static final String SENTENCES_BODY =
      "{\"sentences\":[\"BODY 오늘 잘 달렸어요.\"],\"nextAction\":\"NONE\"}";

  private static final String SECTIONS_BODY =
      "{\"sections\":{\"good\":\"BODY 끝까지 달렸어요.\",\"shortfall\":\"이번엔 크게 아쉬운 점이 없었어요.\","
          + "\"next\":\"다음에도 이렇게 가요.\"},\"nextAction\":\"MAINTENANCE\"}";

  private static final String WEEKLY_BODY =
      "{\"summary\":[\"BODY 지난주 3번 달렸어요.\"],\"picks\":{\"best\":[\"2번째 러닝이 좋았어요.\"]},"
          + "\"trends\":[\"페이스가 고르게 유지됐어요.\",\"피로 신호는 없었어요.\"],"
          + "\"plan\":[\"다음 주도 3번 달려요.\",\"첫 러닝은 가볍게 가요.\"]}";

  private ListAppender<ILoggingEvent> logs;

  /** 응답 본문으로 {@code rawBody}를 바로 돌려주는 provider. */
  protected abstract FeedbackProvider respondingWith(String rawBody);

  /** {@code delay} 뒤에야 정상 응답하는 provider. */
  protected abstract FeedbackProvider respondingAfter(Duration delay);

  /** HTTP {@code status}로 실패하는 provider. 429면 {@code retryAfter}를 알려 준다. */
  protected abstract FeedbackProvider failingWithStatus(int status, @Nullable Duration retryAfter);

  /** 연결 자체가 실패하는 provider. */
  protected abstract FeedbackProvider failingToConnect();

  /** 마지막 외부 요청 body의 {@code max_output_tokens}. 외부 요청을 보내지 않는 구현(fake)은 null이다. */
  @Nullable
  protected abstract Integer lastSentMaxOutputTokens();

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
  void 세_칸_응답은_칸과_실제로_온_키_집합으로_읽는다() {
    ProviderOutcome outcome =
        generate(
            respondingWith(
                "{\"sections\":{\"good\":\"끝까지 완주했어요.\",\"shortfall\":\"후반에 페이스가 빨라졌어요.\","
                    + "\"next\":\"다음엔 후반을 조금 늦춰 봐요.\",\"extra\":\"덤\"},\"nextAction\":\"PACE_EVEN\"}"),
            ResponseFormat.JSON_SECTIONS);

    ProviderOutput.Sections sections =
        assertInstanceOf(
            ProviderOutput.Sections.class,
            assertInstanceOf(ProviderOutcome.Success.class, outcome).parsed());
    assertEquals("끝까지 완주했어요.", sections.good());
    assertEquals("후반에 페이스가 빨라졌어요.", sections.shortfall());
    assertEquals("다음엔 후반을 조금 늦춰 봐요.", sections.next());
    assertEquals("PACE_EVEN", sections.nextAction());
    assertEquals(Set.of("good", "shortfall", "next", "extra"), sections.keys());
  }

  @Test
  void 주간_응답은_picks가_없을_때와_worst만_없을_때를_나눈다() {
    ProviderOutput.Weekly withoutPicks =
        weekly(
            generate(
                respondingWith(
                    "{\"summary\":[\"지난주 3번 달렸어요.\"],\"trends\":[\"a\",\"b\"],\"plan\":[\"c\",\"d\"]}"),
                ResponseFormat.JSON_WEEKLY));
    ProviderOutput.Weekly withoutWorst =
        weekly(
            generate(
                respondingWith(
                    "{\"summary\":[\"지난주 3번 달렸어요.\"],\"picks\":{\"best\":[\"2번째 러닝이 좋았어요.\"]},"
                        + "\"trends\":[\"a\",\"b\"],\"plan\":[\"c\",\"d\"]}"),
                ResponseFormat.JSON_WEEKLY));
    ProviderOutput.Weekly full =
        weekly(
            generate(
                respondingWith(
                    "{\"summary\":[\"s\"],\"picks\":{\"best\":[\"b\"],\"worst\":[\"w\"]},"
                        + "\"trends\":[\"t1\",\"t2\"],\"plan\":[\"p1\",\"p2\",\"p3\"]}"),
                ResponseFormat.JSON_WEEKLY));

    assertEquals(List.of("지난주 3번 달렸어요."), withoutPicks.summary());
    assertFalse(withoutPicks.picksPresent());
    assertNull(withoutPicks.best());
    assertNull(withoutPicks.worst());
    assertTrue(withoutWorst.picksPresent());
    assertEquals(List.of("2번째 러닝이 좋았어요."), withoutWorst.best());
    assertNull(withoutWorst.worst());
    assertEquals(List.of("w"), full.worst());
    assertEquals(List.of("t1", "t2"), full.trends());
    assertEquals(List.of("p1", "p2", "p3"), full.plan());
  }

  @ParameterizedTest
  @EnumSource(ResponseFormat.class)
  void JSON을_찾지_못하면_원문을_두고_parsed는_null이다(ResponseFormat format) {
    ProviderOutcome outcome = generate(respondingWith("Great job!"), format);

    ProviderOutcome.Success success = assertInstanceOf(ProviderOutcome.Success.class, outcome);
    assertNull(success.parsed());
    assertEquals("Great job!", success.rawText());
  }

  @ParameterizedTest
  @EnumSource(ResponseFormat.class)
  void 다른_형식의_JSON이_오면_parsed는_null이다(ResponseFormat format) {
    String other =
        switch (format) {
          case JSON_SENTENCES -> SECTIONS_BODY;
          case JSON_SECTIONS -> WEEKLY_BODY;
          case JSON_WEEKLY -> SENTENCES_BODY;
        };

    ProviderOutcome outcome = generate(respondingWith(other), format);

    ProviderOutcome.Success success = assertInstanceOf(ProviderOutcome.Success.class, outcome);
    assertNull(success.parsed());
    assertEquals(other, success.rawText());
  }

  @ParameterizedTest
  @EnumSource(ResponseFormat.class)
  void 외부_요청의_max_output_tokens는_prompt_값이다(ResponseFormat format) {
    int maxOutputTokens = format == ResponseFormat.JSON_WEEKLY ? 3000 : 777;

    generate(respondingWith(bodyOf(format)), format, maxOutputTokens);

    Integer sent = lastSentMaxOutputTokens();
    if (sent != null) {
      assertEquals(maxOutputTokens, sent);
    }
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

  @ParameterizedTest
  @EnumSource(ResponseFormat.class)
  void 로그에는_prompt와_응답_본문을_남기지_않는다(ResponseFormat format) {
    generate(respondingWith(bodyOf(format).replace("BODY", SECRET)), format);
    generate(failingWithStatus(503, null), format);

    assertFalse(logs.list.isEmpty(), "provider는 결과 한 줄을 남긴다");
    for (ILoggingEvent event : logs.list) {
      assertFalse(event.getFormattedMessage().contains(SECRET), event.getFormattedMessage());
    }
  }

  private static ProviderOutcome.Failure failureOf(FeedbackProvider provider) {
    return assertInstanceOf(ProviderOutcome.Failure.class, generate(provider));
  }

  private static ProviderOutcome generate(FeedbackProvider provider) {
    return generate(provider, ResponseFormat.JSON_SENTENCES);
  }

  private static ProviderOutcome generate(FeedbackProvider provider, ResponseFormat format) {
    return generate(provider, format, 1000);
  }

  private static ProviderOutcome generate(
      FeedbackProvider provider, ResponseFormat format, int maxOutputTokens) {
    ProviderRequest request =
        new ProviderRequest(
            UUID.randomUUID(),
            1,
            new RenderedPrompt("contract-v1", "코치 지시문", "입력 요약 " + SECRET, format, maxOutputTokens),
            TIMEOUT);
    return assertDoesNotThrow(() -> provider.generate(request));
  }

  private static String bodyOf(ResponseFormat format) {
    return switch (format) {
      case JSON_SENTENCES -> SENTENCES_BODY;
      case JSON_SECTIONS -> SECTIONS_BODY;
      case JSON_WEEKLY -> WEEKLY_BODY;
    };
  }

  private static ProviderOutput.Weekly weekly(ProviderOutcome outcome) {
    return assertInstanceOf(
        ProviderOutput.Weekly.class,
        assertInstanceOf(ProviderOutcome.Success.class, outcome).parsed());
  }

  private static ProviderOutput.Sentences sentences(ProviderOutcome.Success success) {
    return assertInstanceOf(ProviderOutput.Sentences.class, success.parsed());
  }
}
