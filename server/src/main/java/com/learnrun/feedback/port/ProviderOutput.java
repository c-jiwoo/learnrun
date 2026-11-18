package com.learnrun.feedback.port;

import java.util.List;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * provider 응답에서 읽은 검사 전 원문. {@link ResponseFormat}마다 모양이 다르다(018 contracts/feedback-provider.md
 * 1.1.0). 개수·길이·내용 제한은 validator가 본다.
 */
public sealed interface ProviderOutput {
  /**
   * feedback-v1 문장형.
   *
   * @param nextAction MAINTENANCE | CHALLENGE | PACE_EVEN | SLOW_DOWN | REST | NONE
   */
  record Sentences(List<String> sentences, @Nullable String nextAction) implements ProviderOutput {
    public Sentences {
      sentences = List.copyOf(sentences);
    }
  }

  /**
   * report-v1 세 칸. 칸 값이 문자열이 아니면 parser가 null을 돌려주므로 여기 오는 칸은 문자열이거나 없다.
   *
   * @param keys 응답 {@code sections} 객체에 실제로 온 키 집합. 셋이 아니거나 다른 이름이면 validator가 FORMAT으로 본다.
   * @param recommendationReason report-v2의 {@code recommendationReason}(018 US7). 없거나 null이거나 문자열이
   *     아니면 null이다. 세 칸 파싱에는 영향을 주지 않는다.
   */
  record Sections(
      @Nullable String good,
      @Nullable String shortfall,
      @Nullable String next,
      @Nullable String nextAction,
      Set<String> keys,
      @Nullable String recommendationReason)
      implements ProviderOutput {
    public Sections {
      keys = Set.copyOf(keys);
    }

    /** report-v1처럼 추천 이유가 없는 응답. */
    public Sections(
        @Nullable String good,
        @Nullable String shortfall,
        @Nullable String next,
        @Nullable String nextAction,
        Set<String> keys) {
      this(good, shortfall, next, nextAction, keys, null);
    }
  }

  /**
   * weekly-v1 주간 리포트.
   *
   * @param best {@code picks.best}. picks가 없거나 best가 없으면 null
   * @param worst {@code picks.worst}. 없으면 null
   * @param picksPresent 응답에 {@code picks} 객체가 있었는지. picks가 없어야 하는데 온 경우를 가린다.
   */
  record Weekly(
      List<String> summary,
      @Nullable List<String> best,
      @Nullable List<String> worst,
      boolean picksPresent,
      List<String> trends,
      List<String> plan)
      implements ProviderOutput {
    public Weekly {
      summary = List.copyOf(summary);
      best = best == null ? null : List.copyOf(best);
      worst = worst == null ? null : List.copyOf(worst);
      trends = List.copyOf(trends);
      plan = List.copyOf(plan);
    }
  }
}
