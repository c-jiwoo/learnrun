package com.learnrun.friends.request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.friends.FriendsApiTestSupport;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T019: 친구 요청 흐름(data-model 3절, research R7·R8). 보낸 사람이 보는 결과는 R8 표뿐이고, 거절·받은 요청에서의 차단은 만료 전까지 대기
 * 중과 똑같이 보인다. 요청·수락 때만 push가 나가고 거절·삭제·차단 때는 나가지 않는다.
 */
class FriendRequestFlowIntegrationTest extends FriendsApiTestSupport {
  @Autowired FriendRequestExpiryJob expiryJob;

  @Test
  void 요청_응답_표의_모든_행() {
    TestAccount me = createAccount();
    TestAccount friend = createAccount();
    TestAccount blockedByMe = createAccount();
    TestAccount pending = createAccount();
    befriend(me, friend);
    requestTo(blockedByMe, me);
    block(me, blockedByMe.userId());
    requestTo(me, pending);

    assertError(request(me, "ZZZZZZZZ"), 404, "FRIEND_CODE_NOT_FOUND");
    assertError(request(me, codeOf(me)), 422, "OWN_FRIEND_CODE");
    assertError(request(me, codeOf(friend)), 409, "ALREADY_FRIENDS");
    assertError(request(me, codeOf(pending)), 409, "FRIEND_REQUEST_ALREADY_SENT");
    assertError(request(me, codeOf(blockedByMe)), 422, "PEER_BLOCKED_BY_ME");
    assertError(request(me, "zzz"), 400, "VALIDATION_FAILED");

    TestAccount blocker = createAccount();
    requestTo(me, blocker);
    UUID mine = UUID.fromString(ids(home(blocker).path("incoming"), "requestId").get(0));
    block(blocker, me.userId());
    // 받은 요청에서 차단당해도 만료 전에는 거절과 똑같이 "이미 요청을 보냈어요"다.
    assertError(request(me, codeOf(blocker)), 409, "FRIEND_REQUEST_ALREADY_SENT");
    expire(mine);
    assertError(request(me, codeOf(blocker)), 403, "FRIEND_REQUEST_NOT_ALLOWED");
  }

  @Test
  void 거절해도_보낸_사람의_보낸_요청에_남고_다시_보내면_409이며_만료_뒤에는_다시_보낼_수_있다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    UUID requestId = requestTo(a, b);
    assertEquals(204, reject(b, requestId).getResponse().getStatus());

    assertEquals(List.of(requestId.toString()), ids(home(a).path("outgoing"), "requestId"));
    assertEquals(List.of(), ids(home(b).path("incoming"), "requestId"));
    assertError(request(a, codeOf(b)), 409, "FRIEND_REQUEST_ALREADY_SENT");
    assertEquals(204, reject(b, requestId).getResponse().getStatus(), "다시 거절해도 204");

