-- 012 연속 기록·XP·알림(specs/012-streak-xp-notifications data-model).
-- 사용자 소유 표는 users FK cascade로 001 계정 삭제와 함께 지워진다. xp_awards는 run을 지워도 남아야 하므로(FR-003) runs FK를 걸지 않는다.
-- 012는 FCM을 쓰지 않아 push_devices 표가 없다(research R13).
-- 파일 번호: tasks 초안의 V012_1은 Flyway가 12.1로 읽어 이미 적용된 V22~V25보다 앞서므로 다음 정수 번호를 쓴다.

-- 증분 조회(cursor) 순번. 표마다 행을 만들거나 바꿀 때 새 값을 받는다. 빈틈은 허용한다.
CREATE SEQUENCE engagement_change_seq;

CREATE TABLE xp_awards (
    id            uuid        PRIMARY KEY,
    user_id       uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- run 삭제 뒤에도 XP를 남기려고 FK를 걸지 않는다(research R2).
    run_id        uuid        NOT NULL,
    run_kind      text        NOT NULL CHECK (run_kind IN ('ASSESSMENT', 'MAINTENANCE', 'CHALLENGE', 'INTERVAL')),
    -- [{reason, amount}] 1~2개(contracts/openapi.yaml XpLine).
    lines         jsonb       NOT NULL CHECK (jsonb_typeof(lines) = 'array' AND jsonb_array_length(lines) BETWEEN 1 AND 2),
    amount        integer     NOT NULL CHECK (amount > 0),
    belonging_week date       NOT NULL,
    rule_version  text        NOT NULL,
    earned_at     timestamptz NOT NULL,
    revision      bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at    timestamptz NOT NULL,
    change_seq    bigint      NOT NULL DEFAULT nextval('engagement_change_seq'),
    CONSTRAINT xp_awards_user_run_key UNIQUE (user_id, run_id)
);

CREATE INDEX xp_awards_user_change_seq_idx ON xp_awards (user_id, change_seq);

CREATE TABLE streak_weeks (
    user_id          uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    week_start       date        NOT NULL CHECK (extract(isodow FROM week_start) = 1),
    weekly_frequency integer     NOT NULL CHECK (weekly_frequency BETWEEN 2 AND 5),
    completed_count  integer     NOT NULL CHECK (completed_count >= 0),
    -- OPEN은 목표 전 null이고 목표에 닿으면 true다(FR-007). 끝난 주는 true·false.
    success          boolean,
    state            text        NOT NULL CHECK (state IN ('OPEN', 'EVALUATED', 'FINAL')),
    zone_id          text        NOT NULL,
    closes_at        timestamptz NOT NULL,
    evaluated_at     timestamptz,
    revision         bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at       timestamptz NOT NULL,
    change_seq       bigint      NOT NULL DEFAULT nextval('engagement_change_seq'),
    PRIMARY KEY (user_id, week_start),
    CONSTRAINT streak_weeks_success_check CHECK (state = 'OPEN' OR success IS NOT NULL)
);

CREATE INDEX streak_weeks_user_change_seq_idx ON streak_weeks (user_id, change_seq);

CREATE TABLE streak_best (
    user_id     uuid        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    best_streak integer     NOT NULL CHECK (best_streak >= 0),
    updated_at  timestamptz NOT NULL
);

-- 시간·요일은 001 user_profiles.notification_time·notification_days에 둔다(research R12).
CREATE TABLE notification_settings (
    user_id                uuid        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    enabled                boolean     NOT NULL,
    -- 마지막으로 설정을 저장한 기기(FR-026). 켜짐이면 필수.
    notification_device_id uuid,
    last_sent_on           date,
    revision               bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at             timestamptz NOT NULL,
    CONSTRAINT notification_settings_device_check CHECK (NOT enabled OR notification_device_id IS NOT NULL)
);

-- 알람이 울릴 때마다 한 행(append-only). 같은 PK 재전송은 무시한다.
CREATE TABLE reminder_logs (
    user_id           uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_id         uuid        NOT NULL,
    local_date        date        NOT NULL,
    fired_at          timestamptz NOT NULL,
    scheduled_for     timestamptz NOT NULL,
    posted_at         timestamptz,
    outcome           text        NOT NULL CHECK (outcome IN (
                          'SENT', 'SKIPPED_NOT_ACTIVE', 'SKIPPED_NOT_SELECTED_DAY', 'MISSED_LATE', 'SKIPPED_NO_PERMISSION',
                          'SKIPPED_NO_STAGE', 'SKIPPED_ALREADY_SENT', 'SKIPPED_RAN_TODAY', 'SKIPPED_WEEK_DONE')),
    run_kind_shown    text        CHECK (run_kind_shown IN ('MAINTENANCE', 'CHALLENGE', 'INTERVAL')),
    lookback_included boolean     NOT NULL,
    exact             boolean     NOT NULL,
    received_at       timestamptz NOT NULL,
    PRIMARY KEY (user_id, device_id, local_date, fired_at),
    CONSTRAINT reminder_logs_posted_check CHECK ((outcome = 'SENT') = (posted_at IS NOT NULL))
);

-- SC-003 지표(T075)가 날짜 범위로 읽는다.
CREATE INDEX reminder_logs_local_date_idx ON reminder_logs (local_date);
