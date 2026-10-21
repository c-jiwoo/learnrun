-- 004 data-model 1절. 단계 목표는 첫 목표와 rule_version으로 계산한다.
-- 단계 번호는 교체 때 이어 붙이며, 30단계 제한은 사다리 안의 개수에만 적용한다.
CREATE TABLE stage_ladders (
    id                         uuid             PRIMARY KEY,
    user_id                    uuid             NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    axis                       text             NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD')),
    target_distance_meters     double precision,
    source                     text             NOT NULL
        CONSTRAINT stage_ladders_source_kind_check CHECK (source IN ('FIRST_ASSESSMENT', 'REASSESSMENT', 'GOAL_CHANGE')),
    ladder_reservation_id      uuid,
    goal_change_reservation_id uuid,
    basis_run_id               uuid,
    basis_measurement_id       uuid,
    first_stage_number         integer          NOT NULL CHECK (first_stage_number >= 1),
    first_stage_goal           jsonb            NOT NULL,
    first_pace_range           jsonb            NOT NULL,
    max_stage_number           integer          NOT NULL,
    rule_version               text             NOT NULL CHECK (char_length(btrim(rule_version)) > 0),
    created_at                 timestamptz      NOT NULL,
    applied_at                 timestamptz      NOT NULL,
    revision                   bigint           NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at                 timestamptz      NOT NULL,
    CONSTRAINT stage_ladders_id_user_id_key UNIQUE (id, user_id),
    CONSTRAINT stage_ladders_reservation_fkey
        FOREIGN KEY (ladder_reservation_id, user_id) REFERENCES ladder_reservations (id, user_id),
    CONSTRAINT stage_ladders_goal_change_fkey
        FOREIGN KEY (goal_change_reservation_id, user_id) REFERENCES goal_change_reservations (id, user_id),
    CONSTRAINT stage_ladders_basis_run_fkey
        FOREIGN KEY (basis_run_id, user_id) REFERENCES runs (id, user_id),
    CONSTRAINT stage_ladders_basis_measurement_fkey
        FOREIGN KEY (basis_measurement_id, user_id) REFERENCES measurement_results (id, user_id),
    CONSTRAINT stage_ladders_stage_count_check CHECK (
        max_stage_number::bigint - first_stage_number::bigint BETWEEN 0 AND 29
    ),
    CONSTRAINT stage_ladders_source_references_check CHECK (
        (source IN ('FIRST_ASSESSMENT', 'REASSESSMENT')
            AND ladder_reservation_id IS NOT NULL AND goal_change_reservation_id IS NULL
            AND basis_measurement_id IS NOT NULL)
        OR (source = 'GOAL_CHANGE' AND goal_change_reservation_id IS NOT NULL
            AND ladder_reservation_id IS NULL AND basis_run_id IS NOT NULL)
    ),
    CONSTRAINT stage_ladders_initial_number_check CHECK (
        source <> 'FIRST_ASSESSMENT' OR first_stage_number = 1
    ),
    CONSTRAINT stage_ladders_target_distance_check CHECK (
        (axis = 'RECORD' AND target_distance_meters IS NOT NULL
            AND target_distance_meters > 0 AND target_distance_meters < 'Infinity'::double precision)
        OR (axis <> 'RECORD' AND target_distance_meters IS NULL)
    ),
    CONSTRAINT stage_ladders_goal_check CHECK (COALESCE(
        jsonb_typeof(first_stage_goal) = 'object' AND first_stage_goal ->> 'axis' = axis AND (
            (axis = 'DURATION'
                AND first_stage_goal - ARRAY['axis', 'durationMs'] = '{}'::jsonb
                AND jsonb_typeof(first_stage_goal -> 'durationMs') = 'number'
                AND (first_stage_goal ->> 'durationMs')::numeric BETWEEN 60000 AND 7200000)
            OR (axis = 'DISTANCE'
                AND first_stage_goal - ARRAY['axis', 'distanceMeters'] = '{}'::jsonb
                AND jsonb_typeof(first_stage_goal -> 'distanceMeters') = 'number'
                AND (first_stage_goal ->> 'distanceMeters')::numeric BETWEEN 100 AND 42195)
            OR (axis = 'RECORD'
                AND first_stage_goal - ARRAY['axis', 'distanceMeters', 'targetTimeMs'] = '{}'::jsonb
                AND jsonb_typeof(first_stage_goal -> 'distanceMeters') = 'number'
                AND (first_stage_goal ->> 'distanceMeters')::double precision = target_distance_meters
                AND jsonb_typeof(first_stage_goal -> 'targetTimeMs') = 'number'
                AND (first_stage_goal ->> 'targetTimeMs')::numeric >= 1000)
        ), false
    )),
    CONSTRAINT stage_ladders_pace_check CHECK (COALESCE(
        jsonb_typeof(first_pace_range) = 'object'
        AND first_pace_range - ARRAY['fastSecPerKm', 'slowSecPerKm'] = '{}'::jsonb
        AND jsonb_typeof(first_pace_range -> 'fastSecPerKm') = 'number'
        AND jsonb_typeof(first_pace_range -> 'slowSecPerKm') = 'number'
        AND (first_pace_range ->> 'fastSecPerKm')::numeric > 0
        AND (first_pace_range ->> 'fastSecPerKm')::numeric <= (first_pace_range ->> 'slowSecPerKm')::numeric,
        false
    ))
);

CREATE INDEX stage_ladders_user_applied_at_idx ON stage_ladders (user_id, applied_at);
