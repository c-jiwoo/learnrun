-- 004 stage-2.0.0 여정(data-model 1절, stage-api 2.0.0, T140). 사다리 한 행이 여정 하나다.
-- 기존 stage-1.x 행은 새 열을 모두 null로 두고 이전 제약 그대로 읽는다. 새 열이 채워진 행(journey_id IS NOT NULL)만
-- 여정 제약을 따른다. 단계 수·첫 칸 재계산, 세계 기록 범위, 근거 행 대조는 StageRuleValidator가 맡는다.

-- 여정 행의 목표 모양. 시간 고정은 durationMs(늘리기면 그 시간 안 distanceMeters), 거리 고정은 distanceMeters(줄이기면
-- targetTimeMs)다. 버티기는 고정 축 값만 둔다. 버티기 1단계는 측정의 최대 연속 값 × 0.9라 고정값 범위 아래로 내려갈 수 있다.
CREATE FUNCTION stage_journey_goal_valid(goal jsonb, axis text, kind text) RETURNS boolean
    LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
$$
    SELECT COALESCE(
        jsonb_typeof(goal) = 'object' AND goal ->> 'axis' = axis AND (
            (axis = 'DURATION'
                AND jsonb_typeof(goal -> 'durationMs') = 'number'
                AND (goal ->> 'durationMs')::numeric > 0
                AND (goal ->> 'durationMs')::numeric <= 7200000
                AND ((kind = 'EXTEND'
                        AND goal - ARRAY['axis', 'durationMs', 'distanceMeters'] = '{}'::jsonb
                        AND jsonb_typeof(goal -> 'distanceMeters') = 'number'
                        AND (goal ->> 'distanceMeters')::numeric > 0)
                    OR (kind = 'HOLD' AND goal - ARRAY['axis', 'durationMs'] = '{}'::jsonb)))
            OR (axis = 'DISTANCE'
                AND jsonb_typeof(goal -> 'distanceMeters') = 'number'
                AND (goal ->> 'distanceMeters')::numeric > 0
                AND (goal ->> 'distanceMeters')::numeric <= 42195
                AND ((kind = 'REDUCE'
                        AND goal - ARRAY['axis', 'distanceMeters', 'targetTimeMs'] = '{}'::jsonb
                        AND jsonb_typeof(goal -> 'targetTimeMs') = 'number'
                        AND (goal ->> 'targetTimeMs')::numeric >= 1)
                    OR (kind = 'HOLD' AND goal - ARRAY['axis', 'distanceMeters'] = '{}'::jsonb)))
        ), false);
$$;

ALTER TABLE stage_ladders
    ADD COLUMN journey_id                   uuid,
    ADD COLUMN journey_index                integer CHECK (journey_index >= 1),
    ADD COLUMN kind                         text CHECK (kind IN ('EXTEND', 'REDUCE', 'HOLD')),
    ADD COLUMN fixed_duration_ms            bigint CHECK (fixed_duration_ms BETWEEN 60000 AND 7200000),
    ADD COLUMN final_target_distance_meters double precision CHECK (
        final_target_distance_meters > 0 AND final_target_distance_meters < 'Infinity'::double precision),
    ADD COLUMN final_target_record_ms       bigint CHECK (final_target_record_ms >= 1),
    ADD COLUMN journey_goal                 jsonb,
    ADD COLUMN intermediate_goal            boolean,
    ADD COLUMN previous_ladder_id           uuid,
    ADD COLUMN start_vdot                   double precision CHECK (
        start_vdot > 0 AND start_vdot < 'Infinity'::double precision),
    ADD COLUMN first_gap                    double precision CHECK (
        first_gap >= 0 AND first_gap < 'Infinity'::double precision),
    ADD CONSTRAINT stage_ladders_previous_ladder_fkey
        FOREIGN KEY (previous_ladder_id, user_id) REFERENCES stage_ladders (id, user_id),
    ADD CONSTRAINT stage_ladders_previous_ladder_self_check CHECK (previous_ladder_id <> id);

-- 여정과 사다리는 1:1이다.
CREATE UNIQUE INDEX stage_ladders_journey_id_key ON stage_ladders (journey_id) WHERE journey_id IS NOT NULL;

ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_source_kind_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_source_kind_check CHECK (
    source IN ('FIRST_ASSESSMENT', 'NEXT_JOURNEY', 'GOAL_CHANGE', 'REASSESSMENT', 'LEGACY_RESET')
);

