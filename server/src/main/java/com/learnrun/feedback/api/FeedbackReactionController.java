package com.learnrun.feedback.api;

import com.learnrun.auth.AuthenticatedUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 결과 화면의 반응만 받는다. 입력 요약·문장 생성이나 기록 상세 열람은 이 API의 책임이 아니다. */
@RestController
@RequestMapping("/api/v1/me/runs/{runId}/feedback/reaction")
@RequiredArgsConstructor
public class FeedbackReactionController {
  private final FeedbackReactionService reactions;

  @PutMapping
  public FeedbackReactionService.ReactionView put(
      @AuthenticationPrincipal AuthenticatedUser user,
      @PathVariable("runId") UUID runId,
      @RequestBody FeedbackReactionService.ReactionPut input) {
    return reactions.put(user.userId(), runId, input);
  }
}
