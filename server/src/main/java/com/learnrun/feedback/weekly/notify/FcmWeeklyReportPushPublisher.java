package com.learnrun.feedback.weekly.notify;

import com.learnrun.friends.push.FcmSender;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;

/**
 * FCM 주간 리포트 알림(research R12). FCM 재시도 대기로 notifier tick이 늦어지지 않게 014 {@code friendPushExecutor}에서
 * 보낸다. 실패해도 예외를 던지지 않는다.
 */
@Slf4j
public class FcmWeeklyReportPushPublisher implements WeeklyReportPushPublisher {
  private final FcmSender sender;
  private final Executor executor;

  public FcmWeeklyReportPushPublisher(FcmSender sender, Executor executor) {
    this.sender = sender;
    this.executor = executor;
  }

  @Override
  public void publish(WeeklyReportPushMessage message) {
    try {
      executor.execute(
          () -> {
            try {
              sender.send(message);
            } catch (RuntimeException e) {
              log.warn("weekly push 실패 {} error={}", message, e.getClass().getSimpleName());
            }
          });
    } catch (RuntimeException e) {
      log.warn("weekly push 버림 {} error={}", message, e.getClass().getSimpleName());
    }
  }
}
