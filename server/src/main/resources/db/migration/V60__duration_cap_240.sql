-- S15P31E104-646: 고정 시간 상한을 120분(7200000ms)에서 240분(14400000ms)으로 올린다(002 FR-006, 004 FR-010).
-- 범위만 넓히므로 기존 행은 그대로 통과하고 데이터는 바꾸지 않는다. 나머지 조건은 V46 정의와 같다.

-- 여정 행 목표 모양(V46). CHECK가 이 함수를 부르므로 이름·인자를 그대로 두고 본문만 바꾼다.
CREATE OR REPLACE FUNCTION stage_journey_goal_valid(goal jsonb, axis text, kind text) RETURNS boolean
    LANGUAGE sql IMMUTABLE PARALLEL SAFE AS
$$
    SELECT COALESCE(
        jsonb_typeof(goal) = 'object' AND goal ->> 'axis' = axis AND (
            (axis = 'DURATION'
                AND jsonb_typeof(goal -> 'durationMs') = 'number'
                AND (goal ->> 'durationMs')::numeric > 0
                AND (goal ->> 'durationMs')::numeric <= 14400000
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

-- V46에서 열 CHECK로 이름 없이 만들어 Postgres 기본 이름(테이블_열_check)이 붙었다.
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_fixed_duration_ms_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_fixed_duration_ms_check CHECK (
    fixed_duration_ms BETWEEN 60000 AND 14400000
);

-- stage-1.x 행(journey_id IS NULL)의 시간 1단계 목표 상한도 StageRules.clamp에 맞춰 올린다.
ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_goal_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_goal_check CHECK (
    (journey_id IS NOT NULL AND stage_journey_goal_valid(first_stage_goal, axis, kind))
    OR (journey_id IS NULL AND COALESCE(
        jsonb_typeof(first_stage_goal) = 'object' AND first_stage_goal ->> 'axis' = axis AND (
            (axis = 'DURATION'
                AND first_stage_goal - ARRAY['axis', 'durationMs'] = '{}'::jsonb
                AND jsonb_typeof(first_stage_goal -> 'durationMs') = 'number'
                AND (first_stage_goal ->> 'durationMs')::numeric BETWEEN 60000 AND 14400000)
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
