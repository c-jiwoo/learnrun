-- 자동 일시정지 제거(2026-11-06 제품 결정, Jira S15P31E104-459). 멈춤은 앱이 판정 제외 구간(STOPPED_EXCLUDED)으로만 남기고
-- 타이머는 사용자가 직접 누를 때만 멈춘다. 일시정지 종류는 MANUAL 하나만 남는다.
-- 서버 ObjectMapper는 모르는 키를 받지 않으므로(fail-on-unknown-properties) 저장된 JSON에서도 autoPause 키를 지운다.

-- 1) 프로필: 자동 일시정지 설정 열을 지운다.
ALTER TABLE user_profiles DROP COLUMN auto_pause;

-- 2) run 시작 조건: 1.1.0에서 더한 autoPause 키를 뺀다. 나머지 시작 조건은 그대로다.
UPDATE runs
SET start_snapshot = start_snapshot - 'autoPause'
WHERE start_snapshot ? 'autoPause';

-- 3) run tracking: 자동 일시정지로 남은 일시정지는 그때 이미 시간을 뺀 기록이라 종류만 MANUAL로 바꾼다.
-- 시각·거리·이동 시간·구간(segments)은 건드리지 않는다.
UPDATE runs
SET tracking = jsonb_set(
        tracking,
        '{pauses}',
        (
            SELECT jsonb_agg(
                       CASE WHEN pause ->> 'kind' = 'AUTO'
                            THEN jsonb_set(pause, '{kind}', '"MANUAL"')
                            ELSE pause END
                       ORDER BY ord)
            FROM jsonb_array_elements(tracking -> 'pauses') WITH ORDINALITY AS p(pause, ord)
        ))
WHERE tracking IS NOT NULL
  AND jsonb_typeof(tracking -> 'pauses') = 'array'
  AND tracking -> 'pauses' @> '[{"kind": "AUTO"}]';

-- 학습 데이터(training.training_records.start_conditions)와 010 피드백 요청·표본의 input_summary에는
-- 자동 일시정지 설정이나 일시정지 종류가 들어가지 않는다. input_summary는 그때 외부로 보낸 값의 기록이라 V43과 같이 바꾸지 않는다.
