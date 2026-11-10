-- 018 US8 첫 측정 배치 요약(specs/018-ai-report research R25, FR-043·FR-047).
-- true면 세 칸이 "측정 결과 / 이렇게 정했어요 / 1단계는" 뜻이라 앱이 칸 이름을 바꾼다. 이 파일만으로는 동작이 바뀌지 않는다(report-v5일 때만 true가 생긴다).
ALTER TABLE feedback_results
    ADD COLUMN placement boolean NOT NULL DEFAULT false;
