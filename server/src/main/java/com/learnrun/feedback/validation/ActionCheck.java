package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 문장이 권하는 행동이 009 고칠 점·추천과 어긋나면 탈락(FR-012, research R6 8단계). 문장 표현과 모델의 {@code nextAction}을 따로 비교하고
 * 하나라도 걸리면 탈락이다. {@code nextAction}이 null이면 표현만 본다.
 */
final class ActionCheck implements SentenceCheck {
  static final String ACTION_MISMATCH = "ACTION_MISMATCH";

  private final ActionLexicon lexicon;

  ActionCheck(ActionLexicon lexicon) {
    this.lexicon = lexicon;
  }

  @Override
  public String name() {
    return "action";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    List<String> phrases =
        lexicon.forbiddenPhrases(input.recommendationKind(), input.improvementKind());
    for (String sentence : sentences) {
      String compact = ActionLexicon.compact(sentence);
      for (String phrase : phrases) {
        if (compact.contains(phrase)) {
          return new Failure(ACTION_MISMATCH, phrase);
        }
      }
    }
    if (nextAction != null
        && lexicon
            .forbiddenNextActions(input.recommendationKind(), input.improvementKind())
            .contains(nextAction)) {
      return new Failure(ACTION_MISMATCH, "nextAction=" + nextAction);
    }
    return null;
  }
}
