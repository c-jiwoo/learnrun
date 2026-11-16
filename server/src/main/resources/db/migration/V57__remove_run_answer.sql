-- 온보딩 맞춤 질문 "쉬지 않고 얼마나 달릴 수 있어요?"를 지운다(S15P31E104-622). 답은 저장과 온보딩 완료 검사에만 쓰이고
-- 계산에서 읽는 곳이 없었다. 질문 단계(RUN_ANSWER)가 빠져 경험 다음은 바로 목표다.

-- 1) 진행 상태: 맞춤 질문까지 저장한 사용자는 경험까지 저장한 것으로 본다. 다시 들어오면 목표부터 이어 간다.
UPDATE onboarding_progress SET last_saved_step = 'EXPERIENCE' WHERE last_saved_step = 'RUN_ANSWER';

ALTER TABLE onboarding_progress DROP CONSTRAINT IF EXISTS onboarding_progress_last_saved_step_check;
ALTER TABLE onboarding_progress
    ADD CONSTRAINT onboarding_progress_last_saved_step_check
        CHECK (last_saved_step IN ('EXPERIENCE', 'GOAL', 'WEEKLY_FREQUENCY', 'REMINDER', 'COMPLETED'));

ALTER TABLE onboarding_progress DROP COLUMN run_answer_choice;

-- 2) 프로필: 맞춤 질문 답 열을 지운다. 구버전 앱이 보내는 continuousRunAnswerMinutes는 ProfileService가 받아서 버리고,
--    응답에는 계약의 읽기용(deprecated) 필드로 항상 null을 넣는다.
ALTER TABLE user_profiles DROP COLUMN continuous_run_answer_minutes;

-- 같은 mutationId 재전송에 돌려줄 저장 응답(sync_mutations)은 고치지 않는다. 응답 record가 지운 키를 읽을 때 버리고
-- RUN_ANSWER는 EXPERIENCE로 읽는다(OnboardingStep·OnboardingProgressView·ProfileFields).
