-- 001 US7 기록 초기화(spec FR-030~FR-035, data-model 18절).
-- 계정 행은 남기고 마지막 초기화 시각만 둔다. 로그인 응답 TokenPair.dataResetAt으로 내보내 다른 기기가 이전 DB를 지우게 한다.
ALTER TABLE users ADD COLUMN data_reset_at timestamptz;

-- 계정 삭제 확인 token 표를 기록 초기화 확인에도 쓴다. 용도가 다른 token으로는 확정하지 못한다.
ALTER TABLE deletion_challenges
    ADD COLUMN purpose text NOT NULL DEFAULT 'DELETION' CHECK (purpose IN ('DELETION', 'DATA_RESET'));
