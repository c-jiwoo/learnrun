package com.learnrun.feedback.weekly.notify;

/**
 * 주간 리포트 알림 발송 port(research R12). {@code learnrun.push.provider=fcm}이고 credential이 있으면 FCM으로, 아니면
 * 로그로만 남긴다({@code WeeklyReportPushConfig}). 알림 상태를 저장한 트랜잭션이 커밋된 뒤에 부른다. 구현은 실패해도 예외를 던지지 않는다.
 */
public interface WeeklyReportPushPublisher {
  void publish(WeeklyReportPushMessage message);
}
