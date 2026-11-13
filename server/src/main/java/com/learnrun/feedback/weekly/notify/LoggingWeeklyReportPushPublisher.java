package com.learnrun.feedback.weekly.notify;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/**
 * FCM을 쓸 수 없을 때의 구현. 보내지 않고 로그와 메모리에만 남긴다(014 {@code LoggingFriendPushPublisher}와 같은 취지). 테스트는
 * {@link #sent()}로 보낸 메시지와 data를 본다. 메모리는 최근 {@value #KEEP}건만 둔다.
 */
@Slf4j
public class LoggingWeeklyReportPushPublisher implements WeeklyReportPushPublisher {
  static final int KEEP = 200;

  private final Clock clock;
  private final Deque<Sent> sent = new ArrayDeque<>();

  public LoggingWeeklyReportPushPublisher(Clock clock) {
    this.clock = clock;
  }

  /** 보낸 메시지와 그때 만든 FCM data. */
  public record Sent(WeeklyReportPushMessage message, Map<String, String> data) {}

  @Override
  public void publish(WeeklyReportPushMessage message) {
    Map<String, String> data = message.data(clock.instant());
    synchronized (sent) {
      sent.addLast(new Sent(message, data));
      while (sent.size() > KEEP) {
        sent.removeFirst();
      }
    }
    log.info("weekly push(log only) {}", message);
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
