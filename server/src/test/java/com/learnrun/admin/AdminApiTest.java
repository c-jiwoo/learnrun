package com.learnrun.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.OpenApiContractValidator;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 016 운영자 API 테스트 기반. 요청·응답은 016 계약(contracts/openapi.yaml)과 대조한다. */
public abstract class AdminApiTest extends EmbeddedPostgresSpringTest {
  public static final String ADMIN = API + "/admin";

  /** 허용 목록의 tailnet 로그인(application-test.yml learnrun.operator.logins). 세션·감사의 표시 이름도 이 값이다. */
  public static final String OPERATOR_EMAIL = "operator@example.com";

  /** application-test.yml learnrun.operator.web-secret. */
  public static final String WEB_SECRET = "test-admin-web-secret";

  protected final OpenApiContractValidator adminContract =
      OpenApiContractValidator.forSpec("016-admin-console");

  @BeforeEach
  public void resetAdminTables() {
    jdbc.execute("DELETE FROM operator_sessions");
    jdbc.execute("DELETE FROM admin_audit_log");
  }

  protected MvcResult admin(MockHttpServletRequestBuilder builder, @Nullable String token) {
    return admin(builder, null, token);
  }

  protected MvcResult admin(
      MockHttpServletRequestBuilder builder, @Nullable Object body, @Nullable String token) {
    return admin(builder, body, token, true);
  }

  /** 일부러 계약을 어긴 요청을 보낼 때 쓴다. 응답만 계약과 대조한다. */
  protected MvcResult adminInvalidRequest(
      MockHttpServletRequestBuilder builder, Object body, @Nullable String token) {
    return admin(builder, body, token, false);
  }

  @SneakyThrows
  private MvcResult admin(
      MockHttpServletRequestBuilder builder,
      @Nullable Object body,
      @Nullable String token,
      boolean checkRequest) {
    if (token != null) {
      builder.header("Authorization", "Bearer " + token);
    }
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(body instanceof String text ? text : objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    if (checkRequest) {
      adminContract.assertValid(result);
    } else {
      adminContract.assertValidResponse(result);
    }
    return result;
  }

  /** 어드민 웹 서버처럼 공유 비밀값을 붙여 tailnet login으로 로그인한다. */
  protected MvcResult operatorSignIn(String login) {
    return operatorSignIn(login, WEB_SECRET);
  }

  protected MvcResult operatorSignIn(String login, @Nullable String secret) {
    MockHttpServletRequestBuilder request = post(ADMIN + "/auth/tailnet");
    if (secret != null) {
      request.header("X-Admin-Web-Secret", secret);
    }
    return admin(request, Map.of("login", login), null, secret != null);
  }

  /** 허용 목록의 운영자로 로그인해 운영자 토큰을 받는다. */
  protected String operatorToken() {
    return json(operatorSignIn(OPERATOR_EMAIL)).get("token").asText();
  }
}