    expire(requestId);
    assertEquals(List.of(), ids(home(a).path("outgoing"), "requestId"));
    MvcResult again = request(a, codeOf(b));
    assertEquals(201, again.getResponse().getStatus(), body(again));
    assertEquals("REQUESTED", json(again).path("result").asText());
  }

  @Test
  void 받은_요청에서_차단해도_보낸_사람_화면은_거절과_같다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    TestAccount c = createAccount();
    UUID rejected = requestTo(a, b);
    reject(b, rejected);
    UUID blocked = requestTo(a, c);
    block(c, a.userId());

    JsonNode outgoing = home(a).path("outgoing");
    assertEquals(2, outgoing.size());
    assertTrue(
        ids(outgoing, "requestId").containsAll(List.of(rejected.toString(), blocked.toString())));
    assertError(request(a, codeOf(b)), 409, "FRIEND_REQUEST_ALREADY_SENT");
    assertError(request(a, codeOf(c)), 409, "FRIEND_REQUEST_ALREADY_SENT");
  }

  @Test
  void 거절한_쪽이_먼저_요청하는_것은_막지_않는다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    UUID fromA = requestTo(a, b);
    reject(b, fromA);

    MvcResult fromB = request(b, codeOf(a));

    assertEquals(201, fromB.getResponse().getStatus(), body(fromB));
    assertEquals("REQUESTED", json(fromB).path("result").asText(), "거절한 요청은 맞요청이 아니다");
    assertEquals(1, home(a).path("incoming").size());
  }

  @Test
  void 맞요청은_수락으로_처리하고_상대에게_수락_push를_보낸다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    requestTo(a, b);
    pushes().clear();

    MvcResult fromB = request(b, codeOf(a));

    assertEquals(201, fromB.getResponse().getStatus());
    assertEquals("BECAME_FRIENDS", json(fromB).path("result").asText());
    assertEquals(a.userId().toString(), json(fromB).path("friend").path("peerId").asText());
    assertEquals(List.of("FRIEND_REQUEST_ACCEPTED"), pushTypes());
    assertEquals(a.userId(), pushes().sent().get(0).message().recipientId());
    assertEquals(1, home(a).path("friends").size());
  }

  @Test
  void 수락은_친구를_돌려주고_다시_수락해도_같으며_요청한_사람에게_push를_보낸다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    UUID requestId = requestTo(a, b);
    assertEquals(List.of("FRIEND_REQUEST_RECEIVED"), pushTypes());
    assertEquals(b.userId(), pushes().sent().get(0).message().recipientId());

    MvcResult accepted = accept(b, requestId);
    MvcResult again = accept(b, requestId);

    assertEquals(200, accepted.getResponse().getStatus(), body(accepted));
    assertEquals(200, again.getResponse().getStatus());
    assertEquals(json(accepted), json(again));
    assertEquals(a.userId().toString(), json(accepted).path("peerId").asText());
    assertEquals(List.of("FRIEND_REQUEST_RECEIVED", "FRIEND_REQUEST_ACCEPTED"), pushTypes());
    assertEquals(List.of(b.userId().toString()), ids(home(a).path("friends"), "peerId"));
    assertEquals(List.of(), ids(home(a).path("outgoing"), "requestId"));
  }

  @Test
  void 거절_삭제_차단은_push를_보내지_않는다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    TestAccount c = createAccount();
    UUID toB = requestTo(a, b);
    befriend(a, c);
    pushes().clear();

    reject(b, toB);
    removeFriend(a, c.userId());
    befriend(a, c);
    pushes().clear();
    block(a, c.userId());

    assertEquals(List.of(), pushTypes());
  }

  @Test
  void 받지_않은_요청이나_만료된_요청은_수락할_수_없다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    TestAccount c = createAccount();
    UUID requestId = requestTo(a, b);

    assertError(accept(c, requestId), 404, "FRIEND_REQUEST_NOT_FOUND");
    assertError(accept(a, requestId), 404, "FRIEND_REQUEST_NOT_FOUND");
    assertError(reject(c, requestId), 404, "FRIEND_REQUEST_NOT_FOUND");
    expire(requestId);
    assertError(accept(b, requestId), 404, "FRIEND_REQUEST_NOT_FOUND");
  }

  @Test
  void 코드를_다시_만들면_이전_코드는_찾을_수_없다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    String old = codeOf(b);

    MvcResult reissued =
        send(b, MockMvcRequestBuilders.post(API + "/friend-code:reissue"), null, 200);
    String fresh = json(reissued).path("code").asText();

    assertTrue(!fresh.equals(old));
    assertEquals(fresh, codeOf(b));
    assertTrue(json(reissued).path("shareUrl").asText().endsWith("/f/" + fresh));
    assertError(request(a, old), 404, "FRIEND_CODE_NOT_FOUND");
    assertEquals(201, request(a, fresh.toLowerCase()).getResponse().getStatus());
  }

  @Test
  void 처음_조회할_때_코드를_발급하고_계속_같은_코드를_준다() {
    TestAccount a = createAccount();

    JsonNode first = home(a);
    JsonNode second = home(a);

    assertEquals(first.path("code"), second.path("code"));
    assertTrue(first.path("code").path("code").asText().matches("^[2-9A-HJKMNP-Z]{8}$"));
    assertEquals(50, first.path("friendLimit").asInt());
  }

  @Test
  void 정리_job은_만료_뒤_30일_지난_끝난_요청만_지우고_수락된_요청은_남긴다() {
    TestAccount a = createAccount();
    UUID old = requestTo(a, createAccount());
    UUID recent = requestTo(a, createAccount());
    UUID accepted = requestTo(createAccount(), a);
    accept(a, accepted);
    jdbc.update(
        "UPDATE friend_requests SET created_at = ?, expires_at = ? WHERE id IN (?, ?)",
        Instant.now().minusSeconds(70L * 24 * 3600).atOffset(ZoneOffset.UTC),
        Instant.now().minusSeconds(40L * 24 * 3600).atOffset(ZoneOffset.UTC),
        old,
        accepted);
    expire(recent);

    expiryJob.run();

    assertEquals(0, rows(old));
    assertEquals(
        "EXPIRED",
        jdbc.queryForObject(
            "SELECT status FROM friend_requests WHERE id = ?", String.class, recent));
    assertEquals(1, rows(accepted));
  }

  private int rows(UUID requestId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM friend_requests WHERE id = ?", Integer.class, requestId);
  }

  private void assertError(MvcResult result, int status, String code) {
    assertEquals(status, result.getResponse().getStatus(), body(result));
    assertEquals(code, errorCode(result), body(result));
  }

  // 요청 만료 시각을 지금보다 앞으로 옮긴다(30일 경과를 흉내 낸다).
  private void expire(UUID requestId) {
    jdbc.update(
        "UPDATE friend_requests SET created_at = ?, expires_at = ? WHERE id = ?",
        Instant.now().minusSeconds(31L * 24 * 3600).atOffset(ZoneOffset.UTC),
        Instant.now().minusSeconds(60).atOffset(ZoneOffset.UTC),
        requestId);
  }
}
