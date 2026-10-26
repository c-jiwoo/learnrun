package com.learnrun.friends.notify;

/**
 * 친구 push 발송 port(research R3). 호출한 쪽은 트랜잭션 커밋 뒤에 부른다. 구현은 실패해도 예외를 던지지 않고 로그만 남긴다. push는
 * best-effort이고 원래 요청은 이미 성공했기 때문이다.
 *
 * <p>012 push 기반이 들어오기 전에는 {@link LoggingFriendPushPublisher}가 쓰인다. FCM 구현은 014 Phase 6에서 더한다.
 */
public interface FriendPushPublisher {
  void publish(FriendPushMessage message);
}
