-- 018 US7 결과 화면 추천에 붙는 AI 이유(specs/018-ai-report data-model 8절, research R19~R22).
-- 이 파일만으로는 동작이 바뀌지 않는다(활성 템플릿이 report-v2일 때만 값이 생긴다).

ALTER TABLE feedback_results
    -- 이유 한 문장. GENERATED 결과이고 이유 검사를 통과했을 때만 있다.
    ADD COLUMN recommendation_reason text,
    -- GENERATED | REJECTED | HIDDEN. report-v2로 만든 기록 도전·기록 유지 추천 결과에서만 값이 있다.
    ADD COLUMN recommendation_reason_status text
        CONSTRAINT feedback_results_reason_status_check
            CHECK (recommendation_reason_status IN ('GENERATED', 'REJECTED', 'HIDDEN')),
    -- 이유를 만들 때 본 추천 {"kind", "reasons"}. 앱은 지금 추천과 같을 때만 이유를 그린다(FR-040).
    ADD COLUMN recommendation_basis jsonb
        CONSTRAINT feedback_results_basis_check
            CHECK (recommendation_basis IS NULL OR jsonb_typeof(recommendation_basis) = 'object'),
    ADD CONSTRAINT feedback_results_reason_check CHECK (
        recommendation_reason IS NULL
        OR (status = 'GENERATED' AND recommendation_reason_status = 'GENERATED'
            AND recommendation_basis IS NOT NULL));

-- 표본 복사본(FR-042). 운영자가 추천 종류·사유와 이유를 함께 보고 판정한다.
ALTER TABLE feedback_review_items
    ADD COLUMN recommendation_reason text,
    ADD COLUMN recommendation_basis jsonb
        CHECK (recommendation_basis IS NULL OR jsonb_typeof(recommendation_basis) = 'object');
