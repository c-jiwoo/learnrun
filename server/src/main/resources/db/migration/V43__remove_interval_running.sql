-- 인터벌 러닝(007) 제거(2026-11-05 제품 결정, 007 tasks T050). 이미 저장한 인터벌 기록은 유지 달리기로 바꿔 남긴다.
-- 거리·시간·페이스·경로·report·판정·완료 여부는 그대로 두고 종류 이름과 인터벌 전용 값(구간·요약·구간 달성률 통과)만 바꾼다.
-- 이미 받은 XP 양과 스테이지 완료 수는 다시 계산하지 않는다. 종류 이름만 바꾼다.
-- V2·V27의 열 CHECK는 이름을 주지 않아 PostgreSQL 기본 이름({표}_{열}_check)을 쓴다.

-- 1) run: 종류를 MAINTENANCE로 바꾸고 tracking JSONB에서 인터벌 키를 뺀다.
-- 서버 ObjectMapper는 모르는 키를 받지 않으므로(fail-on-unknown-properties) 1.0.0부터 모든 tracking에 있던
-- intervals 키(대부분 null)도 종류와 상관없이 지운다.
-- report.passed는 인터벌 빠른 구간 달성률로 낸 007 판정이라 전체 비율(inRangeTimeRatio)이 없으면 같이 비운다.
-- 유지 달리기 report는 비율 없이 통과 값을 둘 수 없어서(ReportConsistencyValidator) 그대로 두면 나중 report 수정이 거절된다.
UPDATE runs
SET kind = 'MAINTENANCE',
    start_snapshot = jsonb_set(start_snapshot, '{kind}', '"MAINTENANCE"'),
    report = CASE
                 WHEN report IS NOT NULL AND jsonb_typeof(report -> 'inRangeTimeRatio') IS DISTINCT FROM 'number'
                     THEN jsonb_set(report, '{passed}', 'null')
                 ELSE report
             END
WHERE kind = 'INTERVAL';

UPDATE runs
SET tracking = tracking - 'intervals' - 'intervalSummary'
WHERE tracking IS NOT NULL AND (tracking ? 'intervals' OR tracking ? 'intervalSummary');

ALTER TABLE runs
    DROP CONSTRAINT runs_kind_check,
    ADD CONSTRAINT runs_kind_check CHECK (kind IN ('ASSESSMENT', 'MAINTENANCE', 'CHALLENGE'));

-- 2) XP: 받은 양(10)은 그대로 두고 종류와 사유 이름만 유지 달리기로 바꾼다. rule_version도 받은 때 값을 둔다.
-- 앱이 증분 조회로 바뀐 행을 다시 받도록 change_seq를 새로 받는다.
UPDATE xp_awards
SET run_kind   = 'MAINTENANCE',
    lines      = (
        SELECT jsonb_agg(
                   CASE WHEN line ->> 'reason' = 'INTERVAL_COMPLETE'
                        THEN jsonb_set(line, '{reason}', '"MAINTENANCE_COMPLETE"')
                        ELSE line END
                   ORDER BY ord)
        FROM jsonb_array_elements(lines) WITH ORDINALITY AS l(line, ord)
    ),
    revision   = revision + 1,
    updated_at = now(),
    change_seq = nextval('engagement_change_seq')
WHERE run_kind = 'INTERVAL' OR lines @> '[{"reason": "INTERVAL_COMPLETE"}]';

ALTER TABLE xp_awards
    DROP CONSTRAINT xp_awards_run_kind_check,
    ADD CONSTRAINT xp_awards_run_kind_check CHECK (run_kind IN ('ASSESSMENT', 'MAINTENANCE', 'CHALLENGE'));

-- 3) 알림 기록: 보여 준 달리기 종류.
UPDATE reminder_logs SET run_kind_shown = 'MAINTENANCE' WHERE run_kind_shown = 'INTERVAL';

ALTER TABLE reminder_logs
    DROP CONSTRAINT reminder_logs_run_kind_shown_check,
    ADD CONSTRAINT reminder_logs_run_kind_shown_check CHECK (run_kind_shown IN ('MAINTENANCE', 'CHALLENGE'));

-- 4) 주간 안내: 칸 종류만 바꾼다. 인정한 run 목록과 완료 수(recognized_run_ids)는 그대로다.
UPDATE weekly_run_guides
SET slot_kinds = array_replace(slot_kinds, 'INTERVAL', 'MAINTENANCE')
WHERE 'INTERVAL' = ANY (slot_kinds);

ALTER TABLE weekly_run_guides DROP CONSTRAINT weekly_run_guides_slots_check;
ALTER TABLE weekly_run_guides ADD CONSTRAINT weekly_run_guides_slots_check CHECK (
    array_ndims(slot_kinds) = 1 AND array_lower(slot_kinds, 1) = 1
    AND cardinality(slot_kinds) = weekly_frequency
    AND slot_kinds <@ ARRAY['MAINTENANCE', 'CHALLENGE']::text[]
    AND array_position(slot_kinds, NULL) IS NULL
);

-- 5) 학습 데이터: 시작 조건의 종류를 run과 맞춘다.
UPDATE training.training_records
SET start_conditions = jsonb_set(start_conditions, '{kind}', '"MAINTENANCE"')
WHERE start_conditions ->> 'kind' = 'INTERVAL';

-- 6) 018 주간 리포트: 짚어보기 카드의 종류를 run과 맞춘다. 카드의 판정·거리는 그때 저장한 값을 그대로 둔다(018 FR-018).
-- 앱이 증분 조회로 다시 받도록 계정별 change_seq를 그 계정 최댓값 뒤로 새로 받는다.
WITH targets AS (
    SELECT w.user_id,
           w.week_start,
           (SELECT max(m.change_seq) FROM weekly_reports m WHERE m.user_id = w.user_id)
               + row_number() OVER (PARTITION BY w.user_id ORDER BY w.week_start) AS seq
    FROM weekly_reports w
    WHERE w.picks @> '[{"kind": "INTERVAL"}]'
)
UPDATE weekly_reports r
SET picks      = (
        SELECT jsonb_agg(
                   CASE WHEN pick ->> 'kind' = 'INTERVAL'
                        THEN jsonb_set(pick, '{kind}', '"MAINTENANCE"')
                        ELSE pick END
                   ORDER BY ord)
        FROM jsonb_array_elements(r.picks) WITH ORDINALITY AS p(pick, ord)
    ),
    revision   = r.revision + 1,
    change_seq = t.seq,
    updated_at = now()
FROM targets t
WHERE r.user_id = t.user_id AND r.week_start = t.week_start;

-- 010 피드백 요청·표본의 input_summary는 그때 외부로 보낸 값의 기록이라 바꾸지 않는다(JsonNode로만 읽고 보관 기간 뒤 지운다).
