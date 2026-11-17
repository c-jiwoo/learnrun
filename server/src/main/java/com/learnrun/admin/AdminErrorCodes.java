package com.learnrun.admin;

/** 016 운영자 API 오류 code(contracts/openapi.yaml info). */
public final class AdminErrorCodes {
  public static final String OPERATOR_UNAUTHENTICATED = "OPERATOR_UNAUTHENTICATED";
  public static final String OPERATOR_FORBIDDEN = "OPERATOR_FORBIDDEN";
  public static final String USER_NOT_FOUND = "USER_NOT_FOUND";
  public static final String ALREADY_DELETION_PENDING = "ALREADY_DELETION_PENDING";
  public static final String NICKNAME_MISMATCH = "NICKNAME_MISMATCH";
  public static final String QA_RUNS_DISABLED = "QA_RUNS_DISABLED";
  public static final String STAGE_NOT_READY = "STAGE_NOT_READY";
  public static final String USER_NOT_ACTIVE = "USER_NOT_ACTIVE";
  public static final String FIRST_ASSESSMENT_DONE = "FIRST_ASSESSMENT_DONE";

  private AdminErrorCodes() {}
}
