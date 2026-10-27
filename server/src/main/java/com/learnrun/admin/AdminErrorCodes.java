package com.learnrun.admin;

/** 016 운영자 API 오류 code(contracts/openapi.yaml info). */
public final class AdminErrorCodes {
  public static final String OPERATOR_UNAUTHENTICATED = "OPERATOR_UNAUTHENTICATED";
  public static final String OPERATOR_FORBIDDEN = "OPERATOR_FORBIDDEN";
  public static final String USER_NOT_FOUND = "USER_NOT_FOUND";
  public static final String ALREADY_DELETION_PENDING = "ALREADY_DELETION_PENDING";
  public static final String SELF_ACTION_FORBIDDEN = "SELF_ACTION_FORBIDDEN";
  public static final String NICKNAME_MISMATCH = "NICKNAME_MISMATCH";

  private AdminErrorCodes() {}
}
