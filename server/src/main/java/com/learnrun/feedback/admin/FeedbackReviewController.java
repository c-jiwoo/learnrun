package com.learnrun.feedback.admin;

import com.learnrun.admin.auth.AuthenticatedOperator;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 운영자에게는 표본용 식별자만 공개한다. 사용자·run 대응표는 서비스 내부에서만 다룬다. */
@RestController
@RequestMapping("/api/v1/admin/feedback")
@RequiredArgsConstructor
public class FeedbackReviewController {
  private final FeedbackReviewService reviews;

  @PostMapping("/samples")
  @ResponseStatus(HttpStatus.CREATED)
  public FeedbackReviewService.ReviewSample draw(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @RequestBody FeedbackReviewService.SampleRequest input) {
    return reviews.draw(input, operator.subjectHash());
  }

  @PutMapping("/review-items/{reviewItemId}")
  public FeedbackReviewService.ReviewItem judge(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable("reviewItemId") UUID itemId,
      @RequestBody FeedbackReviewService.ReviewJudgement input) {
    return reviews.judge(itemId, input, operator.subjectHash());
  }
}
