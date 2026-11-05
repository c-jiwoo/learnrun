package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.run.ImprovementKind;
import org.springframework.lang.Nullable;

/**
 * "아쉬운 점"이 009 고칠 점과 반대되는 사실을 말하면 탈락(018 FR-003, research R2 8단계). 고칠 점이 NONE이거나 없으면 "아쉬운 점이 없었어요"
 * 같은 중립 문장을 허용하고 반대 표현은 보지 않는다. 고칠 점이 있으면 그 종류의 반대 표현과 중립 문장 모두 반대 사실로 본다.
 */
final class ShortfallCheck implements SectionCheck {
  static final String SHORTFALL_MISMATCH = "SHORTFALL_MISMATCH";

  private final ReportLexicon lexicon;

  ShortfallCheck(ReportLexicon lexicon) {
    this.lexicon = lexicon;
  }

  @Override
  public String name() {
    return "shortfall";
  }

  @Nullable
  @Override
  public SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input) {
    ImprovementKind kind = input.improvementKind();
    if (kind == null || kind == ImprovementKind.NONE) {
      return null;
    }
    String compact = ActionLexicon.compact(sections.shortfall());
    for (String phrase : lexicon.contradictions(kind)) {
      if (compact.contains(phrase)) {
        return new SentenceCheck.Failure(SHORTFALL_MISMATCH, kind + ":" + phrase);
      }
    }
    for (String phrase : lexicon.neutral()) {
      if (compact.contains(phrase)) {
        return new SentenceCheck.Failure(SHORTFALL_MISMATCH, kind + ":" + phrase);
      }
    }
    return null;
  }
}
