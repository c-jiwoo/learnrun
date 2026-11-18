package com.learnrun.auth;

/** 인증·계정 흐름 오류 코드. Android fake API(FakeFoundationApi)와 같은 이름을 쓴다. */
public final class AuthErrorCodes {
  public static final String SIGNUP_REQUIRED = "SIGNUP_REQUIRED";
  public static final String CONSENT_REQUIRED = "CONSENT_REQUIRED";
  public static final String CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED";
  public static final String AGE_RESTRICTED = "AGE_RESTRICTED";
  public static final String ACCOUNT_DELETION_PENDING = "ACCOUNT_DELETION_PENDING";
  public static final String AUTH_CHALLENGE_INVALID = "AUTH_CHALLENGE_INVALID";
  public static final String GOOGLE_TOKEN_INVALID = "GOOGLE_TOKEN_INVALID";
  public static final String REFRESH_REJECTED = "REFRESH_REJECTED";
  public static final String DELETION_CONFIRMATION_INVALID = "DELETION_CONFIRMATION_INVALID";
  public static final String DATA_RESET_CONFIRMATION_INVALID = "DATA_RESET_CONFIRMATION_INVALID";
  public static final String RATE_LIMITED = "RATE_LIMITED";
  public static final String NICKNAME_TAKEN = "NICKNAME_TAKEN";

  private AuthErrorCodes() {}
}
