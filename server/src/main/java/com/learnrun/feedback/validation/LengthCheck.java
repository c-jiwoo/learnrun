package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import org.springframework.lang.Nullable;

/** 문장별 60자(초안 값) 이하. NFC로 정규화한 문장의 code point 수로 센다(FR-009, research R6 3단계). */
final class LengthCheck implements SentenceCheck {
  static final String TOO_LONG = "TOO_LONG";
  static final int MAX_CODE_POINTS = 60;

  @Override
  public String name() {
    return "length";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    for (String sentence : sentences) {
      int length = sentence.codePointCount(0, sentence.length());
      if (length > MAX_CODE_POINTS) {
        return new Failure(TOO_LONG, length + "자");
      }
    }
    return null;
  }
}
