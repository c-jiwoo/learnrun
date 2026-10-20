package com.learnrun.auth;

import com.learnrun.shared.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class GoogleTokenInvalidException extends ApiException {
  public GoogleTokenInvalidException() {
    super(
        HttpStatus.UNAUTHORIZED,
        AuthErrorCodes.GOOGLE_TOKEN_INVALID,
        "Google 로그인 정보를 확인하지 못했어요. 다시 로그인해 주세요.",
        Map.of());
  }
}
