-- 종료된 run의 tracking 보충 묶음 적용 여부(data-model 16절).
-- 묶음마다 한 번만 받는다: GAP(009 gapSplits, 짝인 gapSource는 report), FATIGUE(008 fatigueSignals+fatigueEvaluation).
ALTER TABLE runs ADD COLUMN supplemented_groups text[] NOT NULL DEFAULT '{}';
ALTER TABLE runs ADD CONSTRAINT runs_supplemented_groups_check
    CHECK (supplemented_groups <@ ARRAY['GAP', 'FATIGUE']::text[]);
-- 보충은 종료 뒤에만 일어난다.
ALTER TABLE runs ADD CONSTRAINT runs_supplemented_after_end_check
    CHECK (cardinality(supplemented_groups) = 0 OR ended_at IS NOT NULL);
