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
