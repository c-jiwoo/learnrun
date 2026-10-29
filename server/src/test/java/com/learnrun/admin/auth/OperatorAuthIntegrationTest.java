package com.learnrun.admin.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import com.learnrun.auth.Secrets;
import com.learnrun.shared.error.ApiException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T010·T055: tailnet 운영자 로그인·세션·허용 목록·토큰 분리(research R2, spec FR-003~006). */
class OperatorAuthIntegrationTest extends AdminApiTest {
  @Autowired private OperatorTokenService tokens;
  @Autowired private OperatorSessionService sessions;

  @Test
  @DisplayName("허용 목록 login은 대소문자와 상관없이 운영자 토큰을 받고 /admin/me로 email·만료를 본다")
  void allowedOperatorSignsIn() {
    JsonNode session = json(operatorSignIn("OPERATOR@example.com"));

    assertEquals(OPERATOR_EMAIL, session.get("operator").get("email").asText());
    assertEquals(
        clock.instant().plus(Duration.ofHours(8)).toString(),
        session.get("operator").get("expiresAt").asText());
    MvcResult me = admin(get(ADMIN + "/me"), session.get("token").asText());
    assertEquals(200, me.getResponse().getStatus());
    assertEquals(OPERATOR_EMAIL, json(me).get("email").asText());
    assertEquals(
        Secrets.sha256Hex(OPERATOR_EMAIL),
        jdbc.queryForObject("SELECT subject_hash FROM operator_sessions", String.class));
  }

  @Test
  @DisplayName("허용 목록에 없는 login은 403 OPERATOR_FORBIDDEN이고 세션을 만들지 않는다")
  void unknownAccountForbidden() {
    MvcResult result = operatorSignIn("someone@example.com");

    assertEquals(403, result.getResponse().getStatus());
    assertEquals("OPERATOR_FORBIDDEN", errorCode(result));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM operator_sessions", Integer.class));
  }

  @Test
  @DisplayName("공유 비밀값이 없거나 다르면 401이고 세션을 만들지 않는다")
  void webSecretRequired() {
    for (String secret : new String[] {null, "wrong-secret", ""}) {
      MvcResult result = operatorSignIn(OPERATOR_EMAIL, secret);
      assertEquals(401, result.getResponse().getStatus());
      assertEquals("OPERATOR_UNAUTHENTICATED", errorCode(result));
    }
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM operator_sessions", Integer.class));
  }

  @Test
  @DisplayName("서버에 공유 비밀값이 설정되지 않았으면 어떤 값으로도 로그인할 수 없다")
  void emptyWebSecretRejectsAll() {
    OperatorAuthController controller =
        new OperatorAuthController(
            sessions, new OperatorProperties(List.of(OPERATOR_EMAIL), "", Duration.ofHours(8)));

    ApiException e =
        assertThrows(
            ApiException.class,
            () -> controller.signIn("", new OperatorSignInRequest(OPERATOR_EMAIL)));
    assertEquals(HttpStatus.UNAUTHORIZED, e.getStatus());
  }

  @Test
  @DisplayName("토큰이 없거나 앱 access token이면 401 OPERATOR_UNAUTHENTICATED다")
  void appTokenRejectedOnAdmin() {
    String appAccess = signedUp().get("accessToken").asText();

    for (String token : new String[] {null, appAccess, "not-a-jwt"}) {
      MvcResult result = admin(get(ADMIN + "/me"), token);
      assertEquals(401, result.getResponse().getStatus());
      assertEquals("OPERATOR_UNAUTHENTICATED", errorCode(result));
    }
  }

  @Test
  @DisplayName("운영자 토큰으로 앱 API를 부르면 401이다")
  void operatorTokenRejectedOnApp() {
    String token = operatorToken();

    MvcResult result = call(get(API + "/me/profile"), null, token);

    assertEquals(401, result.getResponse().getStatus());
  }

  @Test
  @DisplayName("8시간이 지나거나 로그아웃하면 401이다")
  void expiryAndLogout() {
    String token = operatorToken();
    assertEquals(204, admin(post(ADMIN + "/auth/logout"), token).getResponse().getStatus());
    assertEquals(401, admin(get(ADMIN + "/me"), token).getResponse().getStatus());
    // 이미 폐기된 세션의 로그아웃도 인증 실패로 끝난다.
    assertEquals(401, admin(post(ADMIN + "/auth/logout"), token).getResponse().getStatus());

    String fresh = operatorToken();
    clock.setNow(clock.instant().plus(Duration.ofHours(8)).plusSeconds(60));
    assertEquals(401, admin(get(ADMIN + "/me"), fresh).getResponse().getStatus());
  }

  @Test
  @DisplayName("허용 목록에서 빠지면 남은 세션도 거절하고, 목록이 비면 아무도 운영자가 아니다")
  void removedFromAllowList() {
    String token = operatorToken();
    OperatorSessionService allowed =
        new OperatorSessionService(
            jdbc,
            tokens,
            new OperatorProperties(List.of(OPERATOR_EMAIL), "", Duration.ofHours(8)),
            clock);
    OperatorSessionService emptied =
        new OperatorSessionService(
            jdbc, tokens, new OperatorProperties(List.of(), "", Duration.ofHours(8)), clock);

    assertTrue(allowed.authenticate(token).isPresent());
    assertFalse(emptied.authenticate(token).isPresent());
  }
}
