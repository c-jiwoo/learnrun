package com.learnrun.auth;

import org.springframework.lang.Nullable;

/**
 * 검증한 Google ID token에서 쓰는 값.
 *
 * @param email ID token의 email claim. 016 운영자 감사 로그 표시 이름으로만 쓰고 앱 가입에는 쓰지 않는다. 없을 수 있다.
 */
public record GoogleIdentity(String subject, String nonce, @Nullable String email) {
  public GoogleIdentity(String subject, String nonce) {
    this(subject, nonce, null);
  }

  @Override
  public String toString() {
    return "GoogleIdentity(subject=" + subject + ", nonce=***, email=***)";
  }
}
