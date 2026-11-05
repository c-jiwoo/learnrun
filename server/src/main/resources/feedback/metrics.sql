-- 010 운영 지표. 식별자·문장·입력 요약은 반환하지 않는다.
-- 전체 보존 기간 누계이며, 기간별 비교가 필요하면 각 원천 시각에 같은 범위 조건을 적용한다.
-- ratio는 0~1이다. 분모가 없으면 NULL이며, 이를 0%나 목표 달성으로 해석하지 않는다.
-- 표시 한도는 2026-10-30(010 T084) 배포부터 8초에서 15초로 바뀌었다. 결과 열 이름도 within_8s_*에서 within_15s_*로 바꿨다
-- (레포 안에 이 이름을 읽는 곳은 없다). SC-001은 저장된 시각 차이로 다시 계산하므로 과거 행도 15초 기준으로 센다.
-- 보조 지표 display_on_result는 생성 시점에 한 번 정해지므로 배포 전 행은 8초 기준이다. 전후를 비교할 때는 아래 조건으로 나눈다.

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
-- 배포 전 행(8초 기준)을 빼려면 WHERE updated_at >= 배포 시각 같은 조건을 더한다.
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

-- 018 AI 러닝 리포트 지표(specs/018-ai-report spec Success Criteria). 위 010 쿼리 뒤에 붙이고 순서를 바꾸지 않는다
-- (FeedbackMetricsIntegrationTest가 쿼리 순번으로 읽는다). 세 칸 템플릿은 prompt_version이 report-로 시작한다(research R1).
-- 주간 리포트의 09:00·21:00은 learnrun.feedback.weekly.deadline-at·notify-until 기본값이다. 설정을 바꾸면 여기도 같이 바꾼다.

-- SC-001: 세 칸 리포트 기준 결과 화면 진입 run. 010 SC-001과 같은 계산이고 측정 run과 미동의(NO_CONSENT) 요청만 뺀다.
-- 실패·timeout 결과 행은 format_version이 SENTENCES_V1로 남으므로 결과 행이 아니라 요청 행의 prompt_version으로 고른다
-- (worker가 호출할 때 실제로 쓴 템플릿 버전으로 고쳐 쓴다).
SELECT count(*) AS sections_opened_count,
       count(*) FILTER (WHERE reaction.shown_on_result_at >= reaction.result_opened_at
                          AND reaction.shown_on_result_at <= reaction.result_opened_at + interval '15 seconds')
           AS sections_within_15s_count,
       count(*) FILTER (WHERE reaction.shown_on_result_at >= reaction.result_opened_at
                          AND reaction.shown_on_result_at <= reaction.result_opened_at + interval '15 seconds')::numeric
           / NULLIF(count(*), 0) AS sections_within_15s_ratio,
       count(*) FILTER (WHERE reaction.shown_on_result_at < reaction.result_opened_at) AS invalid_clock_count
FROM feedback_reactions reaction
JOIN feedback_requests request ON request.run_id = reaction.run_id
JOIN runs run ON run.id = reaction.run_id AND run.user_id = reaction.user_id
WHERE reaction.result_opened_at IS NOT NULL
  AND request.prompt_version LIKE 'report-%'
  AND request.status <> 'NO_CONSENT'
  AND run.kind <> 'ASSESSMENT';

