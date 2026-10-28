package com.learnrun.friends.request;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.friends.FriendsApiTestSupport;
import com.learnrun.support.TestAccount;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T020: 맞요청이 동시에 와도 쌍 잠금으로 친구 행은 하나다(research R7). 상한 50은 친구 관계만 센다. 요청은 내 상한만, 수락은 양쪽 상한을 보고, 상대
 * 상한에 걸린 요청은 대기로 남는다.
 */
class FriendRequestConcurrencyTest extends FriendsApiTestSupport {
  @Test
  void 맞요청이_동시에_와도_친구는_한_행이다() throws Exception {
    for (int round = 0; round < 3; round++) {
      TestAccount a = createAccount();
      TestAccount b = createAccount();
      String codeA = codeOf(a);
      String codeB = codeOf(b);
      CountDownLatch start = new CountDownLatch(1);

      CompletableFuture<MvcResult> fromA =
          CompletableFuture.supplyAsync(() -> await(start, () -> request(a, codeB)));
      CompletableFuture<MvcResult> fromB =
          CompletableFuture.supplyAsync(() -> await(start, () -> request(b, codeA)));
      start.countDown();

      Set<String> results =
          Set.of(
              json(fromA.get()).path("result").asText(), json(fromB.get()).path("result").asText());
      assertEquals(Set.of("REQUESTED", "BECAME_FRIENDS"), results);
      assertEquals(1, friendshipRows(a.userId(), b.userId()));
      assertEquals(0, home(a).path("incoming").size() + home(a).path("outgoing").size());
    }
  }

  @Test
  void 친구_49명이면_요청하고_50명이면_막힌다() {
    TestAccount me = createAccount();
    TestAccount target = createAccount();
    fill(me, 49);

    assertEquals(201, request(me, codeOf(target)).getResponse().getStatus());

    insertFriendship(me.userId(), createAccount().userId());
    TestAccount another = createAccount();
    MvcResult blocked = request(me, codeOf(another));
    assertEquals(409, blocked.getResponse().getStatus());
    assertEquals("FRIEND_LIMIT_REACHED", errorCode(blocked));
    assertEquals(50, json(blocked).path("error").path("details").path("limit").asInt());
  }

  @Test
  void 수락할_때_내가_꽉_차면_내_상한이고_상대가_꽉_차면_상대_상한이며_요청은_대기로_남는다() {
    TestAccount me = createAccount();
    TestAccount requester = createAccount();
    UUID requestId = requestTo(requester, me);

    fill(requester, 50);
    MvcResult peerFull = accept(me, requestId);
    assertEquals(409, peerFull.getResponse().getStatus());
    assertEquals("PEER_FRIEND_LIMIT_REACHED", errorCode(peerFull));
    assertEquals(List.of(requestId.toString()), ids(home(me).path("incoming"), "requestId"));

    TestAccount other = createAccount();
    UUID second = requestTo(other, me);
    fill(me, 50);
    MvcResult mineFull = accept(me, second);
    assertEquals(409, mineFull.getResponse().getStatus());
    assertEquals("FRIEND_LIMIT_REACHED", errorCode(mineFull));
    assertEquals(2, home(me).path("incoming").size());
  }

  @Test
  void 받은_요청과_보낸_요청은_상한에_세지_않는다() {
    TestAccount me = createAccount();
    fill(me, 49);
    for (int i = 0; i < 3; i++) {
      requestTo(createAccount(), me);
      requestTo(me, createAccount());
    }
    TestAccount last = createAccount();

    assertEquals(201, request(me, codeOf(last)).getResponse().getStatus());
  }

  // me에게 친구를 count명 채운다.
  private List<TestAccount> fill(TestAccount me, int count) {
    List<TestAccount> friends = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      TestAccount friend = createAccount();
      insertFriendship(me.userId(), friend.userId());
      friends.add(friend);
    }
    return friends;
  }

  private int friendshipRows(UUID one, UUID other) {
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM friendships
        WHERE (user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?)""",
        Integer.class,
        one,
        other,
        other,
        one);
  }

  private static MvcResult await(
      CountDownLatch start, java.util.function.Supplier<MvcResult> call) {
    try {
      start.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
    return call.get();
  }
}
