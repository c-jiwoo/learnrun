package com.learnrun.auth;

import com.learnrun.shared.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class RefreshRejectedException extends ApiException {
  public RefreshRejectedException() {
    super(
        HttpStatus.UNAUTHORIZED,
        AuthErrorCodes.REFRESH_REJECTED,
        "로그인이 만료됐어요. 다시 로그인해 주세요.",
        Map.of());
  }
}
