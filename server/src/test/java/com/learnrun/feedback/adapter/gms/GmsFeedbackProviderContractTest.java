package com.learnrun.feedback.adapter.gms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.FeedbackProviderContractTest;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;

/** 실제 GMS 대신 localhost HTTP 서버로 공통 provider 계약을 실행한다. 키는 테스트 전용 더미다. */
class GmsFeedbackProviderContractTest extends FeedbackProviderContractTest {
  private final ObjectMapper mapper = new ObjectMapper();
  private final List<MockWebServer> servers = new ArrayList<>();

  @Override
  protected FeedbackProvider respondingWith(String rawBody) {
    return provider(new MockResponse().setBody(envelope(rawBody)));
  }

  @Override
  protected FeedbackProvider respondingAfter(Duration delay) {
    return provider(
        new MockResponse()
            .setBody(envelope("{}"))
            .setBodyDelay(delay.toMillis(), TimeUnit.MILLISECONDS));
  }

  @Override
  protected FeedbackProvider failingWithStatus(int status, Duration retryAfter) {
    MockResponse response = new MockResponse().setResponseCode(status).setBody(SECRET);
    if (retryAfter != null) response.setHeader("Retry-After", retryAfter.toSeconds());
    return provider(response);
  }

  @Override
  protected FeedbackProvider failingToConnect() {
    MockWebServer server = server();
    String endpoint = server.url("/v1/responses").toString();
    try {
      server.shutdown();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    return new GmsFeedbackProvider(config(endpoint), mapper);
  }

  @Override
  protected Integer lastSentMaxOutputTokens() {
    try {
      RecordedRequest sent = servers.getLast().takeRequest(1, TimeUnit.SECONDS);
      if (sent == null) {
        throw new IllegalStateException("GMS로 보낸 요청이 없다");
      }
      return mapper.readTree(sent.getBody().readUtf8()).get("max_output_tokens").asInt();
    } catch (IOException | InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  @AfterEach
  void stopServers() throws IOException {
    for (MockWebServer server : servers) server.shutdown();
  }

  protected GmsFeedbackProvider provider(MockResponse response) {
    MockWebServer server = server();
    server.enqueue(response);
    return new GmsFeedbackProvider(config(server.url("/v1/responses").toString()), mapper);
  }

  protected MockWebServer server() {
    MockWebServer server = new MockWebServer();
    try {
      server.start();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    servers.add(server);
    return server;
  }

  protected FeedbackProperties.Gms config(String endpoint) {
    return new FeedbackProperties.Gms(
        endpoint, "test-model", "test-key", Duration.ofSeconds(20), 2, 1, "");
  }

  protected String envelope(String content) {
    var root = mapper.createObjectNode();
    root.put("object", "response");
    root.put("model", "test-model");
    var output = root.putArray("output");
    // 추론 모델은 message 앞에 reasoning 항목을 둔다. adapter는 message의 output_text만 읽어야 한다.
    output.addObject().put("type", "reasoning").putArray("summary");
    var message = output.addObject().put("type", "message").put("role", "assistant");
    message.putArray("content").addObject().put("type", "output_text").put("text", content);
    return root.toString();
  }
}
