package com.learnrun.feedback.adapter.gms;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.port.*;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 가짜 HTTP 서버에서 외부 전송 필드·호출 한도·리다이렉트 차단을 확인한다. */
class GmsFeedbackProviderHttpTest {
  private final ObjectMapper mapper = new ObjectMapper();
  private MockWebServer server;
  private static final String RESPONSE =
      """
      {"choices":[{"message":{"content":"{\\\"sentences\\\":[\\\"잘 달렸어요.\\\"]}"}}]}
      """;

  @BeforeEach
  void start() throws IOException {
    server = new MockWebServer();
    server.start();
  }

  @AfterEach
  void stop() throws IOException {
    server.shutdown();
  }

  @Test
  void 내부_식별자를_전송하지_않고_초안_메시지와_토큰_상한만_보낸다() throws Exception {
    server.enqueue(new MockResponse().setBody(RESPONSE));
    ProviderRequest request = request(Duration.ofSeconds(3));
    assertInstanceOf(ProviderOutcome.Success.class, provider(2, 1).generate(request));
    RecordedRequest sent = server.takeRequest(1, TimeUnit.SECONDS);
    assertNotNull(sent);
    assertEquals("/chat/completions", sent.getPath());
    assertEquals("Bearer test-key", sent.getHeader("Authorization"));
    String raw = sent.getBody().readUtf8();
    var body = mapper.readTree(raw);
    assertEquals(4, body.size());
    assertEquals("test-model", body.get("model").asText());
    assertEquals(0.3, body.get("temperature").asDouble());
    assertEquals(200, body.get("max_tokens").asInt());
    assertEquals(2, body.get("messages").size());
    assertEquals("system", body.get("messages").get(0).get("role").asText());
    assertEquals("user", body.get("messages").get(1).get("role").asText());
    assertFalse(raw.contains(request.requestId().toString()));
    assertFalse(raw.contains("test-key"));
    assertFalse(raw.contains("promptVersion"));
  }

  @Test
  void 초당_한_번_대기가_예산을_넘으면_외부_요청을_추가하지_않는다() {
    server.enqueue(new MockResponse().setBody(RESPONSE));
    GmsFeedbackProvider provider = provider(2, 1);
    assertInstanceOf(
        ProviderOutcome.Success.class, provider.generate(request(Duration.ofSeconds(3))));
    ProviderOutcome.Failure blocked =
        assertInstanceOf(
            ProviderOutcome.Failure.class, provider.generate(request(Duration.ofMillis(50))));
    assertEquals(ProviderOutcome.FailureKind.UNAVAILABLE, blocked.kind());
    assertEquals(1, server.getRequestCount());
  }

  @Test
  void 동시_호출은_두_개를_넘지_않는다() throws Exception {
    AtomicInteger active = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    server.setDispatcher(
        new Dispatcher() {
          @Override
          public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
              Thread.sleep(150);
              return new MockResponse().setBody(RESPONSE);
            } finally {
              active.decrementAndGet();
            }
          }
        });
    GmsFeedbackProvider provider = provider(2, 1000);
    try (var executor = Executors.newFixedThreadPool(6)) {
      Callable<ProviderOutcome> call = () -> provider.generate(request(Duration.ofSeconds(5)));
      for (var result : executor.invokeAll(List.of(call, call, call, call, call, call)))
        assertInstanceOf(ProviderOutcome.Success.class, result.get());
    }
    assertTrue(peak.get() <= 2);
    assertEquals(6, server.getRequestCount());
  }

  @Test
  void 리다이렉트_대상에는_credential을_보내지_않는다() throws Exception {
    try (MockWebServer target = new MockWebServer()) {
      target.start();
      server.enqueue(
          new MockResponse().setResponseCode(302).addHeader("Location", target.url("/stolen")));
      ProviderOutcome.Failure failure =
          assertInstanceOf(
              ProviderOutcome.Failure.class,
              provider(2, 1).generate(request(Duration.ofSeconds(3))));
      assertEquals(ProviderOutcome.FailureKind.HTTP_4XX, failure.kind());
      assertEquals(0, target.getRequestCount());
    }
  }

  private GmsFeedbackProvider provider(int concurrency, int rps) {
    return new GmsFeedbackProvider(
        new FeedbackProperties.Gms(
            server.url("/chat/completions").toString(),
            "test-model",
            "test-key",
            Duration.ofSeconds(5),
            concurrency,
            rps),
        mapper);
  }

  private ProviderRequest request(Duration timeout) {
    return new ProviderRequest(
        UUID.randomUUID(),
        1,
        new RenderedPrompt("feedback-v1", "지시", "요약", ResponseFormat.JSON_SENTENCES),
        timeout);
  }
}
