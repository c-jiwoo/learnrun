package com.learnrun.feedback.weekly.validation;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 검사를 통과한 주간 리포트 AI 글(data-model 2절 {@code ai_sections}, openapi {@code WeeklyAiSections}). {@code
 * GENERATED}일 때만 저장한다.
 *
 * @param picks 짚어보기 이유. 짚어보기 run이 없으면 null
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeeklyAiSections(
    List<String> summary, @Nullable Picks picks, List<String> trends, List<String> plan) {

  public WeeklyAiSections {
    summary = List.copyOf(summary);
    trends = List.copyOf(trends);
    plan = List.copyOf(plan);
  }

  /**
   * @param best 가장 좋았던 run(후보가 하나면 그 run) 이유
   * @param worst 아쉬웠던 run 이유. 그 카드가 없으면 null
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Picks(List<String> best, @Nullable List<String> worst) {
    public Picks {
      best = List.copyOf(best);
      worst = worst == null ? null : List.copyOf(worst);
    }
  }
}
