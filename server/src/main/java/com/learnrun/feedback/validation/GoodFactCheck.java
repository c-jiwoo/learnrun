package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.stage.RunKind;
import java.util.List;
import java.util.Map;
import org.springframework.lang.Nullable;

/**
 * "잘한 점"의 주장 표현이 입력 조건과 맞지 않으면 탈락(018 FR-003, research R2 9단계). lexicon에 있는 표현만 기계로 막고, 나머지 근거 없는
 * 칭찬은 운영자 표본 점검(US6)으로 본다.
 *
 * <ul>
 *   <li>PASSED: {@code passed} 또는 {@code intervalPassed}가 true
 *   <li>COMPLETED: 통과했거나 {@code intervalCompleted}가 true이거나 목표 거리·시간을 채웠다(GPS 오차로 1% 모자란 것까지). 측정
 *       run은 유효 측정일 때만 피드백을 만들므로 완주로 본다
 *   <li>CHECK_IN: {@code checkIn}이 있다
 *   <li>IN_RANGE: {@code inRangeTimeRatio}가 있다
 * </ul>
 */
final class GoodFactCheck implements SectionCheck {
  static final String FACT_MISMATCH = "FACT_MISMATCH";
  private static final double GOAL_TOLERANCE = 0.99;

  private final ReportLexicon lexicon;

  GoodFactCheck(ReportLexicon lexicon) {
    this.lexicon = lexicon;
  }

  @Override
  public String name() {
    return "goodFact";
  }

  @Nullable
  @Override
  public SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input) {
    String compact = ActionLexicon.compact(sections.good());
    for (Map.Entry<ReportLexicon.Claim, List<String>> claim : lexicon.goodClaims().entrySet()) {
      if (holds(claim.getKey(), input)) {
        continue;
      }
      for (String phrase : claim.getValue()) {
        if (compact.contains(phrase)) {
          return new SentenceCheck.Failure(FACT_MISMATCH, claim.getKey() + ":" + phrase);
        }
      }
    }
    return null;
  }

  static boolean holds(ReportLexicon.Claim claim, FeedbackInput input) {
    return switch (claim) {
      case PASSED -> passed(input);
      case COMPLETED ->
          passed(input)
              || Boolean.TRUE.equals(input.intervalCompleted())
              || input.runKind() == RunKind.ASSESSMENT
              || goalReached(input);
      case CHECK_IN -> input.checkIn() != null;
      case IN_RANGE -> input.inRangeTimeRatio() != null;
    };
  }

  private static boolean passed(FeedbackInput input) {
    return Boolean.TRUE.equals(input.passed()) || Boolean.TRUE.equals(input.intervalPassed());
  }

  private static boolean goalReached(FeedbackInput input) {
    boolean distance =
        input.goalDistanceMeters() != null
            && input.distanceMeters() >= input.goalDistanceMeters() * GOAL_TOLERANCE;
    boolean duration =
        input.goalDurationMs() != null
            && input.movingMs() >= input.goalDurationMs() * GOAL_TOLERANCE;
    return distance || duration;
  }
}
