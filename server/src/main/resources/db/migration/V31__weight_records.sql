-- 011 체중 원본. 동기화는 append-only이며 프로필·달리기 값은 바꾸지 않는다.
CREATE TABLE weight_records (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    measured_at timestamptz NOT NULL,
    -- Android Instant의 나노초를 보존한다. PostgreSQL timestamptz는 마이크로초 정밀도다.
    measured_at_exact text NOT NULL,
    zone_id text NOT NULL,
    local_date date NOT NULL,
    weight_kg numeric NOT NULL CHECK (weight_kg BETWEEN 30 AND 200),
    source text NOT NULL CHECK (source IN ('MANUAL', 'HEALTH_CONNECT')),
    entry_point text NOT NULL,
    external_record_id text,
    created_at timestamptz NOT NULL,
    revision bigint NOT NULL DEFAULT 1 CHECK (revision = 1),
    updated_at timestamptz NOT NULL,
    change_seq bigint NOT NULL CHECK (change_seq > 0),
    CHECK (
        (source = 'MANUAL' AND entry_point IN ('ONBOARDING', 'GOAL_CHANGE', 'RECORDS')
            AND external_record_id IS NULL AND weight_kg * 10 = trunc(weight_kg * 10))
        OR (source = 'HEALTH_CONNECT' AND entry_point = 'HEALTH_CONNECT'
            AND external_record_id IS NOT NULL AND length(external_record_id) BETWEEN 1 AND 256)
    ),
    UNIQUE (user_id, source, external_record_id),
    UNIQUE (user_id, change_seq)
);
