package com.learnrun.feedback.weekly.notify;

/**
 * 주간 리포트 알림 발송 port(research R12). {@code learnrun.push.provider=fcm}이고 credential이 있으면 FCM으로, 아니면
 * 로그로만 남긴다({@code WeeklyReportPushConfig}). 알림 상태를 저장한 트랜잭션이 커밋된 뒤에 부른다. 구현은 실패해도 예외를 던지지 않는다.
 */
public interface WeeklyReportPushPublisher {
  void publish(WeeklyReportPushMessage message);

  /** 실제로 기기에 보내는 구현이면 true. 로그로만 남기는 구현은 false라 운영자 화면이 "서버 푸시 꺼짐"을 알린다(019 FR-026·FR-027). */
  default boolean delivers() {
    return true;
  }
}
