-- 018 AI 러닝 리포트(specs/018-ai-report data-model). 세 칸 러닝 리포트 형식 버전, 주간 리포트·요청·표본 대응표, 운영 설정·표본 확장,
-- 주간 리포트 알림 설정(001 Profile 1.5.0)을 한 파일에 둔다. 이 파일만으로는 동작이 바뀌지 않는다(활성 템플릿은 그대로 feedback-v1).

-- 1. 러닝 리포트 형식 버전(data-model 1절). 기존 행은 기본값 SENTENCES_V1로 채워지고 sentences를 그대로 둔다.
ALTER TABLE feedback_results
    ADD COLUMN format_version text NOT NULL DEFAULT 'SENTENCES_V1'
        CONSTRAINT feedback_results_format_version_check CHECK (format_version IN ('SENTENCES_V1', 'SECTIONS_V1')),
    -- {"good", "shortfall", "next"}. SECTIONS_V1이고 GENERATED일 때만 있다. 감추면(HIDDEN) 문장과 함께 비운다.
    ADD COLUMN sections jsonb,
    ADD CONSTRAINT feedback_results_format_sentences_check CHECK (
        format_version = 'SENTENCES_V1' OR jsonb_array_length(sentences) = 0),
    ADD CONSTRAINT feedback_results_sections_check CHECK (
        sections IS NULL
        OR (format_version = 'SECTIONS_V1' AND status = 'GENERATED'
            AND jsonb_typeof(sections) = 'object' AND sections ?& ARRAY['good', 'shortfall', 'next']));

-- 2. 주간 리포트(data-model 2절). 사용자에게 보이는 내용이고 사용자·소속 주마다 한 행이다(FR-012).
CREATE TABLE weekly_reports (
    user_id            uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- 소속 주 월요일.
    week_start         date        NOT NULL CHECK (extract(isodow FROM week_start) = 1),
    -- 처음 만들 때의 사용자 시간대(가장 최근 run의 zone_id, research R4). 알림 시각·시도 마감 계산에 쓴다.
    zone_id            text        NOT NULL,
    -- 서버가 계산한 WeeklySummary(runCount, distanceMeters, movingMs, goal, previous).
    summary            jsonb       NOT NULL CHECK (jsonb_typeof(summary) = 'object'),
    -- 짚어보기 카드 0~2개(research R7).
    picks              jsonb       NOT NULL CHECK (jsonb_typeof(picks) = 'array' AND jsonb_array_length(picks) <= 2),
    -- 집계에 넣은 run. 늦은 run 판정에 쓴다(research R5).
    included_run_ids   uuid[]      NOT NULL,
    ai_status          text        NOT NULL CHECK (ai_status IN (
                           'PENDING', 'REQUESTING', 'GENERATED', 'FAILED', 'TIMED_OUT',
                           'REJECTED', 'NO_CONSENT', 'PAUSED', 'HIDDEN')),
    -- {summary, picks:{best, worst}, trends, plan}. 검사를 통과한(GENERATED) 때만 있다.
    ai_sections        jsonb       CHECK (ai_sections IS NULL OR jsonb_typeof(ai_sections) = 'object'),
    aggregated_at      timestamptz NOT NULL,
    first_generated_at timestamptz NOT NULL,
    regenerated_count  integer     NOT NULL DEFAULT 0,
    -- 늦은 run 확인을 마친 사용자 zone 날짜.
    last_checked_on    date,
    notify_state       text        NOT NULL CHECK (notify_state IN (
                           'WAITING', 'SENT', 'SKIPPED_OFF', 'SKIPPED_LATE', 'SKIPPED_NO_DEVICE')),
    notified_at        timestamptz,
    -- 처음 연 시각. 한 번 들어가면 바꾸지 않는다.
    read_at            timestamptz,
    hidden_at          timestamptz,
    revision           bigint      NOT NULL CHECK (revision >= 0),
    -- 계정별 증분 조회 순번(GET /me/weekly-reports?cursor).
    change_seq         bigint      NOT NULL CHECK (change_seq >= 1),
    updated_at         timestamptz NOT NULL,
    PRIMARY KEY (user_id, week_start),
    CONSTRAINT weekly_reports_change_seq_key UNIQUE (user_id, change_seq),
    CONSTRAINT weekly_reports_ai_status_sections_check CHECK ((ai_sections IS NULL) = (ai_status <> 'GENERATED')),
    CONSTRAINT weekly_reports_hidden_check CHECK ((ai_status = 'HIDDEN') = (hidden_at IS NOT NULL)),
    CONSTRAINT weekly_reports_notified_check CHECK ((notify_state = 'SENT') = (notified_at IS NOT NULL)),
    CONSTRAINT weekly_reports_regenerated_count_check CHECK (regenerated_count BETWEEN 0 AND 1)
);

-- notifier가 알림 대기 행을 찾는다(research R12).
CREATE INDEX weekly_reports_notify_idx ON weekly_reports (first_generated_at) WHERE notify_state = 'WAITING';

