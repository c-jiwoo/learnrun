-- 달리기 기록 표 (data-model 5~8·12절, 계약 1.0.0)
-- 조회 키·상태는 열로, 시작 snapshot·추적·보고·판정 영역은 계약 검사를 통과한 JSONB로 둔다.

CREATE TABLE runs (
    id                 uuid        PRIMARY KEY,
    user_id            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    contract_version   text        NOT NULL,
    kind               text        NOT NULL CHECK (kind IN ('ASSESSMENT', 'MAINTENANCE', 'CHALLENGE', 'INTERVAL')),
    mode               text        NOT NULL CHECK (mode IN ('PHONE', 'PHONE_WATCH', 'WATCH')),
    started_at         timestamptz NOT NULL,
    zone_id            text        NOT NULL CHECK (char_length(zone_id) > 0),
    local_date         date        NOT NULL,
    -- 소속 주는 월요일 날짜다(FR-025).
    belonging_week     date        NOT NULL CHECK (extract(isodow FROM belonging_week) = 1),
    judgement_status   text        NOT NULL DEFAULT 'PENDING'
        CHECK (judgement_status IN ('PENDING', 'PASSED', 'FAILED', 'NOT_APPLICABLE')),
    start_snapshot     jsonb       NOT NULL,
    tracking           jsonb,
    report             jsonb,
    judgement          jsonb,
    start_revision     bigint      NOT NULL DEFAULT 0 CHECK (start_revision >= 0),
    tracking_revision  bigint      NOT NULL DEFAULT 0 CHECK (tracking_revision >= 0),
    report_revision    bigint      NOT NULL DEFAULT 0 CHECK (report_revision >= 0),
    judgement_revision bigint      NOT NULL DEFAULT 0 CHECK (judgement_revision >= 0),
    revision           bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at         timestamptz NOT NULL,
    CONSTRAINT runs_contract_version_check CHECK (contract_version IN ('1.0.0')),
    CONSTRAINT runs_belonging_week_range_check CHECK (belonging_week <= local_date AND local_date - belonging_week < 7),
    -- 다른 계정 행을 참조하지 못하게 (id, user_id) 복합 FK의 대상으로 쓴다.
    CONSTRAINT runs_id_user_id_key UNIQUE (id, user_id)
);

CREATE INDEX runs_user_started_at_idx ON runs (user_id, started_at);
CREATE INDEX runs_user_belonging_week_idx ON runs (user_id, belonging_week);

CREATE TABLE run_calorie_estimates (
    run_id          uuid             PRIMARY KEY REFERENCES runs (id) ON DELETE CASCADE,
    weight_kg       numeric(6, 2)    NOT NULL CHECK (weight_kg > 0),
    weight_source   text             NOT NULL CHECK (weight_source IN ('PROFILE', 'DEFAULT')),
    moving_ms       bigint           NOT NULL CHECK (moving_ms >= 0),
    pace_sec_per_km double precision CHECK (pace_sec_per_km > 0),
    met_version     text             NOT NULL,
    calories_kcal   double precision NOT NULL CHECK (calories_kcal >= 0),
    calculated_at   timestamptz      NOT NULL
);

CREATE TABLE run_target_distance_measurements (
    run_id                 uuid             PRIMARY KEY REFERENCES runs (id) ON DELETE CASCADE,
    target_distance_meters double precision NOT NULL CHECK (target_distance_meters > 0),
    moving_ms              bigint           NOT NULL CHECK (moving_ms >= 0),
    reached_at             timestamptz      NOT NULL,
    calculated_at          timestamptz      NOT NULL,
    rule_version           text             NOT NULL
);

CREATE TABLE check_ins (
    run_id      uuid        PRIMARY KEY REFERENCES runs (id) ON DELETE CASCADE,
    pain        boolean     NOT NULL,
    pain_area   text,
    fatigue     integer     NOT NULL CHECK (fatigue BETWEEN 1 AND 5),
    recorded_at timestamptz NOT NULL
);
