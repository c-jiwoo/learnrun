package com.learnrun.friends.notify;

/**
 * 친구 push 발송 port(research R3). 호출한 쪽은 트랜잭션 커밋 뒤에 부른다. 구현은 실패해도 예외를 던지지 않고 로그만 남긴다. push는
 * best-effort이고 원래 요청은 이미 성공했기 때문이다.
 *
 * <p>012 push 기반이 들어오기 전에는 {@link LoggingFriendPushPublisher}가 쓰인다. FCM 구현은 014 Phase 6에서 더한다.
 */
public interface FriendPushPublisher {
  void publish(FriendPushMessage message);

  /** 실제로 기기에 보내는 구현이면 true. 로그로만 남기는 구현은 false라 운영자 화면이 "서버 푸시 꺼짐"을 알린다(019 FR-026·FR-027). */
  default boolean delivers() {
    return true;
  }
}
