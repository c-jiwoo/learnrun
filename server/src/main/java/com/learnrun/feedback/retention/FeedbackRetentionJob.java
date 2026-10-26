package com.learnrun.feedback.retention;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매시 운영 기록 정리(research R12). 지금은 동의 철회 이벤트를 놓친 요청을 다시 훑는다. 90일 보관 기간 정리는 US4(T061)가 더한다. 실행할 때마다 밀린
 * 철회 정리 지표를 한 줄 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackRetentionJob {
  private final FeedbackPurgeService purge;

  @Scheduled(cron = "${learnrun.feedback.retention.cron:0 0 * * * *}", zone = "UTC")
  public void run() {
    FeedbackPurgeService.Backlog before = purge.withdrawnBacklog();
    int withdrawn = purge.purgeWithdrawn();
    log.info(
        "feedback retention withdrawnBacklog={} oldestWithdrawnAt={} purgedWithdrawn={}",
        before.requests(),
        before.oldestWithdrawnAt(),
        withdrawn);
  }
}
