-- 시작 뒤 24시간 넘게 종료되지 않은 run의 만료 시각(data-model 5·16절, T179). 행은 지우지 않는다.
-- 종료 tracking을 받으면 NULL로 되돌린다.
ALTER TABLE runs ADD COLUMN expired_at timestamptz;

-- 만료 배치는 종료·만료되지 않은 run만 시작 시각 순으로 훑는다.
CREATE INDEX runs_open_started_at_idx ON runs (started_at) WHERE ended_at IS NULL AND expired_at IS NULL;
