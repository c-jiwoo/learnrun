package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import org.springframework.lang.Nullable;

/** 형식·개수를 지난 문장에 차례로 거는 검사 하나(research R6 3~8단계). 통과하면 null을 돌려준다. */
interface SentenceCheck {
  String name();

  @Nullable
  Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input);

  /**
   * @param reason 사유 코드
   * @param detail 걸린 숫자·표현
   */
  record Failure(String reason, String detail) {}
}
