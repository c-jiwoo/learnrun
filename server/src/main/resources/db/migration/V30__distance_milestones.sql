-- 011 이정표는 생성 뒤 첫 축하 시각만 한 번 추가할 수 있다.
CREATE TABLE distance_milestone_streams (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    last_change_seq bigint NOT NULL CHECK (last_change_seq > 0)
);

CREATE TABLE distance_milestones (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_key text NOT NULL,
    catalog_version text NOT NULL,
    run_id uuid NOT NULL,
    cumulative_before_meters double precision NOT NULL CHECK (cumulative_before_meters >= 0 AND cumulative_before_meters < 'Infinity'::float8),
    cumulative_after_meters double precision NOT NULL CHECK (cumulative_after_meters > cumulative_before_meters AND cumulative_after_meters < 'Infinity'::float8),
    reached_at timestamptz NOT NULL,
    celebrated_at timestamptz,
    revision bigint NOT NULL CHECK (revision > 0),
    updated_at timestamptz NOT NULL,
    change_seq bigint NOT NULL CHECK (change_seq > 0),
    UNIQUE (user_id, target_key),
    UNIQUE (id, user_id),
    FOREIGN KEY (run_id, user_id) REFERENCES runs(id, user_id) ON DELETE CASCADE
);
CREATE INDEX distance_milestones_user_change_seq_idx ON distance_milestones(user_id, change_seq);

-- MutationLedger의 계정 잠금으로 커밋 순서를 보장한다. 복원 도중 바뀐 행도 빠지지 않게 snapshot을 남긴다.
-- 001과 같이 변경 이력을 보관하며 cursor를 만료시키지 않는다.
CREATE TABLE distance_milestone_changes (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    change_seq bigint NOT NULL CHECK (change_seq > 0),
    milestone_id uuid NOT NULL,
    snapshot jsonb NOT NULL,
    PRIMARY KEY (user_id, change_seq),
    FOREIGN KEY (milestone_id, user_id) REFERENCES distance_milestones(id, user_id) ON DELETE CASCADE
);
