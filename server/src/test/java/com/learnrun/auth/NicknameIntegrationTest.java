package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.TestGoogleTokens;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** 019 FR-002·FR-003: 닉네임 글자 규칙, 대소문자 무시 중복 금지, 인증 없는 중복 확인. */
class NicknameIntegrationTest extends EmbeddedPostgresSpringTest {
  @Test
  @DisplayName("한글·영문·숫자 밖의 글자가 있으면 가입은 400이다")
  void signupRejectsDisallowedCharacters() {
    for (String nickname : new String[] {"러너 킴", "러너!", "runner😀", "러너ㅋ"}) {
      MvcResult result =
          signUpUnchecked(
              "google-" + UUID.randomUUID(),
              signup(nickname, "1990-03-07", true, false, AI_CONSENT_VERSION));

      assertEquals(400, result.getResponse().getStatus(), nickname);
      assertEquals("nickname", json(result).at("/error/details/field").asText(), nickname);
    }
    assertEquals(0, count("users"));
  }

  @Test
  @DisplayName("대소문자만 다른 닉네임으로 가입하면 409 NICKNAME_TAKEN이고 계정을 만들지 않는다")
  void signupRejectsTakenNickname() {
    signedUp("google-first", signup("Runner01", "1990-03-07", true, false, AI_CONSENT_VERSION));

    MvcResult result =
        signIn("google-second", signup("runner01", "1990-03-07", true, false, AI_CONSENT_VERSION));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("NICKNAME_TAKEN", errorCode(result));
    assertEquals(1, count("users"));
  }

  @Test
  @DisplayName("프로필에서 남의 닉네임으로 바꾸면 409이고, 자기 닉네임은 대소문자만 바꿔 저장할 수 있다")
  void profileRejectsTakenNickname() {
    signedUp("google-first", signup("Runner01", "1990-03-07", true, false, AI_CONSENT_VERSION));
    JsonNode second =
        signedUp("google-second", signup("러너둘", "1990-03-07", true, false, AI_CONSENT_VERSION));
    String token = second.get("accessToken").asText();

    MvcResult taken = patchNickname(token, "RUNNER01");
    assertEquals(409, taken.getResponse().getStatus());
    assertEquals("NICKNAME_TAKEN", errorCode(taken));

    assertEquals(400, patchNickname(token, "러너 둘").getResponse().getStatus());
    assertEquals(200, patchNickname(token, "러너둘").getResponse().getStatus());
    assertEquals(200, patchNickname(token, "Runner02").getResponse().getStatus());
    assertEquals(200, patchNickname(token, "RUNNER02").getResponse().getStatus());
    assertEquals(
        "RUNNER02",
        jdbc.queryForObject(
            "SELECT nickname FROM users WHERE id = ?",
            String.class,
            UUID.fromString(second.get("userId").asText())));
  }

  @Test
  @DisplayName("중복 확인은 인증 없이 겹침·규칙 위반을 알려 주고, 토큰을 보내면 자기 닉네임은 쓸 수 있다고 답한다")
  void availability() {
    JsonNode first =
        signedUp("google-first", signup("Runner01", "1990-03-07", true, false, AI_CONSENT_VERSION));

    assertAvailability(availability("새러너", null), true, null);
    assertAvailability(availability("runner01", null), false, "TAKEN");
    assertAvailability(availability("러너!", null), false, "INVALID");
    assertAvailability(availability("가", null), false, "INVALID");
    assertAvailability(availability("runner01", first.get("accessToken").asText()), true, null);
  }

  @Test
  @DisplayName("중복 확인은 주소마다 분당 30회까지다")
  void availabilityRateLimited() {
    for (int i = 0; i < NicknameRateLimiter.DEFAULT_PER_MINUTE; i++) {
      assertEquals(200, availability("러너" + i, null).getResponse().getStatus());
    }

    MvcResult limited = availability("러너", null);

    assertEquals(429, limited.getResponse().getStatus());
    assertEquals("RATE_LIMITED", errorCode(limited));
  }

  /** 계약 pattern에 어긋나는 요청 본문도 보내 볼 수 있게 요청 검증 없이 가입한다. */
  private MvcResult signUpUnchecked(String subject, Map<String, Object> signup) {
    JsonNode challenge = createChallenge();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("challengeId", challenge.get("challengeId").asText());
    body.put(
        "idToken",
        TestGoogleTokens.idToken(subject, challenge.get("nonce").asText(), clock.instant()));
    body.put("signup", signup);
    return call(MockMvcRequestBuilders.post(API + "/auth/google"), body, null, false);
  }

  private MvcResult availability(String nickname, String accessToken) {
    return call(
        MockMvcRequestBuilders.get(API + "/nicknames/availability").param("nickname", nickname),
        null,
        accessToken);
  }

  private void assertAvailability(MvcResult result, boolean available, String reason) {
    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertEquals(available, body.get("available").asBoolean());
    if (reason == null) {
      assertTrue(body.get("reason").isNull());
    } else {
      assertFalse(body.get("reason").isNull());
      assertEquals(reason, body.get("reason").asText());
    }
  }

  private MvcResult patchNickname(String accessToken, String nickname) {
    return call(
        MockMvcRequestBuilders.patch(API + "/me/profile"),
        Map.of("mutationId", UUID.randomUUID(), "fields", Map.of("nickname", nickname)),
        accessToken,
        false);
  }
}
