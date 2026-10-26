package com.learnrun.friends.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 014 T015: 로그 구현은 보내지 않고 data를 남기며, data·로그에 허용한 값만 들어간다(contracts/fcm-messages.md). */
class LoggingFriendPushPublisherTest {
  private static final Instant NOW = Instant.parse("2026-10-26T09:12:00Z");
  private final UUID recipient = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000001");
  private final UUID runner = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000002");
  private final LoggingFriendPushPublisher publisher =
      new LoggingFriendPushPublisher(Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void 달리기_알림은_허용한_key만_담고_collapse에_userId_원문이_없다() {
    publisher.publish(
        FriendPushMessage.runFinished(recipient, "9c1e0b7a42d3f6e8", runner, "민지", 32, true));

    LoggingFriendPushPublisher.Sent sent = publisher.sent().getFirst();
    assertEquals(
        Map.of(
            "schema", "1",
            "type", "FRIEND_RUN_FINISHED",
            "sentAt", "2026-10-26T09:12:00Z",
            "accountHint", "9c1e0b7a42d3f6e8",
            "phraseKey", "friend.run_finished.today",
            "nickname", "민지",
            "minutes", "32"),
        sent.data());
    assertTrue(sent.message().collapseKey().startsWith("friend_run_"));
    assertFalse(sent.message().collapseKey().contains(runner.toString()));
    assertEquals(Duration.ofHours(6), sent.message().ttl());
    assertEquals("high", sent.message().priority());
  }

  @Test
  void 날짜가_바뀐_반영은_오늘_없는_문구_key를_쓴다() {
    publisher.publish(FriendPushMessage.runFinished(recipient, "hint", runner, "민지", 5, false));

    assertEquals("friend.run_finished", publisher.sent().getFirst().data().get("phraseKey"));
  }

  @Test
  void 요청_알림에는_분이_없고_collapse_ttl이_계약대로다() {
    publisher.publish(FriendPushMessage.requestReceived(recipient, "hint", "서준"));
    publisher.publish(FriendPushMessage.requestAccepted(recipient, "hint", "서준"));

    var received = publisher.sent().get(0);
    var accepted = publisher.sent().get(1);
    assertFalse(received.data().containsKey("minutes"));
    assertEquals("friend.request_received", received.data().get("phraseKey"));
    assertEquals("friend_request", received.message().collapseKey());
    assertEquals("FRIEND_REQUEST_ACCEPTED", accepted.data().get("type"));
    assertEquals("friend_accepted", accepted.message().collapseKey());
    assertEquals(Duration.ofDays(1), accepted.message().ttl());
  }

  @Test
  void 로그_문자열에는_닉네임_accountHint_받는_사람_id가_없다() {
    String text =
        FriendPushMessage.runFinished(recipient, "9c1e0b7a42d3f6e8", runner, "민지", 32, true)
            .toString();

    assertFalse(text.contains("민지"));
    assertFalse(text.contains("9c1e0b7a42d3f6e8"));
    assertFalse(text.contains(recipient.toString()));
  }

  @Test
  void 메모리는_최근_기록만_남기고_비울_수_있다() {
    for (int i = 0; i < LoggingFriendPushPublisher.KEEP + 5; i++) {
      publisher.publish(FriendPushMessage.requestReceived(recipient, "hint", "n" + i));
    }

    assertEquals(LoggingFriendPushPublisher.KEEP, publisher.sent().size());
    assertEquals("n5", publisher.sent().getFirst().message().nickname());
    publisher.clear();
    assertTrue(publisher.sent().isEmpty());
  }
}
