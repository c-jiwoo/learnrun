package com.learnrun.feedback.adapter.fake;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.adapter.ProviderOutputParser;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import lombok.extern.slf4j.Slf4j;
import org.yaml.snakeyaml.Yaml;

/**
 * 개발·테스트용 provider(contracts/feedback-provider.md "Fake provider"). 넣어 둔 {@link FakeScript}를 순서대로
 * 꺼내 응답하고, script가 비면 기본 OK 응답을 쓴다. 외부로 아무것도 보내지 않는다.
 *
 * <p>prompt에는 체크인·피로 같은 입력 요약이 들어가므로 기본은 기록하지 않는다. 테스트가 금지 정보를 검사할 때만 {@code recordPrompts}를 켠다(설정
 * {@code learnrun.feedback.fake.record-prompts}). 켜도 최근 {@link #MAX_RECORDED}건만 남긴다.
 */
@Slf4j
public class FakeFeedbackProvider implements FeedbackProvider {
  static final List<String> DEFAULT_SENTENCES = List.of("오늘도 끝까지 잘 달렸어요.");
  static final int MAX_RECORDED = 200;

  private final Queue<FakeScript> script = new ConcurrentLinkedQueue<>();
  private final Deque<RenderedPrompt> received = new ArrayDeque<>();
  private final ObjectMapper objectMapper;
  private final ProviderOutputParser parser;
  private final Sleeper sleeper;
  private final boolean recordPrompts;

  /** prompt를 기록하지 않는 기본 fake. */
  public FakeFeedbackProvider(ObjectMapper objectMapper) {
    this(objectMapper, Sleeper.REAL, false);
  }

  public FakeFeedbackProvider(ObjectMapper objectMapper, Sleeper sleeper, boolean recordPrompts) {
    this.objectMapper = objectMapper;
    this.parser = new ProviderOutputParser(objectMapper);
    this.sleeper = sleeper;
    this.recordPrompts = recordPrompts;
  }

  @Override
  public String name() {
    return "fake";
  }

  @Override
  public ProviderOutcome generate(ProviderRequest request) {
    if (recordPrompts) {
      synchronized (received) {
        if (received.size() == MAX_RECORDED) {
          received.removeFirst();
        }
        received.addLast(request.prompt());
      }
    }
    FakeScript next = script.poll();
    if (next == null) {
      next = FakeScript.ok(DEFAULT_SENTENCES, "MAINTENANCE");
    }
    ProviderOutcome outcome = respond(next, request.timeout());
    log.info(
        "feedback provider outcome requestId={} attempt={} provider=fake outcome={} latencyMs={}",
        request.requestId(),
        request.attempt(),
        outcomeName(outcome),
        latencyOf(outcome).toMillis());
    return outcome;
  }

  /** 다음 응답들을 뒤에 넣는다. */
  public void enqueue(FakeScript... items) {
    script.addAll(List.of(items));
  }

  /** 남은 script와 받은 prompt 기록을 비운다. */
  public void reset() {
    script.clear();
    synchronized (received) {
      received.clear();
    }
  }

  /** 최근 받은 prompt(최대 {@link #MAX_RECORDED}건). {@code recordPrompts}가 꺼져 있으면 빈 목록이다. */
  public List<RenderedPrompt> received() {
    synchronized (received) {
      return List.copyOf(received);
    }
  }

  /** {@code learnrun.feedback.fake.script} YAML 목록 파일을 읽어 뒤에 넣는다. */
  public void enqueueFrom(Path yamlFile) throws IOException {
    try (InputStream in = Files.newInputStream(yamlFile)) {
      enqueue(readScript(in).toArray(FakeScript[]::new));
    }
  }

