package com.learnrun.friends.notify;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 요청·수락 push를 트랜잭션이 커밋된 뒤에만 보낸다(T029). 서비스는 트랜잭션 안에서 {@link #enqueue}만 부르고, 롤백되면 아무것도 나가지 않는다.
 * push는 best-effort라 보내다 실패해도 원래 요청 결과는 바뀌지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FriendPushAfterCommit {
  private final ApplicationEventPublisher events;
  private final FriendPushPublisher publisher;

  /** 커밋 뒤 보낼 메시지. */
  public record Queued(FriendPushMessage message) {}

  public void enqueue(FriendPushMessage message) {
    events.publishEvent(new Queued(message));
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onCommitted(Queued queued) {
    try {
      publisher.publish(queued.message());
    } catch (RuntimeException e) {
      log.warn("friend push 실패 {} error={}", queued.message(), e.getClass().getSimpleName());
    }
  }
}
