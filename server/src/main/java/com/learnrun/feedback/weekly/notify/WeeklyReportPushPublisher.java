package com.learnrun.feedback.weekly.notify;

/**
 * 주간 리포트 알림 발송 port(research R12). 014 친구 push와 같은 조건({@code learnrun.friends.push.provider=fcm}이고
 * credential이 있음)이면 FCM으로, 아니면 로그로만 남긴다({@code FriendPushConfig}). 알림 상태를 저장한 트랜잭션이 커밋된 뒤에 부른다. 구현은
 * 실패해도 예외를 던지지 않는다.
 */
public interface WeeklyReportPushPublisher {
  void publish(WeeklyReportPushMessage message);
}
