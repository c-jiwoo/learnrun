-- 019 US8(research R17). 운영자 푸시 조작(주간 리포트 보내기, 테스트 알림)을 감사 로그 종류로 남기고, 다른 조치처럼 사유를 필수로 둔다.
ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_kind_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_kind_check
    CHECK (kind IN ('SEARCH', 'VIEW_USER', 'VIEW_ACTIVITY', 'REVOKE_SESSIONS', 'REQUEST_DELETION',
                    'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH'));

ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_action_reason_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_action_reason_check
    CHECK (kind NOT IN ('REVOKE_SESSIONS', 'REQUEST_DELETION', 'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH')
           OR reason IS NOT NULL);
