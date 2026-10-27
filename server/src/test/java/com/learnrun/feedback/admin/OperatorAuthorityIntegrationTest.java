package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.admin.auth.OperatorTokenService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 실제 JWT·세션 확인을 거친 Google subject 허용 목록과 운영 설정 API 경계(T057·T058). */
@Import(OperatorAuthorityIntegrationTest.Probe.class)
class OperatorAuthorityIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PATH = "/api/v1/admin/feedback/authority-check";
  @Autowired OperatorTokenService tokens;
  @Autowired Clock clock;

  @Test
  void 비로그인과_앱_토큰은_401이다() throws Exception {
    assertEquals(
        401,
        mockMvc.perform(MockMvcRequestBuilders.get(PATH)).andReturn().getResponse().getStatus());
    TestAccount member = createAccount();
    assertEquals(
        401,
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(PATH)
                    .header("Authorization", "Bearer " + member.accessToken()))
            .andReturn()
            .getResponse()
            .getStatus());
  }

  @Test
  void 허용된_Google_계정에만_OPERATOR_권한을_부여한다() throws Exception {
    String operator = FeedbackOperatorFixture.token(jdbc, tokens, clock);
    var response =
        mockMvc
            .perform(MockMvcRequestBuilders.get(PATH).header("Authorization", "Bearer " + operator))
            .andReturn()
            .getResponse();
    assertEquals(200, response.getStatus(), response.getContentAsString());
    assertEquals(
        "ROLE_OPERATOR", objectMapper.readTree(response.getContentAsString()).get(0).asText());
  }

  @Test
  void 허용_계정이어도_폐기된_세션이면_접근할_수_없다() throws Exception {
    String operator = FeedbackOperatorFixture.token(jdbc, tokens, clock);
    jdbc.update(
        "UPDATE operator_sessions SET revoked_at = now() WHERE id = ?",
        tokens.verify(operator).sessionId());
    assertEquals(
        401,
        mockMvc
            .perform(MockMvcRequestBuilders.get(PATH).header("Authorization", "Bearer " + operator))
            .andReturn()
            .getResponse()
            .getStatus());
  }

  @RestController
  static class Probe {
    @GetMapping(PATH)
    List<String> roles(Authentication authentication) {
      return authentication.getAuthorities().stream().map(it -> it.getAuthority()).toList();
    }
  }
}
