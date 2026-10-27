package com.learnrun.feedback.api;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.feedback.application.FeedbackRequestService;
import com.learnrun.feedback.application.FeedbackResultRepository;
import com.learnrun.shared.error.ApiException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 010 앱 endpoint(contracts/openapi.yaml). 응답에 입력 요약을 넣지 않는다. 다른 계정 run은 없는 run처럼 다룬다. */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class FeedbackController {
  private final FeedbackResultRepository results;
  private final FeedbackRequestService requests;
  private final FeedbackQueryService queries;

  /** 결과 화면이 떠 있는 동안 1초 간격으로 부른다. 요청 행이 없으면(run 미반영 포함) 404. 조회는 요청을 만들지 않는다. */
  @GetMapping("/runs/{runId}/feedback")
  public FeedbackView get(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("runId") UUID runId) {
    return results
        .findById(runId)
        .filter(result -> result.getUserId().equals(user.userId()))
        .map(FeedbackView::of)
        .orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, "FEEDBACK_NOT_FOUND", "피드백이 아직 없어요."));
  }

  /** 서버 trigger가 빠졌을 때만 쓰는 멱등 보강. 몇 번 불러도 요청은 runId당 하나다. */
  @PostMapping("/runs/{runId}/feedback")
  public ResponseEntity<FeedbackView> ensure(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("runId") UUID runId) {
    FeedbackRequestService.Ensured ensured = requests.ensure(user.userId(), runId);
    return switch (ensured.outcome()) {
      case CREATED -> ResponseEntity.status(HttpStatus.ACCEPTED).body(view(ensured));
      case EXISTING -> ResponseEntity.ok(view(ensured));
      case RUN_NOT_FOUND ->
          throw new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "기록을 찾을 수 없어요.");
      case REPORT_NOT_SYNCED ->
          throw new ApiException(HttpStatus.CONFLICT, "REPORT_NOT_SYNCED", "달리기 결과가 아직 서버에 없어요.");
      case NOT_APPLICABLE ->
          throw new ApiException(
              HttpStatus.UNPROCESSABLE_ENTITY, "NOT_APPLICABLE", "이 기록에는 AI 피드백을 만들지 않아요.");
    };
  }

  @GetMapping("/feedback")
  public FeedbackQueryService.FeedbackPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    return queries.page(user.userId(), cursor, limit);
  }

  private static FeedbackView view(FeedbackRequestService.Ensured ensured) {
    if (ensured.result() == null) {
      throw new IllegalStateException("결과 행이 없다");
    }
    return FeedbackView.of(ensured.result());
  }
}
