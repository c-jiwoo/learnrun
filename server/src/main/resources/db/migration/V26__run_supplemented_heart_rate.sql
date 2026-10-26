-- 013 심박 공백 보충(HEART_RATE)을 supplemented_groups에 남길 수 있게 한다(data-model 16절).
-- 워치 재전송과 Health Connect 값은 기존 표본을 두고 더하기만 하는 변경을 여러 번 받는다.
ALTER TABLE runs DROP CONSTRAINT runs_supplemented_groups_check;
ALTER TABLE runs ADD CONSTRAINT runs_supplemented_groups_check
    CHECK (supplemented_groups <@ ARRAY['GAP', 'FATIGUE', 'HEART_RATE']::text[]);
