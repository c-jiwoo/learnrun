-- 즉시 프로필 변경은 대기 예약을 만들지 않는다. 기존 행의 근거는 미확인으로 보존한다.
ALTER TABLE stage_ladders
    ADD COLUMN profile_change_id uuid,
    ADD COLUMN applied_profile_goal jsonb;

ALTER TABLE stage_ladders DROP CONSTRAINT stage_ladders_source_references_check;
ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_source_references_check CHECK (
    (source IN ('FIRST_ASSESSMENT', 'REASSESSMENT')
        AND ladder_reservation_id IS NOT NULL AND goal_change_reservation_id IS NULL
        AND profile_change_id IS NULL AND basis_measurement_id IS NOT NULL)
    OR (source = 'GOAL_CHANGE' AND ladder_reservation_id IS NULL AND basis_run_id IS NOT NULL
        AND ((goal_change_reservation_id IS NOT NULL AND profile_change_id IS NULL)
            OR (goal_change_reservation_id IS NULL AND profile_change_id IS NOT NULL)))
);

ALTER TABLE stage_ladders ADD CONSTRAINT stage_ladders_profile_goal_check CHECK (
    applied_profile_goal IS NULL OR COALESCE(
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
    )
);

ALTER TABLE ladder_replacement_history ADD COLUMN profile_change_id uuid;
ALTER TABLE ladder_replacement_history DROP CONSTRAINT ladder_replacement_history_reason_reference_check;
ALTER TABLE ladder_replacement_history ADD CONSTRAINT ladder_replacement_history_reason_reference_check CHECK (
    (reason = 'REASSESSMENT' AND reference_run_id IS NOT NULL AND profile_change_id IS NULL)
    OR (reason = 'GOAL_CHANGE'
        AND ((goal_change_reservation_id IS NOT NULL AND profile_change_id IS NULL)
            OR (goal_change_reservation_id IS NULL AND profile_change_id IS NOT NULL AND reference_run_id IS NOT NULL)))
);
