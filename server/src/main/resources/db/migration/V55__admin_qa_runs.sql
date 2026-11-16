-- S15P31E104-623: 운영자 QA용 러닝 기록 넣기. 감사 로그 종류를 더하고, 운영자가 넣은 run을 따로 표시한다.
-- run payload에는 출처 필드가 없고 앱·서버 검증이 모르는 키를 거절해서, 넣은 run id를 이 표에 남겨 실제 기록과 구분한다.
ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_kind_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_kind_check
    CHECK (kind IN ('SEARCH', 'VIEW_USER', 'VIEW_ACTIVITY', 'REVOKE_SESSIONS', 'REQUEST_DELETION',
                    'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH', 'INJECT_RUNS'));

ALTER TABLE admin_audit_log DROP CONSTRAINT admin_audit_log_action_reason_check;
ALTER TABLE admin_audit_log ADD CONSTRAINT admin_audit_log_action_reason_check
    CHECK (kind NOT IN ('REVOKE_SESSIONS', 'REQUEST_DELETION', 'SEND_WEEKLY_REPORT', 'SEND_TEST_PUSH', 'INJECT_RUNS')
           OR reason IS NOT NULL);

-- run을 지우면(탈퇴 삭제·기록 초기화) 같이 지워진다.
CREATE TABLE admin_qa_runs (
    run_id         uuid        PRIMARY KEY REFERENCES runs (id) ON DELETE CASCADE,
    operator_email text,
    injected_at    timestamptz NOT NULL
);
