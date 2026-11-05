package com.learnrun.feedback.adapter.fake;

import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import java.time.Duration;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * {@link FakeFeedbackProvider}가 순서대로 꺼내 쓰는 응답 한 개(contracts/feedback-provider.md "Fake provider").
 */
public sealed interface FakeScript {
  Duration DEFAULT_DELAY = Duration.ofMillis(300);

  /** 응답까지 걸리는 시간. timeout보다 길면 TIMEOUT이다. */
  Duration delay();

  /** 지연 후 정상 응답. */
  record Ok(List<String> sentences, @Nullable String nextAction, Duration delay)
      implements FakeScript {
    public Ok {
      sentences = List.copyOf(sentences);
    }
  }

  /** 지연 후 세 칸 정상 응답(018 report-v1). 칸 키 이름이 틀린 응답은 {@link Raw}로 만든다. */
  record Sections(
      String good, String shortfall, String next, @Nullable String nextAction, Duration delay)
      implements FakeScript {}

  /** 지연 후 주간 정상 응답(018 weekly-v1). best·worst가 모두 null이면 {@code picks}를 빼고, 하나만 있으면 그것만 넣는다. */
  record Weekly(
      List<String> summary,
      @Nullable List<String> best,
      @Nullable List<String> worst,
      List<String> trends,
      List<String> plan,
      Duration delay)
      implements FakeScript {
    public Weekly {
      summary = List.copyOf(summary);
      best = best == null ? null : List.copyOf(best);
      worst = worst == null ? null : List.copyOf(worst);
      trends = List.copyOf(trends);
      plan = List.copyOf(plan);
    }
  }

  /** delay 뒤 prompt 형식의 기본 응답으로 정상 응답. 15초보다 길면 늦은 도착, timeout보다 길면 TIMEOUT. */
  record Slow(Duration delay) implements FakeScript {}

  /** 실패. 429면 retryAfter를 채운다. */
  record Error(FailureKind kind, @Nullable Duration retryAfter) implements FakeScript {
    @Override
    public Duration delay() {
      return Duration.ZERO;
    }
  }

  /** 파싱 실패·빈 응답·외국어 같은 원문을 그대로 돌려준다. */
  record Raw(String text) implements FakeScript {
    @Override
    public Duration delay() {
      return Duration.ZERO;
    }
  }

  static Ok ok(List<String> sentences, @Nullable String nextAction) {
    return new Ok(sentences, nextAction, DEFAULT_DELAY);
  }

  static Sections sections(
      String good, String shortfall, String next, @Nullable String nextAction) {
    return new Sections(good, shortfall, next, nextAction, DEFAULT_DELAY);
  }

  static Weekly weekly(
      List<String> summary,
      @Nullable List<String> best,
      @Nullable List<String> worst,
      List<String> trends,
      List<String> plan) {
    return new Weekly(summary, best, worst, trends, plan, DEFAULT_DELAY);
  }

  static Slow slow(Duration delay) {
    return new Slow(delay);
  }

  static Error error(FailureKind kind) {
    return new Error(kind, null);
  }

  static Raw raw(String text) {
    return new Raw(text);
  }
}
