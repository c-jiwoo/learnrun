-- 스테이지·측정·예약·교체 이력 표 (data-model 3·4·9~11절, 계약 1.0.0)
-- 사용자 소유 행끼리는 (id, user_id) 복합 FK로 다른 계정 참조를 막는다.
-- revision·updated_at은 이 행을 마지막으로 바꾼 기반 상태 revision과 시각이다.

CREATE TABLE goal_change_reservations (
    id             uuid        PRIMARY KEY,
    user_id        uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    field          text        NOT NULL CHECK (field IN ('AXIS', 'GOAL', 'WEEKLY_FREQUENCY')),
    previous_value jsonb       NOT NULL,
    new_value      jsonb       NOT NULL,
    changed_at     timestamptz NOT NULL,
    effective_on   date        NOT NULL CHECK (extract(isodow FROM effective_on) = 1),
    zone_id        text        NOT NULL CHECK (char_length(zone_id) > 0),
    status         text        NOT NULL CHECK (status IN ('PENDING', 'APPLIED', 'CANCELLED')),
    applied_at     timestamptz,
    cancelled_at   timestamptz,
    revision       bigint      NOT NULL CHECK (revision >= 0),
    updated_at     timestamptz NOT NULL,
    CONSTRAINT goal_change_reservations_id_user_id_key UNIQUE (id, user_id),
    CONSTRAINT goal_change_reservations_status_timestamps_check CHECK (
        (status = 'PENDING' AND applied_at IS NULL AND cancelled_at IS NULL)
        OR (status = 'APPLIED' AND applied_at IS NOT NULL AND cancelled_at IS NULL)
        OR (status = 'CANCELLED' AND cancelled_at IS NOT NULL AND applied_at IS NULL)
    )
);

CREATE INDEX goal_change_reservations_user_idx ON goal_change_reservations (user_id, changed_at);
-- 대기 중 예약은 항목마다 하나다. 같은 항목 재변경은 이전 예약을 취소하고 새로 만든다(data-model 3절).
CREATE UNIQUE INDEX goal_change_reservations_pending_key
    ON goal_change_reservations (user_id, field)
    WHERE status = 'PENDING';

CREATE TABLE measurement_results (
    id                          uuid             PRIMARY KEY,
    user_id                     uuid             NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    run_id                      uuid             NOT NULL,
    type                        text             NOT NULL CHECK (type IN ('FIRST', 'REASSESSMENT')),
    configuration               text             NOT NULL CHECK (configuration IN ('WALK_RUN', 'COMFORTABLE')),
    sustained_ms                bigint           NOT NULL CHECK (sustained_ms >= 0),
    distance_meters             double precision NOT NULL CHECK (distance_meters >= 0),
    comfortable_pace_sec_per_km double precision CHECK (comfortable_pace_sec_per_km > 0),
    end_reason                  text             NOT NULL
        CHECK (end_reason IN ('USER', 'STOP', 'GOAL', 'SAFETY_LIMIT', 'APP_EXIT', 'PERMISSION_REVOKED')),
    perceived_exertion          integer          CHECK (perceived_exertion BETWEEN 1 AND 5),
    valid                       boolean          NOT NULL,
    invalid_reason              text,
    measured_at                 timestamptz      NOT NULL,
    axis                        text             NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    goal                        jsonb,
    revision                    bigint           NOT NULL CHECK (revision >= 0),
    updated_at                  timestamptz      NOT NULL,
    CONSTRAINT measurement_results_run_id_key UNIQUE (run_id),
    CONSTRAINT measurement_results_id_user_id_key UNIQUE (id, user_id),
    CONSTRAINT measurement_results_run_fkey
        FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE,
    -- 유효면 체감 필수·사유 없음, 무효면 체감 없음·사유 필수(data-model 9절).
    CONSTRAINT measurement_results_validity_check CHECK (
        (valid AND perceived_exertion IS NOT NULL AND invalid_reason IS NULL)
        OR (NOT valid AND perceived_exertion IS NULL AND invalid_reason IS NOT NULL)
    )
);

CREATE INDEX measurement_results_user_idx ON measurement_results (user_id, measured_at);

