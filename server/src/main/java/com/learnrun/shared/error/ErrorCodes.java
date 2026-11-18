package com.learnrun.shared.error;

public final class ErrorCodes {
  public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
  public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
  public static final String ACCOUNT_BLOCKED = "ACCOUNT_BLOCKED";
  public static final String NOT_FOUND = "NOT_FOUND";
  public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";
  public static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";
  public static final String REVISION_CONFLICT = "REVISION_CONFLICT";
  public static final String MUTATION_CONFLICT = "MUTATION_CONFLICT";
  public static final String INVALID_TRANSITION = "INVALID_TRANSITION";
  public static final String CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED";
  public static final String CONSENT_REFERENCE_INVALID = "CONSENT_REFERENCE_INVALID";
  public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
  // 001 US7: 기록 초기화 이전 기기 상태로 만든 변경. 앱은 다시 보내지 않고 버린다.
  public static final String DATA_RESET_STALE = "DATA_RESET_STALE";

  private ErrorCodes() {}
}
