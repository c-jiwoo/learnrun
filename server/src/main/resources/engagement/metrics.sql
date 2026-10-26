-- 012 지표 조회(spec SC-003·SC-004·SC-005, T075). 운영자가 psql에서 기간을 넘겨 돌린다.
--   psql -v from=2026-10-01 -v to=2026-10-31 -f metrics.sql
-- 기간은 reminder_logs.local_date·streak_weeks.week_start 기준(사용자 시간대 날짜)이고 양 끝을 포함한다.
-- 각 쿼리는 세미콜론으로 끝난다. 통합 테스트(EngagementMetricsSqlTest)가 기간을 넣어 모두 실행해 본다.

-- [SC-003-a] 도착 지연: 보낸 알림의 postedAt - scheduledFor. 정확한 알람은 5분, 그 밖은 60분 안 비율.
SELECT exact,
       count(*) AS sent,
       count(*) FILTER (
           WHERE posted_at - scheduled_for <= CASE WHEN exact THEN interval '5 minutes' ELSE interval '60 minutes' END
       ) AS on_time,
       round(100.0 * count(*) FILTER (
           WHERE posted_at - scheduled_for <= CASE WHEN exact THEN interval '5 minutes' ELSE interval '60 minutes' END
       ) / nullif(count(*), 0), 1) AS on_time_pct,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM posted_at - scheduled_for)) AS p50_delay_sec,
       percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM posted_at - scheduled_for)) AS p95_delay_sec
FROM reminder_logs
WHERE outcome = 'SENT' AND local_date BETWEEN :'from'::date AND :'to'::date
GROUP BY exact
ORDER BY exact;

-- [SC-003-b] 한 기기에서 같은 날 두 번 이상 보낸 사례. 0행이어야 한다.
SELECT user_id, device_id, local_date, count(*) AS sent
FROM reminder_logs
WHERE outcome = 'SENT' AND local_date BETWEEN :'from'::date AND :'to'::date
GROUP BY user_id, device_id, local_date
HAVING count(*) > 1;

-- [SC-003-c] 알림 기기가 바뀐 뒤 이전 기기가 보낸 사례. 0행이어야 한다.
-- 서버는 이전 기기가 설정을 언제 받았는지 모르므로, 마지막 저장(updated_at) 뒤 알림 기기가 아닌 기기의 SENT를 센다.
-- 다음 동기화 전 짧은 중복은 spec이 감수하므로(FR-026) 저장 뒤 1시간 안은 빼고 본다. 마지막 전환 한 번만 볼 수 있다.
SELECT l.user_id, l.device_id, l.local_date, l.posted_at,
       s.notification_device_id AS current_device, s.updated_at AS switched_at
FROM reminder_logs l
JOIN notification_settings s ON s.user_id = l.user_id
WHERE l.outcome = 'SENT'
  AND l.local_date BETWEEN :'from'::date AND :'to'::date
  AND s.notification_device_id IS NOT NULL
  AND l.device_id <> s.notification_device_id
  AND l.posted_at > s.updated_at + interval '1 hour';

-- [SC-003-d] 보내면 안 되는 상태에서 보낸 사례. 0행이어야 한다.
-- RAN_TODAY: 그날 예정 시각 전에 이미 달리기를 시작했는데 보냈다.
-- WEEK_DONE: 그 주에 예정 시각 전까지 측정이 아닌 완료 달리기가 빈도 이상이었는데 보냈다. 004 인정 여부는 서버가 다시 판정하지 않는다.
SELECT l.user_id, l.device_id, l.local_date, l.posted_at, 'RAN_TODAY' AS reason
FROM reminder_logs l
WHERE l.outcome = 'SENT'
  AND l.local_date BETWEEN :'from'::date AND :'to'::date
  AND EXISTS (
      SELECT 1 FROM runs r
      WHERE r.user_id = l.user_id AND r.local_date = l.local_date AND r.started_at < l.scheduled_for)
UNION ALL
SELECT l.user_id, l.device_id, l.local_date, l.posted_at, 'WEEK_DONE' AS reason
FROM reminder_logs l
JOIN streak_weeks w
  ON w.user_id = l.user_id AND w.week_start = l.local_date - (extract(isodow FROM l.local_date)::int - 1)
WHERE l.outcome = 'SENT'
  AND l.local_date BETWEEN :'from'::date AND :'to'::date
  AND w.success IS TRUE
  AND (SELECT count(*) FROM runs r
       WHERE r.user_id = l.user_id AND r.belonging_week = w.week_start AND r.completed IS TRUE
         AND r.kind <> 'ASSESSMENT' AND r.started_at < l.scheduled_for) >= w.weekly_frequency;

-- [SC-004] 알림을 받은 날 달린 비율 대 알림을 끈 사용자가 달린 날 비율. lift_pct가 20 이상이어야 한다.
WITH sent_days AS (
    SELECT DISTINCT user_id, local_date
    FROM reminder_logs
    WHERE outcome = 'SENT' AND local_date BETWEEN :'from'::date AND :'to'::date
),
sent_rate AS (
    SELECT count(*) AS days,
           count(*) FILTER (WHERE EXISTS (
               SELECT 1 FROM runs r WHERE r.user_id = d.user_id AND r.local_date = d.local_date)) AS ran_days
    FROM sent_days d
),
off_users AS (
    SELECT u.id AS user_id
    FROM users u
    LEFT JOIN notification_settings s ON s.user_id = u.id
    WHERE u.status = 'ACTIVE' AND coalesce(s.enabled, false) = false
),
off_rate AS (
    SELECT count(*) AS days,
           count(*) FILTER (WHERE EXISTS (
               SELECT 1 FROM runs r WHERE r.user_id = o.user_id AND r.local_date = d.day::date)) AS ran_days
    FROM off_users o
    CROSS JOIN generate_series(:'from'::date, :'to'::date, interval '1 day') AS d(day)
)
SELECT round(100.0 * s.ran_days / nullif(s.days, 0), 1) AS sent_day_run_pct,
       round(100.0 * o.ran_days / nullif(o.days, 0), 1) AS off_user_run_pct,
       round(100.0 * (1.0 * s.ran_days / nullif(s.days, 0)) / nullif(1.0 * o.ran_days / nullif(o.days, 0), 0) - 100, 1)
           AS lift_pct
FROM sent_rate s, off_rate o;

-- [SC-005] 4주 연속 목표를 채운 직후 주에 인정된 스테이지 달리기를 1회 이상 끝낸 비율. continued_pct가 70 이상이어야 한다.
-- 다음 주 완료 수는 앱이 004 값으로 올린 streak_weeks.completed_count를 쓴다. 기간은 4주째 week_start 기준이고,
-- 다음 주가 아직 끝나지 않은 행은 뺀다.
WITH fourth AS (
    SELECT w.user_id, w.week_start
    FROM streak_weeks w
    WHERE w.success IS TRUE
      AND w.week_start BETWEEN :'from'::date AND :'to'::date
      AND (SELECT count(*) FROM streak_weeks p
           WHERE p.user_id = w.user_id AND p.success IS TRUE
             AND p.week_start BETWEEN w.week_start - 21 AND w.week_start - 7) = 3
)
SELECT count(*) AS user_weeks,
       count(*) FILTER (WHERE n.completed_count >= 1) AS continued,
       round(100.0 * count(*) FILTER (WHERE n.completed_count >= 1) / nullif(count(*), 0), 1) AS continued_pct
FROM fourth f
LEFT JOIN streak_weeks n ON n.user_id = f.user_id AND n.week_start = f.week_start + 7
WHERE f.week_start + 13 < current_date;
