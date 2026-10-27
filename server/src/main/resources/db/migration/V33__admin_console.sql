-- 016 어드민 콘솔(data-model 1·2절). 운영자 세션과 감사 로그.

-- 운영자 로그인 결과. 앱 auth_sessions와 따로 둔다. Google subject 원본은 저장하지 않고 SHA-256 hex만 둔다.
CREATE TABLE operator_sessions (
    id           uuid        PRIMARY KEY,
    subject_hash text        NOT NULL,
    email        text,
    created_at   timestamptz NOT NULL,
    expires_at   timestamptz NOT NULL,
    revoked_at   timestamptz,
    CONSTRAINT operator_sessions_expiry_check CHECK (expires_at > created_at)
);

CREATE INDEX operator_sessions_subject_hash_idx ON operator_sessions (subject_hash);

-- 추가만 하는 감사 기록(FR-025·026). 유저가 지워져도 남도록 target_user_id에 FK를 걸지 않는다.
CREATE TABLE admin_audit_log (
    id                    uuid        PRIMARY KEY,
    occurred_at           timestamptz NOT NULL,
    operator_subject_hash text        NOT NULL,
    operator_email        text,
    kind                  text        NOT NULL CHECK (kind IN ('SEARCH', 'VIEW_USER', 'REVOKE_SESSIONS', 'REQUEST_DELETION')),
    target_user_id        uuid,
    reason                text        CHECK (char_length(reason) BETWEEN 1 AND 200),
    outcome               text        NOT NULL CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    failure_code          text,
    trace_id              text,
    CONSTRAINT admin_audit_log_action_reason_check
        CHECK (kind NOT IN ('REVOKE_SESSIONS', 'REQUEST_DELETION') OR reason IS NOT NULL),
    CONSTRAINT admin_audit_log_search_target_check
        CHECK (kind <> 'SEARCH' OR target_user_id IS NULL),
    CONSTRAINT admin_audit_log_failure_code_check
        CHECK (outcome <> 'FAILED' OR failure_code IS NOT NULL)
);

CREATE INDEX admin_audit_log_occurred_at_idx ON admin_audit_log (occurred_at DESC);
CREATE INDEX admin_audit_log_target_idx ON admin_audit_log (target_user_id, occurred_at DESC);
CREATE INDEX admin_audit_log_operator_idx ON admin_audit_log (operator_subject_hash, occurred_at DESC);
