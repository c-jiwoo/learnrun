package com.learnrun.admin.auth;

import com.learnrun.auth.AuthChallengeService;
import com.learnrun.auth.GoogleIdTokenVerifier;
import com.learnrun.auth.GoogleIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 운영자 로그인(016 research R2). nonce는 001 {@code POST /auth/challenges}로 받는다. */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API)
@RequiredArgsConstructor
public class OperatorAuthController {
  private final GoogleIdTokenVerifier googleTokens;
  private final AuthChallengeService challenges;
  private final OperatorSessionService sessions;

  @PostMapping("/auth/google")
  @Transactional
  public OperatorView.Session signIn(@RequestBody OperatorSignInRequest request) {
    GoogleIdentity identity = googleTokens.verify(request.idToken());
    challenges.consume(request.challengeId(), identity.nonce());
    OperatorSessionService.SignedIn signedIn = sessions.signIn(identity);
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
}
