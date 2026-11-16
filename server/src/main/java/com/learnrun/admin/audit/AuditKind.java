package com.learnrun.admin.audit;

/** {@code admin_audit_log.kind}(016 data-model 2절). */
public enum AuditKind {
  SEARCH,
  VIEW_USER,
  VIEW_ACTIVITY,
  REVOKE_SESSIONS,
  REQUEST_DELETION,
  SEND_WEEKLY_REPORT,
  SEND_TEST_PUSH,
  INJECT_RUNS,
  /** S15P31E104-632: 러닝 기록 넣기 전에 첫 측정 전 계정의 첫 측정을 마쳤다. */
  COMPLETE_FIRST_ASSESSMENT
}
