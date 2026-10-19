-- 공통 계약 1.1.0: 선택 필드만 더하는 minor 개정(research 11절). 기존 열은 지우거나 이름을 바꾸지 않는다.

-- accountHint: 계정마다 만든 무작위 값의 SHA-256 앞 16자(hex). 이미 있는 계정은 여기서 채운다.
ALTER TABLE users ADD COLUMN account_hint text;
UPDATE users
SET account_hint = substr(encode(sha256(convert_to(gen_random_uuid()::text || id::text, 'UTF8')), 'hex'), 1, 16)
WHERE account_hint IS NULL;
ALTER TABLE users ALTER COLUMN account_hint SET NOT NULL;
ALTER TABLE users ADD CONSTRAINT users_account_hint_check CHECK (account_hint ~ '^[0-9a-f]{16}$');

-- 첫 사용자는 휴대폰 위치가 없고 출발에 성공하면 005가 채운다.
ALTER TABLE user_profiles ALTER COLUMN default_phone_position DROP NOT NULL;

-- 최고 단계면 도전 목표가 없다(004 FR-010).
ALTER TABLE stage_states ALTER COLUMN challenge_goal DROP NOT NULL;

-- RECORD 축 유효 측정에서 003이 계산한 목표 거리 예상 기록.
ALTER TABLE measurement_results
    ADD COLUMN estimated_target_time_ms bigint CHECK (estimated_target_time_ms >= 1);

-- 여러 통증 부위. 1.0.0의 pain_area는 deprecated로 남긴다.
ALTER TABLE check_ins ADD COLUMN pain_areas text[] NOT NULL DEFAULT '{}';
UPDATE check_ins SET pain_areas = ARRAY[pain_area] WHERE pain AND pain_area IS NOT NULL AND pain_areas = '{}';
ALTER TABLE check_ins ADD CONSTRAINT check_ins_pain_areas_check CHECK (pain OR cardinality(pain_areas) = 0);

-- 004 인정·012 XP·011 조회가 쓰는 tracking 조회 열. 값은 run 동기화(T112)가 tracking JSONB에서 채운다.
ALTER TABLE runs ADD COLUMN completed boolean;
ALTER TABLE runs ADD COLUMN ended_at timestamptz;
ALTER TABLE runs ADD CONSTRAINT runs_ended_after_started_check CHECK (ended_at IS NULL OR ended_at >= started_at);
CREATE INDEX runs_user_ended_at_idx ON runs (user_id, ended_at);
CREATE INDEX runs_user_completed_idx ON runs (user_id, completed, belonging_week) WHERE ended_at IS NOT NULL;

ALTER TABLE runs DROP CONSTRAINT runs_contract_version_check;
ALTER TABLE runs ADD CONSTRAINT runs_contract_version_check CHECK (contract_version IN ('1.0.0', '1.1.0'));
