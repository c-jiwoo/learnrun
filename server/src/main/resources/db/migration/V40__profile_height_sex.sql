-- 001 UserProfile 1.3.0(data-model 2절). 선택 필드 신장(cm, 0.1 단위)과 성별. null은 아직 받지 않은 값이다. V39는 001 US7 기록 초기화가 먼저 썼다.
ALTER TABLE user_profiles
    ADD COLUMN height_cm numeric(4, 1) CHECK (height_cm BETWEEN 100 AND 250),
    ADD COLUMN sex       text          CHECK (sex IN ('MALE', 'FEMALE', 'UNSPECIFIED'));
