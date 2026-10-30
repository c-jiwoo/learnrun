-- 010 운영 지표. 식별자·문장·입력 요약은 반환하지 않는다.
-- 전체 보존 기간 누계이며, 기간별 비교가 필요하면 각 원천 시각에 같은 범위 조건을 적용한다.
-- ratio는 0~1이다. 분모가 없으면 NULL이며, 이를 0%나 목표 달성으로 해석하지 않는다.

-- SC-001: 결과 화면 진입 run 기준. 실패·화면 조기 이탈도 분모에 포함한다(research R13).
-- 단말 시계가 거꾸로 간 음수 구간은 성공으로 세지 않고 별도로 센다.
SELECT count(*) AS opened_count,
       count(*) FILTER (WHERE shown_on_result_at >= result_opened_at
                          AND shown_on_result_at <= result_opened_at + interval '15 seconds') AS within_15s_count,
       count(*) FILTER (WHERE shown_on_result_at >= result_opened_at
                          AND shown_on_result_at <= result_opened_at + interval '15 seconds')::numeric
           / NULLIF(count(*), 0) AS within_15s_ratio,
       count(*) FILTER (WHERE shown_on_result_at < result_opened_at) AS invalid_clock_count
FROM feedback_reactions
WHERE result_opened_at IS NOT NULL;

-- SC-007: 결과 화면에서 문장을 본 run 기준(011 상세 열람은 반응을 만들지 않음).
SELECT count(*) AS shown_count,
       count(helpful_at) AS helpful_count,
       count(helpful_at)::numeric / NULLIF(count(*), 0) AS helpful_ratio
FROM feedback_reactions
WHERE shown_on_result_at IS NOT NULL;

-- SC-004: 판정이 끝난 표본만 집계. 표본 50건 미만은 기준 충족 여부를 판단하지 않는다.
-- 전체 부적합과 SC-004에 명시한 세 사유(금지 표현·사실·행동 불일치)를 구분한다.
SELECT count(*) AS reviewed_count,
       count(*) FILTER (WHERE verdict = 'UNSUITABLE') AS unsuitable_count,
       count(*) FILTER (WHERE verdict = 'UNSUITABLE')::numeric
           / NULLIF(count(*), 0) AS unsuitable_ratio,
       count(*) FILTER (WHERE verdict = 'UNSUITABLE'
                          AND reason IN ('FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH'))::numeric
           / NULLIF(count(*), 0) AS sc004_unsuitable_ratio,
       count(*) >= 50 AS sample_sufficient
FROM feedback_review_items
WHERE verdict IS NOT NULL;

-- 보조 지표: 서버 생성 지연 기준이며 SC-001의 실제 화면 노출 비율을 대신하지 않는다.
-- 감춤 등 최종 상태를 포함한 요청 전체를 분모로 삼는다.
SELECT count(*) AS result_count,
       count(*) FILTER (WHERE status = 'GENERATED' AND display_on_result) AS server_within_15s_count,
       count(*) FILTER (WHERE status = 'GENERATED' AND display_on_result)::numeric
           / NULLIF(count(*), 0) AS server_display_ratio
FROM feedback_results;

-- 보조 지표: 달리기 종료부터 서버 요청 생성까지의 지연. 음수는 단말 시계 오차로 분리한다.
-- ended_at이 없는 기록은 지연을 계산할 수 없으므로 제외한다.
SELECT count(*) AS timed_run_count,
       avg(extract(epoch FROM (request.created_at - run.ended_at)))
           FILTER (WHERE request.created_at >= run.ended_at) AS mean_sync_delay_seconds,
       count(*) FILTER (WHERE request.created_at < run.ended_at) AS invalid_clock_count
FROM feedback_requests request
JOIN runs run ON run.id = request.run_id AND run.user_id = request.user_id
WHERE run.ended_at IS NOT NULL;
