package com.learnrun.admin.auth;

import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.shared.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 운영자 로그인(016 research R2). tailnet 신원은 공유 비밀값을 아는 어드민 웹 서버만 넘길 수 있다. */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API)
@RequiredArgsConstructor
public class OperatorAuthController {
  public static final String WEB_SECRET_HEADER = "X-Admin-Web-Secret";

  private final OperatorSessionService sessions;
  private final OperatorProperties properties;

  @PostMapping("/auth/tailnet")
  public OperatorView.Session signIn(
      @RequestHeader(name = WEB_SECRET_HEADER, required = false) @Nullable String secret,
      @RequestBody OperatorSignInRequest request) {
    if (!webSecretMatches(secret)) {
      throw new ApiException(
          HttpStatus.UNAUTHORIZED, AdminErrorCodes.OPERATOR_UNAUTHENTICATED, "운영자 로그인이 필요해요.");
    }
    OperatorSessionService.SignedIn signedIn = sessions.signIn(request.login());
    return new OperatorView.Session(signedIn.token(), OperatorView.of(signedIn.operator()));
  }

  @PostMapping("/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(@AuthenticationPrincipal AuthenticatedOperator operator) {
    sessions.logout(operator.sessionId());
  }

  @GetMapping("/me")
  public OperatorView me(@AuthenticationPrincipal AuthenticatedOperator operator) {
    return OperatorView.of(operator);
  }

  /** 설정값이 비어 있으면 아무 요청도 통과시키지 않는다. 길이가 달라도 비교 시간이 값에 따라 달라지지 않게 한다. */
  private boolean webSecretMatches(@Nullable String secret) {
    String expected = properties.webSecret();
    if (expected.isEmpty() || secret == null) {
      return false;
    }
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8));
  }
}
