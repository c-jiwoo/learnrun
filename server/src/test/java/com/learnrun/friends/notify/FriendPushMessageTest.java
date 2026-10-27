package com.learnrun.friends.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * T045: data map에는 계약의 key만 들어가고, collapse key에 userId 원문이 없으며, ttl·priority가
 * 계약대로다(contracts/fcm-messages.md).
 */
class FriendPushMessageTest {
  private static final Instant SENT_AT = Instant.parse("2026-10-27T09:00:00Z");
  private static final Set<String> ALLOWED =
      Set.of("schema", "type", "sentAt", "accountHint", "phraseKey", "nickname", "minutes");

  private final UUID recipient = UUID.randomUUID();
  private final UUID runner = UUID.randomUUID();

  @Test
  void 모든_type의_data는_허용한_key만_담고_high_priority다() {
    List<FriendPushMessage> messages =
        List.of(
            FriendPushMessage.runFinished(recipient, "hint", runner, "민지", 32, true),
            FriendPushMessage.requestReceived(recipient, "hint", "서준"),
            FriendPushMessage.requestAccepted(recipient, "hint", "서준"));

    for (FriendPushMessage message : messages) {
      var data = message.data(SENT_AT);
      assertTrue(ALLOWED.containsAll(data.keySet()), data.keySet().toString());
      assertFalse(data.containsValue(recipient.toString()));
      assertFalse(data.containsValue(runner.toString()));
      assertEquals("high", message.priority());
    }
  }

  @Test
  void 달리기_알림_collapse_key는_달린_사람마다_같고_userId_원문이_없다() {
    FriendPushMessage first =
        FriendPushMessage.runFinished(recipient, "hint", runner, "민지", 32, true);
    FriendPushMessage again =
        FriendPushMessage.runFinished(recipient, "hint", runner, "민지", 40, false);
    FriendPushMessage other =
        FriendPushMessage.runFinished(recipient, "hint", UUID.randomUUID(), "서준", 32, true);

    assertEquals(first.collapseKey(), again.collapseKey());
    assertNotEquals(first.collapseKey(), other.collapseKey());
    assertFalse(first.collapseKey().contains(runner.toString()));
    assertFalse(first.collapseKey().contains(runner.toString().replace("-", "")));
    assertEquals(Duration.ofHours(6), first.ttl());
  }

  @Test
  void 요청_알림은_분이_없고_ttl은_하루다() {
    FriendPushMessage received = FriendPushMessage.requestReceived(recipient, "hint", "서준");

    assertFalse(received.data(SENT_AT).containsKey("minutes"));
    assertEquals(Duration.ofDays(1), received.ttl());
  }
}
