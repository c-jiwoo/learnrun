package com.learnrun.feedback.retention;

import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.weekly.retention.WeeklyReportPurgeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매시 운영 기록 정리(research R12). 놓친 철회 정리와 설정된 보관 기간 정리를 실행하고 처리 수를 남긴다. 018 주간 리포트 요청에도 같은 보관 기간 정리와
 * 놓친 철회 정리를 적용한다(018 FR-034).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackRetentionJob {
  private final FeedbackPurgeService purge;
  private final FeedbackProperties properties;
  private final WeeklyReportPurgeService weeklyPurge;

  @Scheduled(cron = "${learnrun.feedback.retention.cron:0 0 * * * *}", zone = "UTC")
  public void run() {
    FeedbackPurgeService.Backlog before = purge.withdrawnBacklog();
    int withdrawn = purge.purgeWithdrawn();
    int expired = purge.purgeExpired(properties.retention().period());
    int weeklyWithdrawn = weeklyPurge.purgeWithdrawn();
    int weeklyExpired = purge.purgeExpiredWeekly(properties.retention().period());
    log.info(
        "feedback retention withdrawnBacklog={} oldestWithdrawnAt={} purgedWithdrawn={} purgedExpired={} purgedWeeklyWithdrawn={} purgedWeeklyExpired={}",
        before.requests(),
        before.oldestWithdrawnAt(),
        withdrawn,
        expired,
        weeklyWithdrawn,
        weeklyExpired);
  }
}
