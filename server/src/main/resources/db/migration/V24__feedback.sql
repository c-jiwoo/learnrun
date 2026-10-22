-- 010 AI 한 줄 피드백(specs/010-ai-feedback data-model). 요청(운영 기록)·결과(사용자에게 보이는 문장)·반응·품질 점검 표본·운영 설정.
-- 사용자 소유 표는 users·runs FK cascade로 001 계정 삭제(AccountPurgeJob)와 함께 지워진다.
-- 파일 번호: tasks 초안의 V010_1은 Flyway가 10.1로 읽어 이미 적용된 V22·V23보다 앞서므로 다음 정수 번호를 쓴다(tasks.md 다른 spec 연동).

CREATE TABLE feedback_requests (
    id                   uuid        PRIMARY KEY,
    run_id               uuid        NOT NULL UNIQUE,
    user_id              uuid        NOT NULL,
    status               text        NOT NULL CHECK (status IN (
                             'PENDING', 'REQUESTING', 'GENERATED', 'FAILED', 'TIMED_OUT',
                             'REJECTED', 'NO_CONSENT', 'PAUSED')),
    consent_id           uuid,
    consent_text_version text,
    -- research R3 허용 필드만 담은 FeedbackInput. 90일 뒤 또는 동의 철회 뒤 NULL.
    input_summary        jsonb,
    prompt_version       text        NOT NULL,
    input_items_version  text        NOT NULL,
    validator_version    text        NOT NULL,
    coach_rules_version  text        NOT NULL,
    attempts             integer     NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 2),
    created_at           timestamptz NOT NULL,
    first_sent_at        timestamptz,
    last_sent_at         timestamptz,
    completed_at         timestamptz,
    latency_ms           bigint      CHECK (latency_ms >= 0),
    lease_until          timestamptz,
    next_attempt_at      timestamptz,
    failure_reason       text,
    validation           jsonb,
    -- provider 응답 원문(검토용). 로그에 남기지 않고 여기만 둔다.
    raw_response         text,
    provider_name        text        NOT NULL,
    provider_model       text,
    purged_at            timestamptz,
    purge_reason         text        CHECK (purge_reason IN ('RETENTION', 'CONSENT_WITHDRAWN')),
    FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE,
    -- 최종 상태에는 완료 시각이 있다. 대기·요청 중으로 돌아가지 않는다.
    CONSTRAINT feedback_requests_completed_check CHECK (
        status IN ('PENDING', 'REQUESTING') OR completed_at IS NOT NULL),
    CONSTRAINT feedback_requests_purge_check CHECK ((purged_at IS NULL) = (purge_reason IS NULL))
);

-- worker가 대기·재시도 행을 집는다(research R8).
CREATE INDEX feedback_requests_queue_idx ON feedback_requests (next_attempt_at, created_at)
    WHERE status IN ('PENDING', 'REQUESTING');
CREATE INDEX feedback_requests_user_created_idx ON feedback_requests (user_id, created_at);
-- 정리 job이 아직 지우지 않은 행을 찾는다(research R12).
CREATE INDEX feedback_requests_unpurged_idx ON feedback_requests (created_at) WHERE purged_at IS NULL;

CREATE TABLE feedback_results (
    run_id            uuid        PRIMARY KEY,
    user_id           uuid        NOT NULL,
    status            text        NOT NULL CHECK (status IN (
                          'PENDING', 'REQUESTING', 'GENERATED', 'FAILED', 'TIMED_OUT',
                          'REJECTED', 'NO_CONSENT', 'PAUSED', 'HIDDEN')),
    sentences         jsonb       NOT NULL DEFAULT '[]',
    -- 보조 지표: 서버 생성 지연 8초 이내. 결과 화면 표시는 앱이 결과 화면 진입 시각으로 판단한다(research R7).
    display_on_result boolean     NOT NULL DEFAULT false,
    requested_at      timestamptz,
    generated_at      timestamptz,
    hidden_at         timestamptz,
    revision          bigint      NOT NULL CHECK (revision >= 0),
    updated_at        timestamptz NOT NULL,
    -- 계정별 증분 조회 순번(GET /me/feedback?cursor). 배정 방식은 US1에서 정한다.
    change_seq        bigint      NOT NULL CHECK (change_seq >= 1),
    FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE,
    CONSTRAINT feedback_results_change_seq_key UNIQUE (user_id, change_seq),
    CONSTRAINT feedback_results_sentences_check CHECK (
        jsonb_typeof(sentences) = 'array' AND jsonb_array_length(sentences) <= 2
        AND (status IN ('GENERATED', 'HIDDEN') OR jsonb_array_length(sentences) = 0)),
    CONSTRAINT feedback_results_hidden_check CHECK ((status = 'HIDDEN') = (hidden_at IS NOT NULL))
);

