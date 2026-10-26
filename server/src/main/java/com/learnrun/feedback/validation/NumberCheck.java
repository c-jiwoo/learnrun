package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import org.springframework.lang.Nullable;

/** 문장의 모든 숫자가 입력에서 만든 허용 숫자 집합에 있어야 한다(FR-011, research R6 7단계). */
final class NumberCheck implements SentenceCheck {
  static final String NUMBER_MISMATCH = "NUMBER_MISMATCH";

  @Override
  public String name() {
    return "number";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    AllowedNumbers allowed = AllowedNumbers.of(input);
    for (String sentence : sentences) {
      String unknown = allowed.firstUnknown(sentence);
      if (unknown != null) {
        return new Failure(NUMBER_MISMATCH, unknown);
      }
    }
    return null;
  }
}
