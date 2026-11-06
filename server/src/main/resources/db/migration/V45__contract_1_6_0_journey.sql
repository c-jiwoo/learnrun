-- 공통 계약 1.6.0 여정(data-model 4-1·3·8-1·10·11절, 001 T226)
-- 기존 행의 새 열은 null로 두고 다시 계산하지 않는다. 1.6.0 전 값(RECORD·EASIER·KEEP·RESERVED·KEPT·NEXT_STAGE_RUN)은
-- 이전 행을 읽기 위해 CHECK에 그대로 남기고, 새 행 거절은 기반 상태 동기화 검증(T227)이 맡는다.

-- 여정 머리. 스테이지 목록(stage_ladders)은 004 소유이고 이 행이 ladder_id로 가리킨다.
CREATE TABLE journeys (
    id             uuid        PRIMARY KEY,
    user_id        uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind           text        NOT NULL CHECK (kind IN ('EXTEND', 'REDUCE', 'HOLD')),
    axis           text        NOT NULL CHECK (axis IN ('DURATION', 'DISTANCE')),
    fixed_goal     jsonb       NOT NULL,
    final_goal     jsonb       NOT NULL,
    ladder_id      uuid        NOT NULL,
    stage_count    integer     NOT NULL CHECK (stage_count BETWEEN 1 AND 30),
    start_basis    text        NOT NULL CHECK (start_basis IN ('MEASUREMENT', 'PREVIOUS_JOURNEY', 'GOAL_CHANGE')),
    start_basis_id uuid,
    started_at     timestamptz NOT NULL,
    ended_at       timestamptz,
    end_reason     text        CHECK (end_reason IN ('NEXT_JOURNEY', 'GOAL_CHANGE', 'REASSESSMENT')),
    revision       bigint      NOT NULL CHECK (revision >= 0),
    updated_at     timestamptz NOT NULL,
    CONSTRAINT journeys_id_user_id_key UNIQUE (id, user_id),
    -- 늘리기는 시간 고정, 줄이기는 거리 고정만 쓴다. 버티기는 둘 다 된다.
    CONSTRAINT journeys_kind_axis_check CHECK (
        (kind = 'EXTEND' AND axis = 'DURATION')
        OR (kind = 'REDUCE' AND axis = 'DISTANCE')
        OR kind = 'HOLD'
    ),
    -- 끝나면 종료 시각과 사유를 함께 채운다.
    CONSTRAINT journeys_end_check CHECK ((ended_at IS NULL) = (end_reason IS NULL)),
    CONSTRAINT journeys_ended_after_started_check CHECK (ended_at IS NULL OR ended_at >= started_at)
);

-- 진행 중(ended_at IS NULL) 여정은 사용자당 하나다.
CREATE UNIQUE INDEX journeys_user_active_key ON journeys (user_id) WHERE ended_at IS NULL;
CREATE INDEX journeys_user_idx ON journeys (user_id, started_at);

-- 현재 스테이지가 속한 여정. 1.6.0 전 stage는 둘 다 null이다.
ALTER TABLE stage_states
    ADD COLUMN journey_id   uuid,
    ADD COLUMN journey_kind text CHECK (journey_kind IN ('EXTEND', 'REDUCE', 'HOLD')),
    ADD CONSTRAINT stage_states_journey_check CHECK ((journey_id IS NULL) = (journey_kind IS NULL));

-- 측정 당시 004 스테이지 규칙 버전(T240). 1.6.0 전 측정은 null이다. run 시작 쪽 값은 runs.start_snapshot JSONB에 있다.
ALTER TABLE measurement_results
    ADD COLUMN stage_rule_version text CHECK (char_length(btrim(stage_rule_version)) > 0);

-- 측정으로 여정을 만든 확인. 1.6.0 전 예약은 둘 다 null이다.
ALTER TABLE ladder_reservations
    ADD COLUMN applied_journey_id uuid,
    ADD COLUMN journey_kind       text CHECK (journey_kind IN ('EXTEND', 'REDUCE', 'HOLD'));

