package com.learnrun.friends.notify;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/**
 * 실제로 보내지 않고 로그와 메모리에만 남기는 구현(012 research R13 {@code push.provider=log}와 같은 취지). 로그에는
 * type·phraseKey와 해시만 남기고 닉네임은 남기지 않는다. 테스트는 {@link #sent()}로 보낸 메시지와 data를 확인한다. 메모리는 최근 {@value
 * #KEEP}건만 둔다.
 */
@Slf4j
public class LoggingFriendPushPublisher implements FriendPushPublisher {
  static final int KEEP = 200;

  private final Clock clock;
  private final Deque<Sent> sent = new ArrayDeque<>();

  public LoggingFriendPushPublisher(Clock clock) {
    this.clock = clock;
  }

  /** 보낸 메시지와 그때 만든 FCM data. */
  public record Sent(FriendPushMessage message, Map<String, String> data) {}

  @Override
  public void publish(FriendPushMessage message) {
    Map<String, String> data = message.data(clock.instant());
    synchronized (sent) {
      sent.addLast(new Sent(message, data));
      while (sent.size() > KEEP) {
        sent.removeFirst();
      }
    }
    log.info("friend push(log only) {}", message);
  }

  @Override
  public boolean delivers() {
    return false;
  }

  public List<Sent> sent() {
    synchronized (sent) {
      return List.copyOf(sent);
    }
  }

  public void clear() {
    synchronized (sent) {
      sent.clear();
    }
  }
}
