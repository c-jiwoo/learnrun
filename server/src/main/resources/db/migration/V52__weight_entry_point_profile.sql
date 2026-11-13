-- 019 FR-018(research R13): 프로필 화면에서 넣은 체중도 011 체중 기록으로 남긴다. 직접 입력 진입 지점에 PROFILE을 더한다.
-- V31이 이름 없이 만든 표 단위 CHECK는 PostgreSQL이 weight_records_check로 이름을 붙였다.
ALTER TABLE weight_records DROP CONSTRAINT weight_records_check;

ALTER TABLE weight_records ADD CONSTRAINT weight_records_check CHECK (
    (source = 'MANUAL' AND entry_point IN ('ONBOARDING', 'GOAL_CHANGE', 'RECORDS', 'PROFILE')
        AND external_record_id IS NULL AND weight_kg * 10 = trunc(weight_kg * 10))
    OR (source = 'HEALTH_CONNECT' AND entry_point = 'HEALTH_CONNECT'
        AND external_record_id IS NOT NULL AND length(external_record_id) BETWEEN 1 AND 256)
);
