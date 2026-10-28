package com.learnrun.friends;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.friends.notify.FriendPushPublisher;
import com.learnrun.friends.notify.LoggingFriendPushPublisher;
import com.learnrun.friends.ratelimit.FriendRequestRateLimiter;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 014 친구 API 테스트 공통. 응답은 014 계약(contracts/openapi.yaml)과 대조한다. push는 {@code push.provider=log}의
 * {@link LoggingFriendPushPublisher}에 남은 메시지로 확인한다.
 */
public abstract class FriendsApiTestSupport extends EmbeddedPostgresIntegrationTest {
  protected static final String API = "/api/v1/me";
  protected static final OpenApiContractValidator FRIENDS =
      OpenApiContractValidator.forSpec("014-friends");

  @Autowired protected FriendPushPublisher pushPublisher;
  @Autowired protected FriendRequestRateLimiter rateLimiter;

  @BeforeEach
  void resetFriendState() {
    pushes().clear();
    rateLimiter.clear();
  }

  protected LoggingFriendPushPublisher pushes() {
    return (LoggingFriendPushPublisher) pushPublisher;
  }

  protected List<String> pushTypes() {
    return pushes().sent().stream().map(sent -> sent.message().type().name()).toList();
  }

  /** 친구 화면 조회. 처음 부르면 코드가 발급된다. */
  protected JsonNode home(TestAccount account) {
    return json(send(account, MockMvcRequestBuilders.get(API + "/friends"), null, 200));
  }

  protected String codeOf(TestAccount account) {
    return home(account).path("code").path("code").asText();
  }

  protected MvcResult request(TestAccount account, String code) {
    return send(
        account, MockMvcRequestBuilders.post(API + "/friend-requests"), Map.of("code", code), -1);
  }

  /** {@code from}이 {@code to}에게 요청을 보내고 요청 id를 돌려준다. */
  protected UUID requestTo(TestAccount from, TestAccount to) {
    MvcResult result = request(from, codeOf(to));
    if (result.getResponse().getStatus() != 201) {
      throw new AssertionError(body(result));
    }
    return UUID.fromString(json(result).path("request").path("requestId").asText());
  }

  protected MvcResult accept(TestAccount account, UUID requestId) {
    return send(
        account,
        MockMvcRequestBuilders.post(API + "/friend-requests/" + requestId + ":accept"),
        null,
        -1);
  }

  protected MvcResult reject(TestAccount account, UUID requestId) {
    return send(
        account,
        MockMvcRequestBuilders.post(API + "/friend-requests/" + requestId + ":reject"),
        null,
        -1);
  }

  protected MvcResult block(TestAccount account, UUID peerId) {
    return send(
        account, MockMvcRequestBuilders.post(API + "/blocks"), Map.of("peerId", peerId), -1);
  }

  protected MvcResult unblock(TestAccount account, UUID peerId) {
    return send(account, MockMvcRequestBuilders.delete(API + "/blocks/" + peerId), null, -1);
  }

  protected MvcResult removeFriend(TestAccount account, UUID peerId) {
    return send(account, MockMvcRequestBuilders.delete(API + "/friends/" + peerId), null, -1);
  }

  protected JsonNode blocks(TestAccount account) {
    return json(send(account, MockMvcRequestBuilders.get(API + "/blocks"), null, 200));
  }

  /** 두 사람을 친구로 만든다. */
  protected void befriend(TestAccount one, TestAccount other) {
    UUID requestId = requestTo(one, other);
    MvcResult accepted = accept(other, requestId);
    if (accepted.getResponse().getStatus() != 200) {
      throw new AssertionError(body(accepted));
    }
  }

  /** API를 거치지 않고 친구 관계를 넣는다. 상한 경계처럼 많은 친구가 필요할 때 쓴다. */
  protected void insertFriendship(UUID one, UUID other) {
    UUID low = one.toString().compareTo(other.toString()) < 0 ? one : other;
    UUID high = low.equals(one) ? other : one;
    jdbc.update(
        "INSERT INTO friendships (user_a, user_b, created_at) VALUES (?, ?, ?)",
        low,
        high,
        Instant.now().atOffset(ZoneOffset.UTC));
  }

  protected List<String> ids(JsonNode array, String field) {
    return java.util.stream.StreamSupport.stream(array.spliterator(), false)
        .map(node -> node.path(field).asText())
        .toList();
  }

  protected String errorCode(MvcResult result) {
    return json(result).path("error").path("code").asText();
  }

  @SneakyThrows
  protected String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  protected JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  /** 보내고 014 계약과 대조한다. {@code expected}가 0 이상이면 상태 코드도 확인한다. */
  @SneakyThrows
  protected MvcResult send(
      TestAccount account,
      MockHttpServletRequestBuilder builder,
      @Nullable Object body,
      int expected) {
    builder.header("Authorization", "Bearer " + account.accessToken());
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    if (expected >= 0 && result.getResponse().getStatus() != expected) {
      throw new AssertionError(
          "expected "
              + expected
              + " but "
              + result.getResponse().getStatus()
              + ": "
              + body(result));
    }
    if (result.getResponse().getStatus() < 300) {
      FRIENDS.assertValidResponse(result);
    }
    return result;
  }
}