CREATE TABLE ladder_reservations (
    id                     uuid        PRIMARY KEY,
    user_id                uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    measurement_id         uuid        NOT NULL,
    axis                   text        NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    goal                   jsonb,
    recommended_first_goal jsonb       NOT NULL,
    reason                 text        NOT NULL,
    recommended_pace       jsonb       NOT NULL,
    choice                 text        CHECK (choice IN ('DEFAULT', 'EASIER', 'KEEP')),
    selected_first_goal    jsonb,
    selected_at            timestamptz,
    boundary               text        NOT NULL CHECK (boundary IN ('INITIAL_SELECTION', 'NEXT_STAGE_RUN')),
    status                 text        NOT NULL
        CHECK (status IN ('AWAITING_SELECTION', 'RESERVED', 'APPLIED', 'CANCELLED', 'KEPT')),
    applied_ladder_id      uuid,
    start_stage_number     integer     CHECK (start_stage_number >= 1),
    applied_at             timestamptz,
    applied_week           date        CHECK (extract(isodow FROM applied_week) = 1),
    revision               bigint      NOT NULL CHECK (revision >= 0),
    updated_at             timestamptz NOT NULL,
    CONSTRAINT ladder_reservations_id_user_id_key UNIQUE (id, user_id),
    CONSTRAINT ladder_reservations_measurement_fkey
        FOREIGN KEY (measurement_id, user_id) REFERENCES measurement_results (id, user_id) ON DELETE CASCADE,
    -- KEEP은 재측정에서만 고를 수 있다(data-model 10절).
    CONSTRAINT ladder_reservations_keep_check CHECK (choice IS DISTINCT FROM 'KEEP' OR boundary = 'NEXT_STAGE_RUN'),
    CONSTRAINT ladder_reservations_selection_check CHECK (
        status NOT IN ('RESERVED', 'APPLIED', 'KEPT')
        OR (choice IS NOT NULL AND selected_first_goal IS NOT NULL AND selected_at IS NOT NULL)
    ),
    CONSTRAINT ladder_reservations_awaiting_check CHECK (
        status <> 'AWAITING_SELECTION' OR (choice IS NULL AND selected_first_goal IS NULL AND selected_at IS NULL)
    ),
    CONSTRAINT ladder_reservations_kept_check CHECK (status <> 'KEPT' OR choice = 'KEEP'),
    CONSTRAINT ladder_reservations_applied_check CHECK (
        status <> 'APPLIED'
        OR (applied_ladder_id IS NOT NULL AND start_stage_number IS NOT NULL
            AND applied_at IS NOT NULL AND applied_week IS NOT NULL)
    )
);

CREATE INDEX ladder_reservations_user_idx ON ladder_reservations (user_id);

CREATE TABLE stage_states (
    user_id               uuid        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    current_stage_number  integer     NOT NULL CHECK (current_stage_number >= 1),
    reached_at            timestamptz NOT NULL,
    axis                  text        NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    maintenance_goal      jsonb       NOT NULL,
    challenge_goal        jsonb       NOT NULL,
    target_pace           jsonb       NOT NULL,
    ladder_id             uuid        NOT NULL,
    first_stage_number    integer     NOT NULL CHECK (first_stage_number >= 1),
    first_stage_goal      jsonb       NOT NULL,
    assessment_id         uuid        NOT NULL,
    weekly_completed_runs integer     NOT NULL CHECK (weekly_completed_runs >= 0),
    belonging_week        date        NOT NULL CHECK (extract(isodow FROM belonging_week) = 1),
    revision              bigint      NOT NULL CHECK (revision >= 0),
    updated_at            timestamptz NOT NULL,
    CONSTRAINT stage_states_stage_number_check CHECK (current_stage_number >= first_stage_number),
    CONSTRAINT stage_states_assessment_fkey
        FOREIGN KEY (assessment_id, user_id) REFERENCES measurement_results (id, user_id)
);

CREATE TABLE ladder_replacement_history (
    id                          uuid        PRIMARY KEY,
    user_id                     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    previous_ladder_id          uuid        NOT NULL,
    new_ladder_id               uuid        NOT NULL,
    reason                      text        NOT NULL CHECK (reason IN ('REASSESSMENT', 'GOAL_CHANGE')),
    reference_run_id            uuid,
    goal_change_reservation_id  uuid,
    selected_at                 timestamptz NOT NULL,
    applied_at                  timestamptz NOT NULL,
    applied_week                date        NOT NULL CHECK (extract(isodow FROM applied_week) = 1),
    previous_last_stage_number  integer     NOT NULL CHECK (previous_last_stage_number >= 1),
    new_start_stage_number      integer     NOT NULL,
    new_axis                    text        NOT NULL CHECK (new_axis IN ('DURATION', 'DISTANCE', 'RECORD', 'WEIGHT')),
    new_goal                    jsonb       NOT NULL,
    revision                    bigint      NOT NULL CHECK (revision >= 0),
    updated_at                  timestamptz NOT NULL,
    CONSTRAINT ladder_replacement_history_reference_run_fkey
        FOREIGN KEY (reference_run_id, user_id) REFERENCES runs (id, user_id),
    CONSTRAINT ladder_replacement_history_goal_change_fkey
        FOREIGN KEY (goal_change_reservation_id, user_id) REFERENCES goal_change_reservations (id, user_id),
    -- 교체 사다리는 적용 당시 마지막 단계 +1에서 시작한다(data-model 11절).
    CONSTRAINT ladder_replacement_history_start_check CHECK (new_start_stage_number = previous_last_stage_number + 1),
    CONSTRAINT ladder_replacement_history_reason_reference_check CHECK (
        (reason = 'REASSESSMENT' AND reference_run_id IS NOT NULL)
        OR (reason = 'GOAL_CHANGE' AND goal_change_reservation_id IS NOT NULL)
    )
);

CREATE INDEX ladder_replacement_history_user_idx ON ladder_replacement_history (user_id, applied_at);

-- 교체 이력은 append-only다. 행 삭제는 계정 삭제(cascade)에서만 일어난다.
CREATE FUNCTION ladder_replacement_history_forbid_update() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'ladder_replacement_history is append-only' USING ERRCODE = 'check_violation';
END;
$$;

CREATE TRIGGER ladder_replacement_history_append_only
    BEFORE UPDATE ON ladder_replacement_history
    FOR EACH ROW EXECUTE FUNCTION ladder_replacement_history_forbid_update();
