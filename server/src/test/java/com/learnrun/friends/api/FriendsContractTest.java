package com.learnrun.friends.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.friends.FriendsApiTestSupport;
import com.learnrun.support.TestAccount;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T023: 친구 API 요청·응답이 014 계약(contracts/openapi.yaml, {@code additionalProperties: false})과 맞고, 오류는
 * 001 Failure 형식과 research R8 code를 쓴다.
 */
class FriendsContractTest extends FriendsApiTestSupport {
  @Test
  void 모든_endpoint의_요청과_응답이_계약과_맞다() {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    TestAccount c = createAccount();

    checked(a, MockMvcRequestBuilders.get(API + "/friends"), null, 200);
    checked(b, MockMvcRequestBuilders.post(API + "/friend-code:reissue"), null, 200);
    MvcResult requested =
        checked(
            a,
            MockMvcRequestBuilders.post(API + "/friend-requests"),
            Map.of("code", codeOf(b), "source", "LINK"),
            201);
    UUID requestId = UUID.fromString(json(requested).path("request").path("requestId").asText());
    checked(
        b,
        MockMvcRequestBuilders.post(API + "/friend-requests/" + requestId + ":accept"),
        null,
        200);
    UUID fromC = requestTo(c, a);
    checked(
        a, MockMvcRequestBuilders.post(API + "/friend-requests/" + fromC + ":reject"), null, 204);
    MvcResult mutual =
        checked(
            c,
            MockMvcRequestBuilders.post(API + "/friend-requests"),
            Map.of("code", codeOf(b)),
            201);
    checked(
        b, MockMvcRequestBuilders.post(API + "/friend-requests"), Map.of("code", codeOf(c)), 201);
    assertEquals("REQUESTED", json(mutual).path("result").asText());
    checked(b, MockMvcRequestBuilders.post(API + "/blocks"), Map.of("peerId", a.userId()), 204);
    checked(b, MockMvcRequestBuilders.get(API + "/blocks"), null, 200);
    checked(b, MockMvcRequestBuilders.delete(API + "/blocks/" + a.userId()), null, 204);
    checked(b, MockMvcRequestBuilders.delete(API + "/friends/" + c.userId()), null, 204);
  }

  @Test
  void 오류_응답은_001_Failure_형식과_R8_code다() {
    TestAccount a = createAccount();

    MvcResult notFound =
        checked(
            a,
            MockMvcRequestBuilders.post(API + "/friend-requests"),
            Map.of("code", "ZZZZZZZZ"),
            404);
    assertEquals("FRIEND_CODE_NOT_FOUND", errorCode(notFound));
    MvcResult own =
        checked(
            a,
            MockMvcRequestBuilders.post(API + "/friend-requests"),
            Map.of("code", codeOf(a)),
            422);
    assertEquals("OWN_FRIEND_CODE", errorCode(own));
    MvcResult unknownRequest =
        checked(
            a,
            MockMvcRequestBuilders.post(API + "/friend-requests/" + UUID.randomUUID() + ":accept"),
            null,
            404);
    assertEquals("FRIEND_REQUEST_NOT_FOUND", errorCode(unknownRequest));
  }

  // 요청과 응답 모두 014 계약과 대조한다.
  @SneakyThrows
  private MvcResult checked(
      TestAccount account, MockHttpServletRequestBuilder builder, Object body, int status) {
    builder.header("Authorization", "Bearer " + account.accessToken());
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    assertEquals(status, result.getResponse().getStatus(), body(result));
    FRIENDS.assertValid(result);
    return result;
  }
}
