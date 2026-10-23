package com.learnrun.feedback.application;

import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 001 {@code RunAreaApplied(REPORT)}를 받아 피드백 요청을 만든다(T029, research R1). 001 이벤트 규칙대로 커밋 뒤에만 받으므로
 * run 동기화가 롤백되면 요청도 없다. 커밋과 이 처리 사이에 서버가 멈춰 요청이 빠지면 앱의 보강 요청이 같은 {@link
 * FeedbackRequestService#ensure}로 만든다. 실패해도 run 동기화 응답에는 영향을 주지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackTrigger {
  private final FeedbackRequestService requests;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onRunAreaApplied(RunAreaApplied event) {
    if (event.getSection() != RunSection.REPORT) {
      return;
    }
    try {
      requests.ensure(event.getUserId(), event.getRunId());
    } catch (RuntimeException e) {
      // 입력·응답 본문은 남기지 않는다. 앱 보강 요청이 다시 만든다.
      log.warn(
          "feedback request 생성 실패 runId={} error={}",
          event.getRunId(),
          e.getClass().getSimpleName());
    }
  }
}