-- 3. 주간 리포트 요청(data-model 3절). 운영 기록이고 010 feedback_requests와 같은 구조다. 생성 회차마다 한 행이다.
CREATE TABLE weekly_report_requests (
    id                   uuid        PRIMARY KEY,
    user_id              uuid        NOT NULL,
    week_start           date        NOT NULL,
    -- 0=처음, 1=늦은 run으로 다시 만들기.
    generation           integer     NOT NULL CHECK (generation BETWEEN 0 AND 1),
    status               text        NOT NULL CHECK (status IN (
                             'PENDING', 'REQUESTING', 'GENERATED', 'FAILED', 'TIMED_OUT',
                             'REJECTED', 'NO_CONSENT', 'PAUSED')),
    consent_id           uuid,
    consent_text_version text,
    -- research R8 허용 필드만 담은 WeeklyReportInput. 90일 뒤 또는 동의 철회 뒤 NULL.
    input_summary        jsonb,
    prompt_version       text        NOT NULL,
    input_items_version  text        NOT NULL,
    validator_version    text        NOT NULL,
    coach_rules_version  text        NOT NULL,
    attempts             integer     NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
    created_at           timestamptz NOT NULL,
    first_sent_at        timestamptz,
    last_sent_at         timestamptz,
    completed_at         timestamptz,
    -- max(만든 날 사용자 zone 09:00, 만든 시각 + 30분)(research R10).
    deadline_at          timestamptz NOT NULL,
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
    FOREIGN KEY (user_id, week_start) REFERENCES weekly_reports (user_id, week_start) ON DELETE CASCADE,
    CONSTRAINT weekly_report_requests_generation_key UNIQUE (user_id, week_start, generation),
    -- 최종 상태에는 완료 시각이 있다. 대기·요청 중으로 돌아가지 않는다.
    CONSTRAINT weekly_report_requests_completed_check CHECK (
        status IN ('PENDING', 'REQUESTING') OR completed_at IS NOT NULL),
    CONSTRAINT weekly_report_requests_purge_check CHECK ((purged_at IS NULL) = (purge_reason IS NULL))
);

-- worker가 대기·재시도 행을 집는다(research R10).
CREATE INDEX weekly_report_requests_queue_idx ON weekly_report_requests (next_attempt_at, created_at)
    WHERE status IN ('PENDING', 'REQUESTING');
-- 정리 job이 아직 지우지 않은 행을 찾는다(research R13).
CREATE INDEX weekly_report_requests_unpurged_idx ON weekly_report_requests (created_at) WHERE purged_at IS NULL;

-- 4. 운영 설정·표본(data-model 6절). 주간 생성 일시 중지는 러닝 리포트와 따로 둔다.
ALTER TABLE feedback_settings
    ADD COLUMN weekly_generation_enabled boolean NOT NULL DEFAULT true;

ALTER TABLE feedback_settings_history
    ADD COLUMN target text NOT NULL DEFAULT 'RUN_REPORT' CHECK (target IN ('RUN_REPORT', 'WEEKLY_REPORT'));

ALTER TABLE feedback_review_items
    ADD COLUMN kind text NOT NULL DEFAULT 'RUN_REPORT' CHECK (kind IN ('RUN_REPORT', 'WEEKLY_REPORT')),
    -- 세 칸 러닝 리포트 표본의 칸 복사본.
    ADD COLUMN sections jsonb CHECK (sections IS NULL OR jsonb_typeof(sections) = 'object'),
    -- 주간 리포트 표본의 AI 글 복사본.
    ADD COLUMN weekly_sections jsonb CHECK (weekly_sections IS NULL OR jsonb_typeof(weekly_sections) = 'object'),
    ADD CONSTRAINT feedback_review_items_kind_sections_check CHECK (
        (sections IS NULL OR kind = 'RUN_REPORT') AND (weekly_sections IS NULL OR kind = 'WEEKLY_REPORT'));

-- 판정 사유에 숫자 불일치를 더한다. 이력 표도 같은 목록을 쓴다.
ALTER TABLE feedback_review_items
    DROP CONSTRAINT feedback_review_items_reason_check,
    ADD CONSTRAINT feedback_review_items_reason_check CHECK (reason IN (
        'FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH', 'NUMBER_MISMATCH', 'TONE', 'OTHER'));

ALTER TABLE feedback_review_history
    DROP CONSTRAINT feedback_review_history_reason_check,
    ADD CONSTRAINT feedback_review_history_reason_check CHECK (reason IN (
        'FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH', 'NUMBER_MISMATCH', 'TONE', 'OTHER'));

-- 주간 표본 항목과 원 요청의 서버 내부 대응. 감춤 처리와 보관 정리에만 쓴다.
CREATE TABLE weekly_report_review_links (
    review_item_id uuid NOT NULL REFERENCES feedback_review_items (id) ON DELETE CASCADE,
    request_id     uuid NOT NULL REFERENCES weekly_report_requests (id) ON DELETE CASCADE,
    PRIMARY KEY (review_item_id, request_id)
);
-- 요청 행이 지워질 때 trigger와 FK cascade가 request_id로 찾는다.
CREATE INDEX weekly_report_review_links_request_idx ON weekly_report_review_links (request_id);

-- 표본 항목은 계정 식별자가 없어 users cascade로 지워지지 않는다. 주간 요청 행이 지워질 때(계정 삭제·기록 초기화 cascade 포함) 그 요청에
-- 묶인 항목을 먼저 지운다. 010 feedback_requests_delete_review_items와 같은 모양이다.
CREATE FUNCTION weekly_report_delete_review_items_of_request() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    DELETE FROM feedback_review_items
    WHERE id IN (SELECT review_item_id FROM weekly_report_review_links WHERE request_id = OLD.id);
    RETURN OLD;
END;
$$;

CREATE TRIGGER weekly_report_requests_delete_review_items
    BEFORE DELETE ON weekly_report_requests
    FOR EACH ROW EXECUTE FUNCTION weekly_report_delete_review_items_of_request();

-- 5. 주간 리포트 알림 받기(data-model 5절, 001 Profile 1.5.0 선택 필드 weeklyReportNotificationReceive). 012 notification_settings와 따로 둔다.
-- 기록 초기화는 user_profiles 행을 기본값으로 다시 만들므로 켜짐으로 돌아간다(FR-035).
ALTER TABLE user_profiles
    ADD COLUMN weekly_report_notification_receive boolean NOT NULL DEFAULT true;
