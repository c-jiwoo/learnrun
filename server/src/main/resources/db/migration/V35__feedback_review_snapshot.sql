-- 010 US4: 표본 조회가 원 요청의 변경·보관 정리에 영향을 받지 않도록 추출 시점 메타데이터를 함께 보존한다.
ALTER TABLE feedback_review_items
    ADD COLUMN status text,
    ADD COLUMN latency_ms bigint CHECK (latency_ms IS NULL OR latency_ms >= 0),
    ADD COLUMN failure_reason text,
    ADD COLUMN coach_rules_version text;

-- 아직 원 요청과 연결된 기존 표본만 보완한다. 이미 정리된 표본의 알 수 없는 값을 지어내지는 않는다.
UPDATE feedback_review_items item
SET status = result.status,
    latency_ms = request.latency_ms,
    failure_reason = request.failure_reason,
    coach_rules_version = request.coach_rules_version
FROM feedback_review_links link
JOIN feedback_requests request ON request.id = link.request_id
JOIN feedback_results result ON result.run_id = request.run_id
WHERE item.id = link.review_item_id;

-- 마지막 판정만 덮어써도 누가 감췄는지는 잃지 않도록 별도의 추가 전용 이력을 남긴다.
CREATE TABLE feedback_review_history (
    id uuid PRIMARY KEY,
    review_item_id uuid NOT NULL REFERENCES feedback_review_items(id) ON DELETE CASCADE,
    actor_subject_hash text NOT NULL CHECK (actor_subject_hash ~ '^[0-9a-f]{64}$'),
    judged_at timestamptz NOT NULL,
    verdict text NOT NULL CHECK (verdict IN ('SUITABLE', 'UNSUITABLE')),
    reason text CHECK (reason IN ('FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH', 'TONE', 'OTHER')),
    note text CHECK (char_length(note) <= 500),
    hide_requested boolean NOT NULL,
    CONSTRAINT feedback_review_history_hide_check CHECK (NOT hide_requested OR verdict = 'UNSUITABLE')
);
CREATE INDEX feedback_review_history_item_idx ON feedback_review_history(review_item_id, judged_at);
