-- 004 data-model 2절. run 목록은 uuid[] 집합으로 저장하고 완료 수는 그 크기로 유지한다.
-- 배열 원소의 계정·소속 주·인정 여부와 합집합 병합은 Phase 9 서비스에서 검사한다.
CREATE FUNCTION stage_recognized_run_ids_are_set(ids uuid[]) RETURNS boolean
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS
$$
    SELECT cardinality(ids) = count(DISTINCT run_id) FROM unnest(ids) AS runs(run_id);
$$;

CREATE TABLE weekly_run_guides (
    user_id                  uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    week_start               date        NOT NULL CHECK (extract(isodow FROM week_start) = 1),
    zone_id                  text        NOT NULL CHECK (char_length(btrim(zone_id)) > 0),
    weekly_frequency         integer     NOT NULL CHECK (weekly_frequency BETWEEN 2 AND 5),
    axis                     text        NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE', 'RECORD')),
    slot_kinds               text[]      NOT NULL,
    recognized_run_ids       uuid[]      NOT NULL DEFAULT '{}',
    completed_runs           integer     GENERATED ALWAYS AS (cardinality(recognized_run_ids)) STORED NOT NULL,
    lower_stage_suggested_at timestamptz,
    created_at               timestamptz NOT NULL,
    revision                 bigint      NOT NULL DEFAULT 0 CHECK (revision >= 0),
    updated_at               timestamptz NOT NULL,
    PRIMARY KEY (user_id, week_start),
    CONSTRAINT weekly_run_guides_slots_check CHECK (
        array_ndims(slot_kinds) = 1 AND array_lower(slot_kinds, 1) = 1
        AND cardinality(slot_kinds) = weekly_frequency
        AND slot_kinds <@ ARRAY['MAINTENANCE', 'CHALLENGE', 'INTERVAL']::text[]
        AND array_position(slot_kinds, NULL) IS NULL
    ),
    CONSTRAINT weekly_run_guides_runs_check CHECK (
        (cardinality(recognized_run_ids) = 0
            OR (array_ndims(recognized_run_ids) = 1 AND array_lower(recognized_run_ids, 1) = 1))
        AND stage_recognized_run_ids_are_set(recognized_run_ids)
    )
);
