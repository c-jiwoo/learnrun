package com.learnrun.auth;

import com.learnrun.shared.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class AuthChallengeInvalidException extends ApiException {
  public AuthChallengeInvalidException() {
    super(
        HttpStatus.UNAUTHORIZED,
        AuthErrorCodes.AUTH_CHALLENGE_INVALID,
        "로그인 요청이 만료됐어요. 다시 로그인해 주세요.",
        Map.of());
  }
}