-- 여정 전환 이력(이전 이름 사다리 교체 이력).
ALTER TABLE ladder_replacement_history
    ADD COLUMN previous_journey_id      uuid,
    ADD COLUMN new_journey_id           uuid,
    ADD COLUMN new_journey_kind         text CHECK (new_journey_kind IN ('EXTEND', 'REDUCE', 'HOLD')),
    ADD COLUMN reference_measurement_id uuid,
    ADD CONSTRAINT ladder_replacement_history_reference_measurement_fkey
        FOREIGN KEY (reference_measurement_id, user_id) REFERENCES measurement_results (id, user_id),
    ADD CONSTRAINT ladder_replacement_history_new_journey_check
        CHECK ((new_journey_id IS NULL) = (new_journey_kind IS NULL)),
    -- NEXT_JOURNEY는 1.6.0에 생긴 사유라 이전 여정과 새 여정이 항상 있다.
    ADD CONSTRAINT ladder_replacement_history_next_journey_check
        CHECK (reason <> 'NEXT_JOURNEY' OR (new_journey_id IS NOT NULL AND previous_journey_id IS NOT NULL));

ALTER TABLE ladder_replacement_history DROP CONSTRAINT ladder_replacement_history_reason_check;
ALTER TABLE ladder_replacement_history ADD CONSTRAINT ladder_replacement_history_reason_check
    CHECK (reason IN ('REASSESSMENT', 'GOAL_CHANGE', 'NEXT_JOURNEY'));

-- 새 여정은 스테이지 1에서 시작한다. 여정이 없는 1.6.0 전 행만 이어 붙인 번호(마지막 단계 +1)로 본다.
ALTER TABLE ladder_replacement_history DROP CONSTRAINT ladder_replacement_history_start_check;
ALTER TABLE ladder_replacement_history ADD CONSTRAINT ladder_replacement_history_start_check CHECK (
    (new_journey_id IS NOT NULL AND new_start_stage_number = 1)
    OR (new_journey_id IS NULL AND new_start_stage_number = previous_last_stage_number + 1)
);

-- NEXT_JOURNEY는 직전 여정에서 마지막으로 깬 run이 필요하다. 즉시 목표 변경은 깬 run이 없으면 마지막 유효 측정을 근거로 쓴다.
ALTER TABLE ladder_replacement_history DROP CONSTRAINT ladder_replacement_history_reason_reference_check;
ALTER TABLE ladder_replacement_history ADD CONSTRAINT ladder_replacement_history_reason_reference_check CHECK (
    (reason = 'REASSESSMENT' AND reference_run_id IS NOT NULL AND profile_change_id IS NULL)
    OR (reason = 'GOAL_CHANGE'
        AND ((goal_change_reservation_id IS NOT NULL AND profile_change_id IS NULL)
            OR (goal_change_reservation_id IS NULL AND profile_change_id IS NOT NULL
                AND (reference_run_id IS NOT NULL OR reference_measurement_id IS NOT NULL))))
    OR (reason = 'NEXT_JOURNEY' AND reference_run_id IS NOT NULL
        AND goal_change_reservation_id IS NULL AND profile_change_id IS NULL)
);

-- 시간 고정 늘리기 여정에서 이동 시간이 고정 시간에 처음 닿았을 때까지 달린 거리(009가 보충한다).
-- 고정 시간에 닿지 못했거나 유효 자료가 없으면 행이 없다.
CREATE TABLE run_fixed_time_distance_measurements (
    run_id            uuid             PRIMARY KEY REFERENCES runs (id) ON DELETE CASCADE,
    fixed_duration_ms bigint           NOT NULL CHECK (fixed_duration_ms > 0),
    distance_meters   double precision NOT NULL CHECK (distance_meters >= 0),
    reached_at        timestamptz      NOT NULL,
    calculated_at     timestamptz      NOT NULL,
    rule_version      text             NOT NULL
);
