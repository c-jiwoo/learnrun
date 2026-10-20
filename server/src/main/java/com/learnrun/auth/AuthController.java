package com.learnrun.auth;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {
  private final AuthChallengeService challenges;
  private final SignupService signup;
  private final SessionService sessions;
  private final ChallengeRateLimiter challengeLimiter;

  @PostMapping("/challenges")
  @ResponseStatus(HttpStatus.CREATED)
  public AuthChallenge createChallenge(HttpServletRequest request) {
    // 인증 없이 부르는 endpoint라 DB에 행을 만들기 전에 주소별로 막는다.
    challengeLimiter.acquire(request.getRemoteAddr());
    return challenges.create();
  }

  @PostMapping("/google")
  public TokenPair signInGoogle(@RequestBody GoogleSignInRequest request) {
    return signup.signIn(request);
  }

  @PostMapping("/refresh")
  public TokenPair refresh(@RequestBody RefreshRequest request) {
    return sessions.refresh(request.refreshToken());
  }

  @PostMapping("/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(@AuthenticationPrincipal AuthenticatedUser user) {
    sessions.logout(user.getSessionId());
  }
}
