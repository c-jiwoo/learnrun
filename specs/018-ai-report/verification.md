# 018 검증 결과

## T030 — `report-v1` 실제 GMS 실측(quickstart Q1)

상태: **통과(2026-11-06 10:30 KST)**. GMS 키가 dev 서버 환경 변수에만 있어, 아래 절차 대신 dev 서버에서 직접 GMS를 불러 쟀다. dev DB `feedback_requests`에 쌓인 실제 입력 요약(run별 최신, 최근 20건)을 `report-v1` system·user 템플릿에 넣어 운영과 같은 요청(`model`·`instructions`·`input`·`max_output_tokens=1000`)으로 차례로 보냈다. 지연은 요청부터 응답까지의 시간이고, 형식 통과는 세 칸 키·칸당 한 문장·90자 이하를 본 간이 검사다(서버 검사기 통과율은 전환 뒤 운영 집계로 본다).

비교 기준: 같은 dev 서버의 기존 `feedback-v1` 운영 기록 42건은 `latency_ms` 평균 6.0초, p90 7.6초였다.

1회차 문장을 보니 페이스를 "km당 434초"처럼 초 그대로 쓰고, "잘한 점"이 "체크인 기록이 있어요"처럼 약했다. `report-v1`은 운영에서 쓴 적이 없어 같은 버전의 `system.txt`에 페이스·시간·거리 표기 규칙, 달리기 사실 우선, "다음엔"을 입력 값으로 구체적으로 쓰라는 규칙을 더하고 2회차를 쟀다. 2회차 예: "목표 페이스 범위에서 달린 시간은 65%였어요" / "목표보다 빠른 페이스로 달린 시간이 35%였어요" / "다음엔 초반부터 1km당 6분 13초~6분 43초를 지켜 달려요".

GMS 503(일시 장애)은 1회차 1건, 2회차 4건이었다. 운영 worker는 5XX를 한 번 다시 시도한다(010).

### 준비

- 서버 설정(키는 로그·문서에 남기지 않는다).

  ```bash
  LEARNRUN_FEEDBACK_PROVIDER=gms
  LEARNRUN_FEEDBACK_GMS_MODEL=gpt-6-luna
  LEARNRUN_FEEDBACK_GMS_API_KEY=<서버 환경 변수>
  LEARNRUN_FEEDBACK_PROMPT_VERSION=report-v1
  # R14 2단계까지 가면 LEARNRUN_FEEDBACK_REPORT_MAX_SECTION_LENGTH=60, 3단계면 LEARNRUN_FEEDBACK_GMS_REASONING_EFFORT=low
  ```

- 기동 로그에서 활성 템플릿이 `report-v1`인지 확인한다. 실측 시작 시각(`:started_at`, UTC)을 적어 둔다.
- 동의한 테스트 계정으로 서로 다른 샘플 run 20개(기록 유지·도전·실패·피로 각 5개)를 001 `SampleRunGenerator`(debug 앱 샘플 주입)로 만들어 일반 sync로 올린다. 한 계정은 요청을 하나씩 처리하므로 계정을 4~5개로 나누면 빨리 끝난다.

### 집계 SQL

```sql
-- 시작 시각 이후 report-v1 요청만 본다.
WITH q AS (
  SELECT status, failure_reason, latency_ms
  FROM feedback_requests
  WHERE prompt_version = 'report-v1'
    AND first_sent_at >= :started_at
    AND status NOT IN ('PENDING', 'REQUESTING')
)
SELECT count(*)                                                        AS total,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY latency_ms)         AS p50_ms,
       percentile_cont(0.9) WITHIN GROUP (ORDER BY latency_ms)         AS p90_ms,
       count(*) FILTER (WHERE status = 'GENERATED')                    AS generated,
       round(100.0 * count(*) FILTER (WHERE status = 'GENERATED')
             / NULLIF(count(*) FILTER (WHERE status IN ('GENERATED', 'REJECTED')), 0), 1) AS pass_rate_pct,
       count(*) FILTER (WHERE status IN ('FAILED', 'TIMED_OUT'))       AS failed
FROM q;

-- 탈락 사유 분포
SELECT failure_reason, count(*)
FROM feedback_requests
WHERE prompt_version = 'report-v1' AND first_sent_at >= :started_at AND status = 'REJECTED'
GROUP BY failure_reason ORDER BY count(*) DESC;
```

`latency_ms`는 첫 외부 호출 시각부터 최종 상태까지다(재시도 포함). 검사 통과율은 응답을 받은 것(`GENERATED`+`REJECTED`) 중 `GENERATED` 비율이다.

### 판정

- p90 ≤ 10초면 통과. 넘으면 research R14 순서(칸당 60자 → 지시 축약 → `reasoning-effort=low`)로 하나씩 줄이고 다시 20회 잰다. 각 회차를 아래 표에 한 줄씩 남긴다.
- 칸당 60자로 줄일 때는 검사 상한(`LEARNRUN_FEEDBACK_REPORT_MAX_SECTION_LENGTH=60`)과 함께 `report-v1/system.txt` 지시 1의 "90자 이하"도 바꿔야 한다. 이미 쓴 템플릿 버전의 내용을 바꾸지 않도록 새 버전(예: `report-v2`)으로 만들고 `PromptTemplateRegistry`에 형식을 등록한다.
- 탈락 사유가 한 가지에 몰리면(예: `FACT_MISMATCH`) 프롬프트·lexicon을 고칠지 따로 적는다.

| 회차 | 일시(KST) | 설정 | 건수 | p50 | p90 | 통과율 | 실패 | 메모 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-06 10:27 | `report-v1`(첫 판), 90자, effort 기본 | 20 | 5.2초 | 6.7초 | 19/19 | 1(503) | 최대 9.5초. 페이스를 초 그대로 씀 |
| 2 | 2026-11-06 10:30 | `report-v1`(표기·구체성 규칙 추가), 90자, effort 기본 | 20 | 5.6초 | 7.2초 | 16/16 | 4(503) | 최대 8.2초. 이 판으로 전환(T031) |
