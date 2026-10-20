package com.learnrun.auth;

import com.learnrun.shared.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

public class AccountDeletionPendingException extends ApiException {
  public AccountDeletionPendingException() {
    super(
        HttpStatus.FORBIDDEN,
        AuthErrorCodes.ACCOUNT_DELETION_PENDING,
        "삭제를 요청한 계정이에요. 로그인할 수 없어요.",
        Map.of());
  }
}
