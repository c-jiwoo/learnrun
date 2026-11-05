package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 문장별 길이 상한. NFC로 정규화한 문장의 code point 수로 센다(010 FR-009, research R6 3단계). 상한은 형식마다 다르다: 010 문장형
 * 60자, 018 세 칸은 칸당 90자(018 research R2, 설정 {@code learnrun.feedback.report.max-section-length}).
 */
final class LengthCheck implements SentenceCheck {
  static final String TOO_LONG = "TOO_LONG";

  /** 010 문장형 상한(초안 값). */
  static final int SENTENCE_MAX_CODE_POINTS = 60;

  private final int maxCodePoints;

  LengthCheck(int maxCodePoints) {
    if (maxCodePoints <= 0) {
      throw new IllegalArgumentException("길이 상한은 0보다 커야 한다: " + maxCodePoints);
    }
    this.maxCodePoints = maxCodePoints;
  }

  @Override
  public String name() {
    return "length";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    for (String sentence : sentences) {
      int length = sentence.codePointCount(0, sentence.length());
      if (length > maxCodePoints) {
        return new Failure(TOO_LONG, length + "자");
      }
    }
    return null;
  }
}