  /**
   * YAML 목록을 script로 읽는다. 항목은 {@code type}(OK·SLOW·ERROR·RAW)과 그에 맞는 값({@code sentences}, {@code
   * nextAction}, {@code delayMs}, {@code kind}, {@code retryAfterMs}, {@code text})을 갖는다.
   */
  public static List<FakeScript> readScript(InputStream yaml) {
    Object loaded = new Yaml().load(yaml);
    if (loaded == null) {
      return List.of();
    }
    if (!(loaded instanceof List<?> entries)) {
      throw new IllegalArgumentException("fake script는 YAML 목록이어야 한다");
    }
    List<FakeScript> items = new ArrayList<>();
    for (Object entry : entries) {
      if (!(entry instanceof Map<?, ?> map)) {
        throw new IllegalArgumentException("fake script 항목은 map이어야 한다: " + entry);
      }
      items.add(toScript(map));
    }
    return items;
  }

  private ProviderOutcome respond(FakeScript next, Duration timeout) {
    Duration delay = next.delay();
    if (delay.compareTo(timeout) > 0) {
      // 실제 provider처럼 timeout까지만 기다리고 끊는다.
      sleeper.sleep(timeout);
      return new ProviderOutcome.Failure(FailureKind.TIMEOUT, null, timeout);
    }
    if (!sleeper.sleep(delay)) {
      return new ProviderOutcome.Failure(FailureKind.TIMEOUT, null, delay);
    }
    return switch (next) {
      case FakeScript.Ok ok -> success(ok.sentences(), ok.nextAction(), delay);
      case FakeScript.Slow slow -> success(DEFAULT_SENTENCES, "MAINTENANCE", delay);
      case FakeScript.Error error ->
          new ProviderOutcome.Failure(error.kind(), error.retryAfter(), delay);
      case FakeScript.Raw raw ->
          new ProviderOutcome.Success(raw.text(), parser.parse(raw.text()), "fake", delay);
    };
  }

  private ProviderOutcome success(List<String> sentences, String nextAction, Duration delay) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("sentences", sentences);
    body.put("nextAction", nextAction);
    String raw;
    try {
      raw = objectMapper.writeValueAsString(body);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    return new ProviderOutcome.Success(
        raw, new ProviderOutput(sentences, nextAction), "fake", delay);
  }

  private static FakeScript toScript(Map<?, ?> map) {
    String type = String.valueOf(map.get("type"));
    return switch (type) {
      case "OK" ->
          new FakeScript.Ok(
              strings(map.get("sentences")),
              (String) map.get("nextAction"),
              millis(map.get("delayMs"), FakeScript.DEFAULT_DELAY));
      case "SLOW" -> new FakeScript.Slow(millis(map.get("delayMs"), FakeScript.DEFAULT_DELAY));
      case "ERROR" ->
          new FakeScript.Error(
              FailureKind.valueOf(String.valueOf(map.get("kind"))),
              map.get("retryAfterMs") == null ? null : millis(map.get("retryAfterMs"), null));
      case "RAW" ->
          new FakeScript.Raw(map.get("text") == null ? "" : String.valueOf(map.get("text")));
      default -> throw new IllegalArgumentException("모르는 fake script type: " + type);
    };
  }

  private static List<String> strings(Object value) {
    if (!(value instanceof List<?> list)) {
      throw new IllegalArgumentException("OK에는 sentences 목록이 있어야 한다");
    }
    return list.stream().map(String::valueOf).toList();
  }

  private static Duration millis(Object value, Duration fallback) {
    return value == null ? fallback : Duration.ofMillis(((Number) value).longValue());
  }

  private static String outcomeName(ProviderOutcome outcome) {
    return switch (outcome) {
      case ProviderOutcome.Success success -> success.parsed() == null ? "UNPARSED" : "SUCCESS";
      case ProviderOutcome.Failure failure -> failure.kind().name();
    };
  }

  private static Duration latencyOf(ProviderOutcome outcome) {
    return switch (outcome) {
      case ProviderOutcome.Success success -> success.latency();
      case ProviderOutcome.Failure failure -> failure.latency();
    };
  }

  /** 지연을 흉내 낸다. 테스트는 실제로 기다리지 않는 구현을 넣는다. */
  @FunctionalInterface
  public interface Sleeper {
    Sleeper REAL =
        duration -> {
          try {
            Thread.sleep(duration);
            return true;
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
          }
        };

    /** 다 기다렸으면 true, 중간에 끊겼으면 false. */
    boolean sleep(Duration duration);
  }
}
