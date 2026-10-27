package com.learnrun.friends.push;

import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.friends.notify.FriendPushPublisher;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;

/**
 * {@code learnrun.friends.push.provider=fcm}일 때의 친구 push 구현(T073). 요청·수락 push는 API 요청 쓰레드의 커밋 뒤에
 * 불리므로, FCM 재시도 대기로 응답이 늦어지지 않게 {@code friendPushExecutor}에서 보낸다. 실패해도 예외를 던지지 않는다.
 */
@Slf4j
public class FcmFriendPushPublisher implements FriendPushPublisher {
  private final FcmSender sender;
  private final Executor executor;

  public FcmFriendPushPublisher(FcmSender sender, Executor executor) {
    this.sender = sender;
    this.executor = executor;
  }

  @Override
  public void publish(FriendPushMessage message) {
    try {
      executor.execute(
          () -> {
            try {
              sender.send(message);
            } catch (RuntimeException e) {
              log.warn("friend push 실패 {} error={}", message, e.getClass().getSimpleName());
            }
          });
    } catch (RuntimeException e) {
      // executor 큐가 넘치면 그 알림은 버린다(FriendPushExecutorConfig).
      log.warn("friend push 버림 {} error={}", message, e.getClass().getSimpleName());
    }
  }
}
