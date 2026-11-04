-- 002 FR-014 변경(2026-11-03, 001 계약 1.4.0). 주간 빈도 범위를 2~5에서 1~7로 넓힌다.
-- 범위만 넓히므로 기존 행(2~5)은 모두 새 CHECK를 통과하고 데이터는 바꾸지 않는다.
-- V1·V21·V23·V27의 열 CHECK는 이름을 주지 않아 PostgreSQL 기본 이름({표}_{열}_check)을 쓴다.
ALTER TABLE user_profiles
    DROP CONSTRAINT user_profiles_weekly_frequency_check,
    ADD CONSTRAINT user_profiles_weekly_frequency_check CHECK (weekly_frequency BETWEEN 1 AND 7);

ALTER TABLE onboarding_progress
    DROP CONSTRAINT onboarding_progress_recommended_weekly_frequency_check,
    ADD CONSTRAINT onboarding_progress_recommended_weekly_frequency_check
        CHECK (recommended_weekly_frequency BETWEEN 1 AND 7);

ALTER TABLE weekly_run_guides
    DROP CONSTRAINT weekly_run_guides_weekly_frequency_check,
    ADD CONSTRAINT weekly_run_guides_weekly_frequency_check CHECK (weekly_frequency BETWEEN 1 AND 7);

ALTER TABLE streak_weeks
    DROP CONSTRAINT streak_weeks_weekly_frequency_check,
    ADD CONSTRAINT streak_weeks_weekly_frequency_check CHECK (weekly_frequency BETWEEN 1 AND 7);
