package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.stage.RunKind;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 인터벌 run에서 빠르게·회복을 오간 것을 "페이스가 흔들렸다"고 말하면 탈락(018 US1-8, 010 US1-8, research R2 10단계). "잘한 점"과 "아쉬운
 * 점"만 본다. 사유 코드는 research R2 표대로 {@code ACTION_MISMATCH}다.
 */
final class IntervalPaceCheck implements SectionCheck {
  private final ReportLexicon lexicon;

  IntervalPaceCheck(ReportLexicon lexicon) {
    this.lexicon = lexicon;
  }

  @Override
  public String name() {
    return "intervalPace";
  }

  @Nullable
  @Override
  public SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input) {
    if (input.runKind() != RunKind.INTERVAL) {
      return null;
    }
    for (String section : List.of(sections.good(), sections.shortfall())) {
      String compact = ActionLexicon.compact(section);
      for (String phrase : lexicon.intervalPaceWavering()) {
        if (compact.contains(phrase)) {
          return new SentenceCheck.Failure(ActionCheck.ACTION_MISMATCH, "INTERVAL:" + phrase);
        }
      }
    }
    return null;
  }
}
