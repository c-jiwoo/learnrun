-- 013 케이던스 공백 보충(CADENCE)을 supplemented_groups에 남길 수 있게 한다(data-model 16절).
-- 워치가 끊긴 동안 잰 케이던스는 기존 표본을 두고 더하기만 하는 변경을 여러 번 받는다.
ALTER TABLE runs DROP CONSTRAINT runs_supplemented_groups_check;
ALTER TABLE runs ADD CONSTRAINT runs_supplemented_groups_check
    CHECK (supplemented_groups <@ ARRAY['GAP', 'FATIGUE', 'HEART_RATE', 'CADENCE']::text[]);
