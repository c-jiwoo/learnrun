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
  INJECT_RUNS
}
