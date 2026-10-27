package com.learnrun.friends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.event.AccountDeletionRequested;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T022: 계정 삭제 요청 뒤에는 상대의 친구 목록·요청·차단 목록에서 바로 사라지고 그 코드로는 찾을 수 없다(research R11). 요청은 24시간 20건, 없는 코드
 * 조회는 1시간 10건까지이고 넘으면 429와 Retry-After다(research R12).
 */
class FriendAccountDeletionAndRateLimitTest extends FriendsApiTestSupport {
  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate transactions;

  @Test
  void 삭제를_요청한_계정은_상대의_목록_요청_차단_목록에서_바로_사라진다() {
    TestAccount leaving = createAccount();
    TestAccount friend = createAccount();
    TestAccount incomingTo = createAccount();
    TestAccount blocker = createAccount();
    befriend(leaving, friend);
    requestTo(leaving, incomingTo);
    requestTo(leaving, blocker);
    block(blocker, leaving.userId());
    String code = codeOf(leaving);

    requestDeletion(leaving);

    assertEquals(List.of(), ids(home(friend).path("friends"), "peerId"));
    assertEquals(List.of(), ids(home(incomingTo).path("incoming"), "requestId"));
    assertEquals(List.of(), ids(blocks(blocker).path("blocks"), "peerId"));
    MvcResult lookup = request(friend, code);
    assertEquals(404, lookup.getResponse().getStatus());
    assertEquals("FRIEND_CODE_NOT_FOUND", errorCode(lookup));
    assertEquals(0, count("friendships", "user_a = ? OR user_b = ?", leaving.userId()));
    assertEquals(
        0, count("friend_requests", "requester_id = ? OR addressee_id = ?", leaving.userId()));
    assertEquals(0, count("friend_blocks", "blocker_id = ? OR blocked_id = ?", leaving.userId()));
    assertEquals(0, count("friend_codes", "user_id = ? OR user_id = ?", leaving.userId()));
  }

  @Test
  void 이벤트_처리_전이라도_삭제_대기_계정의_코드는_찾을_수_없다() {
    TestAccount leaving = createAccount();
    TestAccount other = createAccount();
    String code = codeOf(leaving);
    markDeletionPending(leaving);

    MvcResult lookup = request(other, code);

    assertEquals(404, lookup.getResponse().getStatus());
    assertEquals("FRIEND_CODE_NOT_FOUND", errorCode(lookup));
  }

  @Test
  void 하루_21번째_요청은_429와_Retry_After다() {
    TestAccount me = createAccount();
    Instant now = Instant.now();
    for (int i = 0; i < 20; i++) {
      TestAccount peer = createAccount();
      jdbc.update(
          """
          INSERT INTO friend_requests (id, requester_id, addressee_id, status, created_at, expires_at, responded_at)
          VALUES (?, ?, ?, 'CANCELLED', ?, ?, ?)""",
          UUID.randomUUID(),
          me.userId(),
          peer.userId(),
          now.minusSeconds(3600).atOffset(ZoneOffset.UTC),
          now.plusSeconds(3600).atOffset(ZoneOffset.UTC),
          now.minusSeconds(3600).atOffset(ZoneOffset.UTC));
    }
    MvcResult limited = request(me, codeOf(createAccount()));

    assertEquals(429, limited.getResponse().getStatus(), body(limited));
    assertEquals("RATE_LIMITED", errorCode(limited));
    String retryAfter = limited.getResponse().getHeader("Retry-After");
    assertNotNull(retryAfter);
    long seconds = Long.parseLong(retryAfter);
    assertTrue(seconds > 22 * 3600 && seconds <= 23 * 3600, retryAfter);
  }

  @Test
  void 한_시간에_없는_코드를_10번_찾으면_11번째는_429다() {
    TestAccount me = createAccount();
    for (int i = 0; i < 10; i++) {
      assertEquals(404, request(me, "ZZZZZZZZ").getResponse().getStatus());
    }

    MvcResult limited = request(me, codeOf(createAccount()));

    assertEquals(429, limited.getResponse().getStatus());
    assertEquals("RATE_LIMITED", errorCode(limited));
    assertNotNull(limited.getResponse().getHeader("Retry-After"));
    assertEquals(400, request(me, "zz").getResponse().getStatus(), "형식 오류는 횟수에 넣지 않고 먼저 막는다");
  }

  private void requestDeletion(TestAccount account) {
    transactions.executeWithoutResult(
        status -> {
          markDeletionPending(account);
          events.publishEvent(new AccountDeletionRequested(this, account.userId(), Instant.now()));
        });
  }

  private void markDeletionPending(TestAccount account) {
    jdbc.update(
        """
        UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),
            purge_at = now() + interval '30 days'
        WHERE id = ?""",
        account.userId());
  }

  private int count(String table, String where, UUID userId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE " + where, Integer.class, userId, userId);
  }
}
