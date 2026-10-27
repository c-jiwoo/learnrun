package com.learnrun.friends.relation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.friends.FriendsApiTestSupport;
import com.learnrun.support.TestAccount;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T021: 차단·해제·삭제(data-model 4·5절, research R8). 차단하면 친구 관계를 지우고 대기 요청을 정리한다(내가 보낸 것은 취소, 상대가 보낸 것은
 * 거절). 친구도 요청자도 아닌 사람은 차단할 수 없고, 해제해도 관계는 되살아나지 않는다. 차단 목록은 본인만 본다.
 */
class FriendBlockIntegrationTest extends FriendsApiTestSupport {
  @Test
  void 친구를_차단하면_관계가_사라지고_대기_요청이_정리된다() {
    TestAccount me = createAccount();
    TestAccount friend = createAccount();
    befriend(me, friend);

    assertEquals(204, block(me, friend.userId()).getResponse().getStatus());

    assertEquals(List.of(), ids(home(me).path("friends"), "peerId"));
    assertEquals(List.of(), ids(home(friend).path("friends"), "peerId"), "상대 목록에서도 사라진다");
    assertEquals(List.of(friend.userId().toString()), ids(blocks(me).path("blocks"), "peerId"));
    assertEquals(204, block(me, friend.userId()).getResponse().getStatus(), "다시 차단해도 204");
  }

  @Test
  void 받은_요청을_보낸_사람을_차단하면_그_요청은_거절로_남는다() {
    TestAccount me = createAccount();
    TestAccount peer = createAccount();
    UUID incoming = requestTo(peer, me);

    assertEquals(204, block(me, peer.userId()).getResponse().getStatus());

    assertEquals("REJECTED", status(incoming));
    assertEquals(List.of(), ids(home(me).path("incoming"), "requestId"));
    assertEquals(
        List.of(incoming.toString()),
        ids(home(peer).path("outgoing"), "requestId"),
        "상대에게는 만료 전까지 그대로 보인다");
  }

  @Test
  void 차단하면_내가_그_사람에게_보낸_대기_요청은_취소된다() {
    TestAccount me = createAccount();
    TestAccount peer = createAccount();
    befriend(me, peer);
    // API로는 친구와 대기 요청이 함께 있을 수 없어, 정리 규칙만 보려고 행을 직접 넣는다.
    UUID mine = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO friend_requests (id, requester_id, addressee_id, status, created_at, expires_at)
        VALUES (?, ?, ?, 'PENDING', now(), now() + interval '30 days')""",
        mine,
        me.userId(),
        peer.userId());

    block(me, peer.userId());

    assertEquals("CANCELLED", status(mine));
    assertEquals(List.of(), ids(home(peer).path("incoming"), "requestId"));
  }

  @Test
  void 친구도_요청자도_아니면_404이고_자기_자신은_400이다() {
    TestAccount me = createAccount();
    TestAccount stranger = createAccount();

    MvcResult unknown = block(me, stranger.userId());
    assertEquals(404, unknown.getResponse().getStatus());
    assertEquals(404, block(me, UUID.randomUUID()).getResponse().getStatus());
    assertEquals(400, block(me, me.userId()).getResponse().getStatus());
    assertEquals(List.of(), ids(blocks(me).path("blocks"), "peerId"));
  }

  @Test
  void 해제해도_관계는_되살아나지_않고_다시_요청할_수_있다() {
    TestAccount me = createAccount();
    TestAccount peer = createAccount();
    befriend(me, peer);
    block(me, peer.userId());

    assertEquals(204, unblock(me, peer.userId()).getResponse().getStatus());
    assertEquals(204, unblock(me, peer.userId()).getResponse().getStatus(), "없어도 204");

    assertEquals(List.of(), ids(home(me).path("friends"), "peerId"));
    assertEquals(List.of(), ids(blocks(me).path("blocks"), "peerId"));
    assertEquals(201, request(peer, codeOf(me)).getResponse().getStatus());
  }

  @Test
  void 삭제하면_양쪽에서_사라지고_다시_요청할_수_있다() {
    TestAccount me = createAccount();
    TestAccount peer = createAccount();
    befriend(me, peer);

    assertEquals(204, removeFriend(me, peer.userId()).getResponse().getStatus());
    assertEquals(204, removeFriend(me, peer.userId()).getResponse().getStatus(), "친구가 아니어도 204");

    assertEquals(List.of(), ids(home(peer).path("friends"), "peerId"));
    assertEquals(201, request(peer, codeOf(me)).getResponse().getStatus());
  }

  @Test
  void 차단_목록은_차단한_사람만_본다() {
    TestAccount me = createAccount();
    TestAccount peer = createAccount();
    befriend(me, peer);
    block(me, peer.userId());

    assertEquals(1, blocks(me).path("blocks").size());
    assertEquals(0, blocks(peer).path("blocks").size());
  }

  private String status(UUID requestId) {
    return jdbc.queryForObject(
        "SELECT status FROM friend_requests WHERE id = ?", String.class, requestId);
  }
}