-- stage-1.x 행은 여정 열이 모두 비고 이전 근거만 쓴다. 여정 행은 머리 값(id·번호·종류·여정 목표·중간 목표 여부·첫 칸)을 모두 채운다.
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_journey_fields_check CHECK (
    (journey_id IS NULL
        AND journey_index IS NULL AND kind IS NULL AND fixed_duration_ms IS NULL
        AND final_target_distance_meters IS NULL AND final_target_record_ms IS NULL
        AND journey_goal IS NULL AND intermediate_goal IS NULL AND previous_ladder_id IS NULL
        AND start_vdot IS NULL AND first_gap IS NULL
        AND source IN ('FIRST_ASSESSMENT', 'REASSESSMENT', 'GOAL_CHANGE'))
    OR (journey_id IS NOT NULL
        AND journey_index IS NOT NULL AND kind IS NOT NULL AND journey_goal IS NOT NULL
        AND intermediate_goal IS NOT NULL AND first_gap IS NOT NULL
        AND axis IN ('DURATION', 'DISTANCE')
        AND first_stage_number = 1
        -- 늘리기는 시간 고정, 줄이기는 거리 고정만 쓴다. 버티기는 둘 다 된다.
        AND ((kind = 'EXTEND' AND axis = 'DURATION') OR (kind = 'REDUCE' AND axis = 'DISTANCE') OR kind = 'HOLD')
        -- 고정 시간과 최종 목표 거리는 시간 고정, 최종 목표 기록은 거리 고정에만 있다.
        AND ((axis = 'DURATION' AND fixed_duration_ms IS NOT NULL AND final_target_record_ms IS NULL)
            OR (axis = 'DISTANCE' AND fixed_duration_ms IS NULL AND final_target_distance_meters IS NULL))
        -- 늘리기·줄이기는 VDOT 점수 칸(1.0 이하), 버티기는 비율 칸(0.10 이하)이다. 단계가 하나면 칸이 0이다.
        AND ((kind = 'HOLD' AND start_vdot IS NULL AND first_gap <= 0.10)
            OR (kind <> 'HOLD' AND start_vdot IS NOT NULL AND first_gap <= 1.0))
        AND (first_gap = 0) = (max_stage_number = 1)
        -- 첫 측정과 기존 계정 처리는 첫 여정이라 직전 여정이 없다. 나머지는 직전 여정 + 1번째다.
        AND (source IN ('FIRST_ASSESSMENT', 'LEGACY_RESET')) = (previous_ladder_id IS NULL)
        AND (previous_ladder_id IS NULL) = (journey_index = 1)
        AND stage_journey_goal_valid(journey_goal, axis, kind))
);

-- 거리 고정 여정은 고정 거리를 target_distance_meters에 둔다(stage-1.x RECORD 목표 거리와 같은 자리).
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_target_distance_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_target_distance_check CHECK (
    (axis = 'RECORD' AND target_distance_meters IS NOT NULL
        AND target_distance_meters > 0 AND target_distance_meters < 'Infinity'::double precision)
    OR (axis = 'DISTANCE' AND journey_id IS NOT NULL AND target_distance_meters IS NOT NULL
        AND target_distance_meters BETWEEN 100 AND 42195)
    OR (axis = 'DISTANCE' AND journey_id IS NULL AND target_distance_meters IS NULL)
    OR (axis = 'DURATION' AND target_distance_meters IS NULL)
);

-- 여정 행의 1단계 목표는 여정 목표와 같은 모양이다. stage-1.x 행은 V22 규칙 그대로다.
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_goal_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_goal_check CHECK (
    (journey_id IS NOT NULL AND stage_journey_goal_valid(first_stage_goal, axis, kind))
    OR (journey_id IS NULL AND COALESCE(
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
    ))
);

-- NEXT_JOURNEY는 다음 목표 정하기의 profileChangeId와 마지막 단계를 깬 run(긴 휴식 뒤 다시 쟀으면 측정)을,
-- LEGACY_RESET은 마지막 적용 측정만 근거로 가진다(stage-api 2.0.0 StageLadderCreate).
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_source_references_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_source_references_check CHECK (
    (source IN ('FIRST_ASSESSMENT', 'REASSESSMENT')
        AND ladder_reservation_id IS NOT NULL AND goal_change_reservation_id IS NULL
        AND profile_change_id IS NULL AND basis_measurement_id IS NOT NULL)
    OR (source = 'GOAL_CHANGE' AND ladder_reservation_id IS NULL AND basis_run_id IS NOT NULL
        AND ((goal_change_reservation_id IS NOT NULL AND profile_change_id IS NULL)
            OR (goal_change_reservation_id IS NULL AND profile_change_id IS NOT NULL)))
    OR (source = 'NEXT_JOURNEY' AND ladder_reservation_id IS NULL AND goal_change_reservation_id IS NULL
        AND profile_change_id IS NOT NULL
        AND (basis_run_id IS NOT NULL OR basis_measurement_id IS NOT NULL))
    OR (source = 'LEGACY_RESET' AND ladder_reservation_id IS NULL AND goal_change_reservation_id IS NULL
        AND profile_change_id IS NULL AND basis_measurement_id IS NOT NULL)
);