-- SC-002: 소속 주가 끝나고 다음 월요일 09:00(리포트 행의 zone 기준)이 지난 user·주가 대상이다.
-- 리포트 행이 생기면 수치 요약을 볼 수 있으므로 first_generated_at이 마감 안이면 제때 만든 것으로 센다.
-- 행이 없는 대상 user·주(missing_count)는 WeeklyTargetQuery와 같은 대상 run 조건으로 찾고, 탈퇴 대기 계정과 첫 주간 리포트가 생긴 주 이전(기능 배포 전)은 뺀다.
-- runs에는 서버가 받은 시각이 없어 월요일 뒤에 들어온 늦은 run으로 처음 만든 리포트(FR-013)와 생성 지연을 가르지 못한다.
-- 그래서 late_count와 missing_count에는 늦은 run 때문에 생긴 주(late-window 7일이 지난 뒤 들어온 run 포함)도 섞인다. 기준 미달이면 이 둘을 먼저 열어 본다.
WITH due AS (
    SELECT report.first_generated_at
               <= ((report.week_start + 7) + time '09:00') AT TIME ZONE report.zone_id AS on_time
    FROM weekly_reports report
    WHERE ((report.week_start + 7) + time '09:00') AT TIME ZONE report.zone_id <= now()
),
missing AS (
    SELECT DISTINCT run.user_id, run.belonging_week
    FROM runs run
    JOIN users account ON account.id = run.user_id AND account.status = 'ACTIVE'
    WHERE run.report IS NOT NULL AND run.tracking IS NOT NULL
      AND (run.kind <> 'ASSESSMENT'
           OR EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = run.id AND m.valid))
      AND ((run.belonging_week + 7) + time '09:00') AT TIME ZONE run.zone_id <= now()
      AND run.belonging_week >= (SELECT min(week_start) FROM weekly_reports)
      AND NOT EXISTS (SELECT 1 FROM weekly_reports report
                      WHERE report.user_id = run.user_id AND report.week_start = run.belonging_week)
)
SELECT (SELECT count(*) FROM due) + (SELECT count(*) FROM missing) AS target_count,
       (SELECT count(*) FILTER (WHERE on_time) FROM due) AS on_time_count,
       (SELECT count(*) FILTER (WHERE NOT on_time) FROM due) AS late_count,
       (SELECT count(*) FROM missing) AS missing_count,
       (SELECT count(*) FILTER (WHERE on_time) FROM due)::numeric
           / NULLIF((SELECT count(*) FROM due) + (SELECT count(*) FROM missing), 0) AS on_time_ratio;

-- SC-005: 판정이 끝난 주간 리포트 표본에서 숫자 불일치(NUMBER_MISMATCH) 판정 수. 기준은 0건이다.
-- 수치 요약과 011 같은 주 집계가 같은지는 서버·앱 계약 테스트로 확인하므로(research R6) 여기서는 세지 않는다.
SELECT count(*) AS weekly_reviewed_count,
       count(*) FILTER (WHERE reason = 'NUMBER_MISMATCH') AS number_mismatch_count
FROM feedback_review_items
WHERE kind = 'WEEKLY_REPORT' AND verdict IS NOT NULL;

-- SC-006: 종류별 판정이 끝난 표본. 러닝 리포트는 세 칸 템플릿 표본만 보고(010 문장 표본은 위 SC-004), 50건·주간 30건 미만이면 판단하지 않는다.
-- 부적합 전체와 SC-006에 명시한 세 사유(금지 표현·사실·행동 불일치)를 나눈다. 숫자 불일치는 SC-005에서 따로 본다.
SELECT count(*) FILTER (WHERE kind = 'RUN_REPORT') AS run_reviewed_count,
       count(*) FILTER (WHERE kind = 'RUN_REPORT' AND verdict = 'UNSUITABLE')::numeric
           / NULLIF(count(*) FILTER (WHERE kind = 'RUN_REPORT'), 0) AS run_unsuitable_ratio,
       count(*) FILTER (WHERE kind = 'RUN_REPORT' AND verdict = 'UNSUITABLE'
                          AND reason IN ('FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH'))::numeric
           / NULLIF(count(*) FILTER (WHERE kind = 'RUN_REPORT'), 0) AS run_sc006_unsuitable_ratio,
       count(*) FILTER (WHERE kind = 'RUN_REPORT') >= 50 AS run_sample_sufficient,
       count(*) FILTER (WHERE kind = 'WEEKLY_REPORT') AS weekly_reviewed_count,
       count(*) FILTER (WHERE kind = 'WEEKLY_REPORT' AND verdict = 'UNSUITABLE')::numeric
           / NULLIF(count(*) FILTER (WHERE kind = 'WEEKLY_REPORT'), 0) AS weekly_unsuitable_ratio,
       count(*) FILTER (WHERE kind = 'WEEKLY_REPORT' AND verdict = 'UNSUITABLE'
                          AND reason IN ('FORBIDDEN_EXPRESSION', 'FACT_MISMATCH', 'ACTION_MISMATCH'))::numeric
           / NULLIF(count(*) FILTER (WHERE kind = 'WEEKLY_REPORT'), 0) AS weekly_sc006_unsuitable_ratio,
       count(*) FILTER (WHERE kind = 'WEEKLY_REPORT') >= 30 AS weekly_sample_sufficient
