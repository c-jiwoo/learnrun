-- 002 온보딩 진행 상태 (002 data-model 2절, contracts/onboarding-api.yaml)
-- 파일 번호는 dev에 적용된 마지막 migration(V20) 뒤로 둔다. V002_1(=2.1)은 기존 DB에서 out-of-order로 막힌다.
-- 계정 삭제 시 users FK cascade로 함께 지운다(001 정책).

CREATE TABLE onboarding_progress (
    user_id                       uuid        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    last_saved_step               text
        CHECK (last_saved_step IN ('EXPERIENCE', 'RUN_ANSWER', 'GOAL', 'WEEKLY_FREQUENCY', 'REMINDER', 'COMPLETED')),
    started_at                    timestamptz NOT NULL,
    last_saved_at                 timestamptz,
    completed_at                  timestamptz,
    run_answer_choice             text
        CHECK (run_answer_choice IN ('UNDER_5', 'FROM_5_TO_10', 'FROM_10_TO_20', 'FROM_20_TO_30', 'OVER_30', 'UNKNOWN')),
    recommended_axis              text        CHECK (recommended_axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    axis_kept_default             boolean,
    recommended_weekly_frequency  integer     CHECK (recommended_weekly_frequency BETWEEN 2 AND 5),
    weekly_frequency_kept_default boolean,
    reminder_outcome              text        CHECK (reminder_outcome IN ('ENABLED', 'SKIPPED')),
    revision                      bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at                    timestamptz NOT NULL,
    -- completedAt은 COMPLETED일 때만 값이 있다.
    CONSTRAINT onboarding_progress_completed_check CHECK (
        (last_saved_step = 'COMPLETED') = (completed_at IS NOT NULL)
    )
);