-- 여정 행의 적용 프로필 목표는 1.6.0 Goal 모양(시간 고정 + 목표 거리, 거리 고정 + 목표 기록)을 받는다. stage-1.x 행은 V25 규칙 그대로다.
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_profile_goal_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_profile_goal_check CHECK (
    applied_profile_goal IS NULL
    OR (journey_id IS NOT NULL AND COALESCE(
        jsonb_typeof(applied_profile_goal) = 'object'
        AND applied_profile_goal ?& ARRAY['axis', 'goal', 'targetDistanceMeters']
        AND applied_profile_goal - ARRAY['axis', 'goal', 'targetDistanceMeters'] = '{}'::jsonb
        AND applied_profile_goal ->> 'axis' = axis
        AND (applied_profile_goal -> 'targetDistanceMeters' = 'null'::jsonb
            OR (jsonb_typeof(applied_profile_goal -> 'targetDistanceMeters') = 'number'
                AND (applied_profile_goal ->> 'targetDistanceMeters')::numeric > 0))
        AND (
            applied_profile_goal -> 'goal' = 'null'::jsonb
            OR (jsonb_typeof(applied_profile_goal -> 'goal') = 'object'
                AND applied_profile_goal -> 'goal' ->> 'axis' = axis
                AND (
                    (axis = 'DURATION'
                        AND (applied_profile_goal -> 'goal') - ARRAY['axis', 'durationMs', 'distanceMeters'] = '{}'::jsonb
                        AND jsonb_typeof(applied_profile_goal -> 'goal' -> 'durationMs') = 'number'
                        AND (applied_profile_goal -> 'goal' ->> 'durationMs')::numeric > 0
                        AND (NOT (applied_profile_goal -> 'goal') ? 'distanceMeters'
                            OR (jsonb_typeof(applied_profile_goal -> 'goal' -> 'distanceMeters') = 'number'
                                AND (applied_profile_goal -> 'goal' ->> 'distanceMeters')::numeric > 0)))
                    OR (axis = 'DISTANCE'
                        AND (applied_profile_goal -> 'goal') - ARRAY['axis', 'distanceMeters', 'targetTimeMs'] = '{}'::jsonb
                        AND jsonb_typeof(applied_profile_goal -> 'goal' -> 'distanceMeters') = 'number'
                        AND (applied_profile_goal -> 'goal' ->> 'distanceMeters')::numeric > 0
                        AND (NOT (applied_profile_goal -> 'goal') ? 'targetTimeMs'
                            OR (jsonb_typeof(applied_profile_goal -> 'goal' -> 'targetTimeMs') = 'number'
                                AND (applied_profile_goal -> 'goal' ->> 'targetTimeMs')::numeric >= 1)))
                )
            )
        ), false
    ))
    OR (journey_id IS NULL AND COALESCE(
        jsonb_typeof(applied_profile_goal) = 'object'
        AND applied_profile_goal ?& ARRAY['axis', 'goal', 'targetDistanceMeters']
        AND applied_profile_goal - ARRAY['axis', 'goal', 'targetDistanceMeters'] = '{}'::jsonb
        AND applied_profile_goal ->> 'axis' = axis
        AND (
            (axis = 'RECORD'
                AND jsonb_typeof(applied_profile_goal -> 'targetDistanceMeters') = 'number'
                AND (applied_profile_goal ->> 'targetDistanceMeters')::numeric > 0)
            OR (axis <> 'RECORD' AND applied_profile_goal -> 'targetDistanceMeters' = 'null'::jsonb)
        )
        AND (
            applied_profile_goal -> 'goal' = 'null'::jsonb
            OR (jsonb_typeof(applied_profile_goal -> 'goal') = 'object'
                AND applied_profile_goal -> 'goal' ->> 'axis' = axis
                AND (
                    (axis = 'DURATION'
                        AND (applied_profile_goal -> 'goal') - ARRAY['axis', 'durationMs'] = '{}'::jsonb
                        AND jsonb_typeof(applied_profile_goal -> 'goal' -> 'durationMs') = 'number'
                        AND (applied_profile_goal -> 'goal' ->> 'durationMs')::numeric > 0)
                    OR (axis = 'DISTANCE'
                        AND (applied_profile_goal -> 'goal') - ARRAY['axis', 'distanceMeters'] = '{}'::jsonb
                        AND jsonb_typeof(applied_profile_goal -> 'goal' -> 'distanceMeters') = 'number'
                        AND (applied_profile_goal -> 'goal' ->> 'distanceMeters')::numeric > 0)
                    OR (axis = 'RECORD'
                        AND (applied_profile_goal -> 'goal') - ARRAY['axis', 'distanceMeters', 'targetTimeMs'] = '{}'::jsonb
                        AND jsonb_typeof(applied_profile_goal -> 'goal' -> 'distanceMeters') = 'number'
                        AND (applied_profile_goal -> 'goal' ->> 'distanceMeters')::numeric
                            = (applied_profile_goal ->> 'targetDistanceMeters')::numeric
                        AND (NOT (applied_profile_goal -> 'goal') ? 'targetTimeMs'
                            OR applied_profile_goal -> 'goal' -> 'targetTimeMs' = 'null'::jsonb
                            OR (jsonb_typeof(applied_profile_goal -> 'goal' -> 'targetTimeMs') = 'number'
                                AND (applied_profile_goal -> 'goal' ->> 'targetTimeMs')::numeric > 0)))
                )
            )
        ), false
    ))
);