FROM feedback_review_items
WHERE verdict IS NOT NULL
  AND (kind = 'WEEKLY_REPORT' OR prompt_version LIKE 'report-%');

-- SC-007: 같은 run의 러닝 리포트, 같은 사용자·주의 주간 리포트가 둘 이상인 경우. 모두 0이어야 한다.
-- 결과 행·리포트 행은 키 제약으로 막혀 있어 제약이 빠지는 회귀를 잡는 확인이다.
-- 주간 생성 요청이 처음 1회 + 다시 만들기 횟수보다 많은 주(over_generated)도 같이 센다.
SELECT (SELECT count(*) - count(DISTINCT run_id) FROM feedback_results) AS duplicate_run_report_count,
       (SELECT count(*) - count(DISTINCT run_id) FROM feedback_requests) AS duplicate_run_request_count,
       (SELECT count(*) - count(DISTINCT (user_id, week_start)) FROM weekly_reports) AS duplicate_weekly_report_count,
       (SELECT count(*) FROM weekly_reports report
        WHERE (SELECT count(*) FROM weekly_report_requests request
               WHERE request.user_id = report.user_id AND request.week_start = report.week_start)
              > report.regenerated_count + 1) AS over_generated_weekly_count;

-- SC-009: 알림을 끈 상태에서 보낸 경우와 한 주(사용자 zone 기준 알림 날짜의 주)에 두 번 보낸 경우. 모두 0이어야 한다.
-- 설정 변경 이력이 없어 현재 꺼져 있고 알림 뒤에 프로필이 바뀌지 않은 행만 꺼짐 발송으로 센다(하한값).
-- OS 알림 권한은 서버가 모르므로 앱 수신 처리(WeeklyReportNotificationPublisher)와 quickstart N 시나리오로 확인한다.
SELECT count(*) FILTER (WHERE report.notify_state = 'SENT') AS sent_count,
       count(*) FILTER (WHERE report.notify_state = 'SENT'
                          AND profile.weekly_report_notification_receive = false
                          AND profile.updated_at <= report.notified_at) AS sent_while_off_count,
       (SELECT count(*) FROM (
            SELECT user_id
            FROM weekly_reports
            WHERE notify_state = 'SENT'
            GROUP BY user_id, date_trunc('week', notified_at AT TIME ZONE zone_id)
            HAVING count(*) > 1) twice) AS sent_twice_in_week_count
FROM weekly_reports report
LEFT JOIN user_profiles profile ON profile.user_id = report.user_id;

-- SC-010: 알림을 받은(SENT) 주간 리포트 중 리포트가 나온 주(소속 주 다음 월~일, 리포트 zone 기준) 안에 상세를 연 비율.
-- 그 주가 끝나지 않은 행은 아직 열 수 있으므로 분모에서 뺀다.
SELECT count(*) AS notified_count,
       count(*) FILTER (WHERE read_at < (week_start + 14)::timestamp AT TIME ZONE zone_id) AS read_in_week_count,
       count(*) FILTER (WHERE read_at < (week_start + 14)::timestamp AT TIME ZONE zone_id)::numeric
           / NULLIF(count(*), 0) AS read_in_week_ratio
FROM weekly_reports
WHERE notify_state = 'SENT'
  AND (week_start + 14)::timestamp AT TIME ZONE zone_id <= now();
