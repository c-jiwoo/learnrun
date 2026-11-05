package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import org.springframework.lang.Nullable;

/** 세 칸 사이를 함께 보는 검사 하나(018 research R2 8~10단계). 통과하면 null을 돌려준다. */
interface SectionCheck {
  String name();

  @Nullable
  SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input);
}
