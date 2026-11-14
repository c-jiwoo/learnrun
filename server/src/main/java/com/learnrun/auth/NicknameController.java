package com.learnrun.auth;

import com.learnrun.shared.error.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 닉네임 중복 확인(019 FR-003). 가입 전에도 불러야 해서 인증 없이 열고 주소별로 횟수를 막는다. 토큰을 같이 보내면 본인이 지금 쓰는 닉네임은 쓸 수 있다고
 * 답한다. 저장 때는 가입·프로필 수정이 다시 확인한다.
 */
@RestController
@RequestMapping("/api/v1/nicknames")
@RequiredArgsConstructor
public class NicknameController {
  private final NicknameRegistry nicknames;
  private final NicknameRateLimiter limiter;

  @GetMapping("/availability")
  @Transactional(readOnly = true)
  public NicknameAvailability availability(
      @RequestParam("nickname") String nickname,
      @AuthenticationPrincipal @Nullable AuthenticatedUser user,
      HttpServletRequest request) {
    limiter.acquire(request.getRemoteAddr());
    String normalized;
    try {
      normalized = Nicknames.normalize(nickname);
    } catch (ValidationException e) {
      return NicknameAvailability.unavailable(NicknameAvailability.Reason.INVALID);
    }
    if (nicknames.isTaken(normalized, user == null ? null : user.userId())) {
      return NicknameAvailability.unavailable(NicknameAvailability.Reason.TAKEN);
    }
    return NicknameAvailability.ok();
  }
}
