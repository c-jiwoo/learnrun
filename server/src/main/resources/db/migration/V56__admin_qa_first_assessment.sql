-- S15P31E104-632: QA용 러닝 기록 넣기가 첫 측정 전 계정의 첫 측정을 먼저 마치면 감사 로그에 따로 남긴다.
ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_kind_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_kind_check
    CHECK (kind IN ('SEARCH', 'VIEW_USER', 'VIEW_ACTIVITY', 'REVOKE_SESSIONS', 'REQUEST_DELETION',
                    'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH', 'INJECT_RUNS', 'COMPLETE_FIRST_ASSESSMENT'));

ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_action_reason_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_action_reason_check
    CHECK (kind NOT IN ('REVOKE_SESSIONS', 'REQUEST_DELETION', 'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH', 'INJECT_RUNS',
                        'COMPLETE_FIRST_ASSESSMENT')
           OR reason IS NOT NULL);
