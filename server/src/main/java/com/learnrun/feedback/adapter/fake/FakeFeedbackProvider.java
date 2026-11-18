package com.learnrun.feedback.adapter.fake;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.adapter.ProviderOutputParser;
import com.learnrun.feedback.application.FeedbackLogging;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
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
import org.springframework.lang.Nullable;
import org.yaml.snakeyaml.Yaml;

/**
 * 개발·테스트용 provider(contracts/feedback-provider.md "Fake provider"). 넣어 둔 {@link FakeScript}를 순서대로
 * 꺼내 응답하고, script가 비면 prompt 형식(문장형·세 칸·주간)의 기본 응답을 쓴다. 외부로 아무것도 보내지 않는다.
 *
 * <p>정상 응답은 실제 모델처럼 JSON 원문을 만든 뒤 prompt의 {@link ResponseFormat}으로 다시 읽는다. 그래서 형식과 맞지 않는 script(예:
 * 주간 prompt에 OK)는 {@code parsed=null}이 되어 validator가 FORMAT으로 본다.
 *
 * <p>prompt에는 체크인·피로 같은 입력 요약이 들어가므로 기본은 기록하지 않는다. 테스트가 금지 정보를 검사할 때만 {@code recordPrompts}를 켠다(설정
 * {@code learnrun.feedback.fake.record-prompts}). 켜도 최근 {@link #MAX_RECORDED}건만 남긴다.
 */
public class FakeFeedbackProvider implements FeedbackProvider {
  static final List<String> DEFAULT_SENTENCES = List.of("오늘도 끝까지 잘 달렸어요.");
  static final FakeScript.Sections DEFAULT_SECTIONS =
      FakeScript.sections("오늘도 끝까지 잘 달렸어요.", "이번엔 크게 아쉬운 점이 없었어요.", "다음에도 이렇게 가요.", "MAINTENANCE");
  static final FakeScript.Weekly DEFAULT_WEEKLY =
      FakeScript.weekly(
          List.of("지난주에도 꾸준히 달렸어요."),
          null,
          null,
          List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요."),
          List.of("다음 주도 지금처럼 달려요.", "첫 러닝은 가볍게 시작해요."));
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
      next = FakeScript.slow(FakeScript.DEFAULT_DELAY);
    }
    ProviderOutcome outcome = respond(next, request);
    FeedbackLogging.providerOutcome(request, name(), outcome);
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
   * YAML 목록을 script로 읽는다. 항목은 {@code type}(OK·SECTIONS·WEEKLY·SLOW·ERROR·RAW)과 그에 맞는 값({@code
   * sentences}, {@code good}·{@code shortfall}·{@code next}, {@code summary}·{@code best}·{@code
   * worst}·{@code trends}·{@code plan}, {@code nextAction}, {@code delayMs}, {@code kind}, {@code
   * retryAfterMs}, {@code text})을 갖는다.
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

  private ProviderOutcome respond(FakeScript next, ProviderRequest request) {
    Duration timeout = request.timeout();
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
      case FakeScript.Ok ok -> success(body(ok), request, delay);
      case FakeScript.Sections sections -> success(body(sections), request, delay);
      case FakeScript.Weekly weekly -> success(body(weekly), request, delay);
      case FakeScript.Slow slow ->
          success(defaultBody(request.prompt().responseFormat()), request, delay);
      case FakeScript.Error error ->
          new ProviderOutcome.Failure(error.kind(), error.retryAfter(), delay);
      case FakeScript.Raw raw ->
          new ProviderOutcome.Success(
              raw.text(),
              parser.parse(raw.text(), request.prompt().responseFormat()),
              "fake",
              delay);
    };
  }

  /** script가 비었거나 SLOW일 때 쓰는 prompt 형식의 기본 응답. */
  private static Map<String, Object> defaultBody(ResponseFormat format) {
    return switch (format) {
      case JSON_SENTENCES -> body(FakeScript.ok(DEFAULT_SENTENCES, "MAINTENANCE"));
      case JSON_SECTIONS -> body(DEFAULT_SECTIONS);
      case JSON_WEEKLY -> body(DEFAULT_WEEKLY);
    };
  }

  private static Map<String, Object> body(FakeScript.Ok ok) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("sentences", ok.sentences());
    body.put("nextAction", ok.nextAction());
    return body;
  }

  private static Map<String, Object> body(FakeScript.Sections sections) {
    Map<String, Object> cells = new LinkedHashMap<>();
    cells.put("good", sections.good());
    cells.put("shortfall", sections.shortfall());
    cells.put("next", sections.next());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("sections", cells);
    body.put("nextAction", sections.nextAction());
    return body;
  }

  private static Map<String, Object> body(FakeScript.Weekly weekly) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("summary", weekly.summary());
    if (weekly.best() != null || weekly.worst() != null) {
      Map<String, Object> picks = new LinkedHashMap<>();
      if (weekly.best() != null) {
        picks.put("best", weekly.best());
      }
      if (weekly.worst() != null) {
        picks.put("worst", weekly.worst());
      }
      body.put("picks", picks);
    }
    body.put("trends", weekly.trends());
    body.put("plan", weekly.plan());
    return body;
  }

  /** 실제 모델처럼 JSON 원문을 만들고 prompt 형식으로 다시 읽는다. */
  private ProviderOutcome success(
      Map<String, Object> body, ProviderRequest request, Duration delay) {
    String raw;
    try {
      raw = objectMapper.writeValueAsString(body);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    return new ProviderOutcome.Success(
        raw, parser.parse(raw, request.prompt().responseFormat()), "fake", delay);
  }

  private static FakeScript toScript(Map<?, ?> map) {
    String type = String.valueOf(map.get("type"));
    return switch (type) {
      case "OK" ->
          new FakeScript.Ok(
              strings(map, "sentences"),
              (String) map.get("nextAction"),
              millis(map.get("delayMs"), FakeScript.DEFAULT_DELAY));
      case "SECTIONS" ->
          new FakeScript.Sections(
              text(map, "good"),
              text(map, "shortfall"),
              text(map, "next"),
              (String) map.get("nextAction"),
              millis(map.get("delayMs"), FakeScript.DEFAULT_DELAY));
      case "WEEKLY" ->
          new FakeScript.Weekly(
              strings(map, "summary"),
              optionalStrings(map, "best"),
              optionalStrings(map, "worst"),
              strings(map, "trends"),
              strings(map, "plan"),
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

  private static List<String> strings(Map<?, ?> map, String key) {
    if (!(map.get(key) instanceof List<?> list)) {
      throw new IllegalArgumentException(map.get("type") + "에는 " + key + " 목록이 있어야 한다");
    }
    return list.stream().map(String::valueOf).toList();
  }

  @Nullable
  private static List<String> optionalStrings(Map<?, ?> map, String key) {
    return map.get(key) == null ? null : strings(map, key);
  }

  /** 세 칸 값. 빈 칸 검증용으로 빈 문자열은 받지만 키가 없으면 거절한다. */
  private static String text(Map<?, ?> map, String key) {
    if (!map.containsKey(key) || map.get(key) == null) {
      throw new IllegalArgumentException(map.get("type") + "에는 " + key + "가 있어야 한다");
    }
    return String.valueOf(map.get(key));
  }

  private static Duration millis(Object value, Duration fallback) {
    return value == null ? fallback : Duration.ofMillis(((Number) value).longValue());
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