CREATE TABLE feedback_reactions (
    run_id             uuid        PRIMARY KEY,
    user_id            uuid        NOT NULL,
    result_opened_at   timestamptz,
    shown_on_result_at timestamptz,
    helpful_at         timestamptz,
    revision           bigint      NOT NULL CHECK (revision >= 0),
    updated_at         timestamptz NOT NULL,
    FOREIGN KEY (run_id, user_id) REFERENCES runs (id, user_id) ON DELETE CASCADE,
    -- "도움이 됐어요"는 결과 화면에서 문장을 본 뒤에만 누를 수 있다.
    CONSTRAINT feedback_reactions_helpful_check CHECK (helpful_at IS NULL OR shown_on_result_at IS NOT NULL)
);

-- 품질 점검 표본. 계정 식별자를 담지 않는다(FR-022).
CREATE TABLE feedback_review_samples (
    id                    uuid        PRIMARY KEY,
    drawn_at              timestamptz NOT NULL,
    reviewer_subject_hash text        NOT NULL,
    period_from           timestamptz NOT NULL,
    period_to             timestamptz NOT NULL,
    size                  integer     NOT NULL CHECK (size > 0),
    CONSTRAINT feedback_review_samples_period_check CHECK (period_from <= period_to)
);

CREATE TABLE feedback_review_items (
    id                uuid        PRIMARY KEY,
    sample_id         uuid        NOT NULL REFERENCES feedback_review_samples (id) ON DELETE CASCADE,
    sentences         jsonb       NOT NULL CHECK (jsonb_typeof(sentences) = 'array'),
    -- 추출 시점 복사본. 원 요청이 정리되면 함께 NULL.
    input_summary     jsonb,
    prompt_version    text        NOT NULL,
    validator_version text        NOT NULL,
    verdict           text        CHECK (verdict IN ('SUITABLE', 'UNSUITABLE')),
    reason            text        CHECK (reason IN (
                          'FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH', 'TONE', 'OTHER')),
    note              text,
    judged_at         timestamptz,
    CONSTRAINT feedback_review_items_judged_check CHECK ((verdict IS NULL) = (judged_at IS NULL))
);

-- 표본 항목과 원 요청의 서버 내부 대응. 감춤 처리와 보관 정리에만 쓴다.
CREATE TABLE feedback_review_links (
    review_item_id uuid NOT NULL REFERENCES feedback_review_items (id) ON DELETE CASCADE,
    request_id     uuid NOT NULL REFERENCES feedback_requests (id) ON DELETE CASCADE,
    PRIMARY KEY (review_item_id, request_id)
);

-- 표본 항목은 계정 식별자가 없어 users·runs cascade로 지워지지 않는다. 요청 행이 지워질 때(계정 삭제 cascade 포함) 그 요청에 묶인
-- 항목을 먼저 지운다. 보관 기간·동의 철회 정리는 요청 행을 지우지 않고 링크와 입력 요약만 지우므로 판정 기록(SC-004)은 남는다.
CREATE FUNCTION feedback_delete_review_items_of_request() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    DELETE FROM feedback_review_items
    WHERE id IN (SELECT review_item_id FROM feedback_review_links WHERE request_id = OLD.id);
    RETURN OLD;
END;
$$;

CREATE TRIGGER feedback_requests_delete_review_items
    BEFORE DELETE ON feedback_requests
    FOR EACH ROW EXECUTE FUNCTION feedback_delete_review_items_of_request();

-- 생성 일시 중지 설정. 단일 행이다(FR-017).
CREATE TABLE feedback_settings (
    singleton          boolean     PRIMARY KEY DEFAULT true CHECK (singleton),
    generation_enabled boolean     NOT NULL,
    changed_at         timestamptz NOT NULL,
    changed_by         text        NOT NULL,
    reason             text
);

CREATE TABLE feedback_settings_history (
    id                 uuid        PRIMARY KEY,
    generation_enabled boolean     NOT NULL,
    changed_at         timestamptz NOT NULL,
    changed_by         text        NOT NULL,
    reason             text
);

INSERT INTO feedback_settings (singleton, generation_enabled, changed_at, changed_by)
VALUES (true, true, TIMESTAMPTZ '2026-10-22 00:00:00+00', 'migration');
