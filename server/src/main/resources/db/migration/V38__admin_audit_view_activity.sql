-- 016 US5(research R14). 유저 활동 타임라인 조회를 감사 로그 종류 VIEW_ACTIVITY로 남긴다.
ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_kind_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_kind_check
    CHECK (kind IN ('SEARCH', 'VIEW_USER', 'VIEW_ACTIVITY', 'REVOKE_SESSIONS', 'REQUEST_DELETION'));
