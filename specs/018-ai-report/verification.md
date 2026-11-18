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
| 2 | 2026-11-06 10:30 | `report-v1`(표기·구체성 규칙 추가), 90자, effort 기본 | 20 | 5.6초 | 7.2초 | 16/16 | 4(503) | 최대 8.2초.  |
| 3 | 2026-11-06 10:50 | 2회차와 같은 프롬프트, 실패 시 5초 뒤 1회 재시도 | 20 | 6.2초 | 7.7초 | 서버 검사기 16/20 → 숫자 검사 수정 뒤 20/20 | 0 | 503 없음. 응답 원문을 남겨 실제 `ReportOutputValidator`에 넣음 |

#### 서버 검사기 결과(3회차 원문 20건)

`ReportOutputValidator.standard`(validator-v2, 칸당 90자)에 worker와 같은 경로(`ProviderOutputParser` → `validate`)로 넣었다. 16건 통과, 4건이 `NUMBER_MISMATCH`였고 모두 모델이 맞는 값을 쓴 오탐이었다.

- 초 반올림: `movingMs` 187,745를 "3분 8초", 414,722를 "6분 55초"로 썼는데 허용 숫자는 초를 내림만 했다.
- 비율 소수 1자리: `inRangeTimeRatio` 0.6468을 "64.7%", 0.6383을 "63.8%"로 썼는데 허용 숫자는 % 정수만 있었다(같은 응답의 "35.3%"도 같은 이유).

`AllowedNumbers`가 초를 내림·반올림 둘 다, 비율을 % 정수와 소수 1자리 둘 다 받도록 고쳤고, 프롬프트에는 비율을 % 정수로 쓰라는 규칙을 더했다. 고친 뒤 같은 20건은 20/20 통과다. 그 밖의 검사(길이·한 문장·코치 규칙·통증 원인·잘한 점 근거·아쉬운 점 모순·행동 일치)에서 걸린 건은 없었다.

#### 전환 뒤 확인과 되돌리는 기준

- 배포 뒤 첫 이틀(2026-11-06~07) 동안 하루 한 번 018 담당(김륜영)이 `metrics.sql` SC-001과 `report-v1` 요청의 상태·탈락 사유 분포(위 집계 SQL)를 본다.
- 검사 통과율(`GENERATED / (GENERATED + REJECTED)`)이 70% 아래거나, 결과 화면 15초 안 표시 비율이 010 기준보다 10%p 넘게 떨어지면 `LEARNRUN_FEEDBACK_PROMPT_VERSION=feedback-v1`로 되돌리고 탈락 사유를 보고 프롬프트·lexicon을 고친다.

## T115 — `report-v1` 대 `report-v2` 실제 GMS 실측(quickstart Q3)

상태: **통과(2026-11-09 12:20 KST)**. T030과 같은 방식으로 dev 서버에서 직접 GMS(`gpt-6-luna`, `max_output_tokens=1000`)를 불렀다. dev DB `feedback_requests`의 실제 입력 요약(run별 최신) 중 run 추천이 기록 도전·기록 유지이고 수준 안내가 없는 최근 20건을 골라, 같은 입력을 `report-v1`과 `report-v2`로 한 번씩 번갈아 보냈다. `report-v2` 입력에는 run 추천의 `reason`에서 만든 `recommendationReasons`와 `challengeThresholdPercent=95`를 worker와 같은 규칙으로 더했다.

표본 한계: quickstart는 기록 도전 10·기록 유지 10을 잡았지만 dev DB에 기록 도전 추천 run이 3건뿐이라 기록 유지 17(사유 `NOT_CHALLENGE` 12, `BELOW_THRESHOLD` 5)·기록 도전 3으로 쟀다. 억제 사유(`FATIGUE_SIGNAL`·`RPE_HIGH`·`CHECKIN_FATIGUE_HIGH`) 기록 유지는 표본에 없어서 단위 테스트(`RecommendationReasonValidatorTest`)로만 본다.

| 버전 | 건수 | 오류 | p50 | p90 | 세 칸 형식 통과 | 이유 형식 통과 |
| --- | --- | --- | --- | --- | --- | --- |
| `report-v1` | 20 | 0 | 7.1초 | 10.0초 | 20/20 | - |
| `report-v2` | 20 | 0 | 6.6초 | 9.0초 | 20/20 | 20/20 |

- p90 차이 -1.0초(기준 ≤ 2초), 세 칸 형식 통과율 같음. 기준(SC-012)을 넘어 기본값을 `report-v2`로 바꿨다(`application.yml`, 되돌리는 방법은 `infra/dev-server/server.env.example`).
- 형식 통과는 T030과 같은 간이 검사(칸·이유마다 한 문장, 90자 이하)다.

#### 서버 검사기 결과(`report-v2` 이유 원문 20건)

이유 20건을 `RecommendationReasonValidator`(validator-v3)에 run과 같은 추천 종류·사유·비율로 넣었다. 처음에는 17건 통과, 기록 도전 3건이 모두 `REASON_BASIS_MISMATCH`였고 셋 다 오탐이었다.

- 원문: "목표 페이스 범위 안에서 100% 달렸고, 피로 신호와 높은 체감 강도·체크인 피로도가 없었어요." 사유를 나열하고 끝에서 한 번에 부정했는데, 부정을 "표현 뒤 6글자" 안에서만 찾아 "피로 신호"를 긍정으로 셌다.
- 억제 사유의 부정을 찾는 범위를 표현이 속한 절 끝까지로 바꿨다(lexicon `clauseBreaks`, research R19). 기록 유지가 말해야 할 사유는 6글자 그대로다. 고친 뒤 같은 20건은 20/20 통과다. "피로 신호가 보였지만 페이스는 문제없었어요", "피로 신호가 보이고 무리하지 않게 지켰어요"처럼 절이 바뀐 뒤의 부정은 여전히 탈락한다(단위 테스트, MR !486 리뷰 반영).
- 기록 유지 이유는 대부분 "이번 달리기는 기록 도전이 아닌 기록 유지 달리기였어요"(`NOT_CHALLENGE`)였다. 맞는 말이지만 정보가 적다. 실사용에서 이 문장이 많으면 `NOT_CHALLENGE`일 때 이유를 받지 않을지 따로 정한다.

## T121 — `report-v2` 대 `report-v3` 실제 GMS 실측(결과 수준 안내 포함)

상태: **기본값 `report-v3`로 전환(2026-11-09 16:35 KST)**. p90 차이가 기준(≤ 2초)을 0.07초 넘었지만 세 칸·이유 품질이 같거나 나아서 사용자 확인 뒤 바꿨다.

방법: T115와 같이 dev 서버에서 직접 GMS(`gpt-6-luna`)를 불렀다. dev DB의 실제 입력 요약 15건(기록 유지 run, run별 최신)을 골라 같은 입력을 `report-v2`·`report-v3`로 번갈아 보냈다.

- dev DB에 결과 수준 안내가 붙은 run이 하나도 없어서, 앞의 10건에는 안내를 만들어 붙였다. 사다리는 dev DB의 실제 늘리기 여정(30분, 30단계)과 같은 규칙으로 만든 줄이기(5km)·시간 버티기(30분) 여정이다. 단계 목표는 서버 `JourneyLadder.step`으로 계산했다. 오늘 값은 안내 단계 목표 이상·다음 단계 목표 미만으로 두고, 입력의 목표·거리·이동 시간도 그 값과 어긋나지 않게 맞췄다. 나머지 5건은 안내 없는 실제 입력이다(사유 NOT_CHALLENGE 4, BELOW_THRESHOLD 1).
- 같은 15건을 두 회차 보냈다(버전별 30건).

1차(`report-v3` `max_output_tokens` 1000, 2회차 합계):

| 버전 | 건수 | p50 | p90 | 세 칸 형식 통과 |
| --- | --- | --- | --- | --- |
| `report-v2` | 30 | 7.2초 | 10.0초 | 29/30 |
| `report-v3` | 30 | 8.8초 | 12.1초 | 27/30 |

v3 실패 3건은 모두 안내 run이고 응답이 비었다. 같은 입력을 다시 보내 보니 출력 토큰 600~900개 중 추론이 500~770개라 한도 1000에 걸려 끊긴 것이다. `report-v3`만 1600으로 올리고 다시 쟀다(`PromptTemplateRegistry.LEVEL_SECTIONS_MAX_OUTPUT_TOKENS`).

2차(`report-v3` 1600, 2회차 합계):

| 버전 | 건수 | 오류 | p50 | p90 | 세 칸 형식 통과 |
| --- | --- | --- | --- | --- | --- |
| `report-v2` | 30 | 0 | 6.9초 | 8.9초 | 30/30 |
| `report-v3` | 30 | 0 | 7.8초 | 11.0초 | 30/30 |

- p90 차이 2.07초(회차별 1.1초·2.4초). 기준을 0.07초 넘는다. AI 카드 접힘 한도 15초보다는 4초 여유가 있다.
- `report-v3` 이유를 서버 `RecommendationReasonValidator`(validator-v4, `expectsWithLevel`)에 넣었다: 받아야 할 22건 모두 통과(안내 20, BELOW_THRESHOLD 2), 받지 않을 NOT_CHALLENGE 8건은 모두 null로 왔다.
- 안내 이유 예: "오늘 30분 동안 4.21km를 달려 6단계 목표 4.20km를 넘었으니 다음엔 6단계까지 도전해 봐도 괜찮아요", "오늘 5km를 33분 39초에 달려 3단계 목표 33분 45초보다 빨랐으니 다음엔 3단계까지 도전해 봐도 괜찮아요", "오늘 11분 52초 동안 이어 달려 3단계 목표 11분 15초를 채웠으니 다음엔 3단계까지 도전해 봐도 괜찮아요".
- 다시 볼 조건: dev 실사용 run 20건이 쌓이면 `feedback_requests` 처리 시간 p90과 세 칸 통과율을 `report-v2` 기간과 비교한다(spec SC-012 예외).
- 되돌리기: `LEARNRUN_FEEDBACK_PROMPT_VERSION=report-v2`(수준 안내 이유만 끔)로 서버를 다시 띄운다(`infra/dev-server/server.env.example`).

## T124 — `report-v3` 대 `report-v4` 실제 GMS 실측(실패 러닝의 아쉬운 점)

상태: **기본값 `report-v4`로 전환(2026-11-10 KST)**.

방법: T121과 같이 dev 서버에서 직접 GMS(`gpt-6-luna`, `max_output_tokens` 1600)를 불렀다. dev DB에서 `input-items-v3` 입력 요약이 있는 기록 유지·기록 도전 run 9건(run별 최신)을 골라, 같은 입력을 `report-v3`·`report-v4`로 번갈아 두 회차 보냈다(버전별 18건). 9건 중 4건이 통과하지 못했고 고칠 점이 NONE인 run이다(11/09 Z플립3 결과별 시나리오: 기록 유지 실패 24분, 기록 도전 실패 24분, 늘리기 여정 30분 거리 미달 2건).

| 버전 | 건수 | 오류 | p50 | p90 | 세 칸 형식 통과 | 실패+NONE에 중립 문장 | 그 밖에 중립 문장 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `report-v3` | 18 | 1(시간 초과) | 6.3초 | 10.4초 | 16/17 | 8/8 | 0/8 |
| `report-v4` | 18 | 0 | 8.8초 | 10.3초 | 18/18 | 0/8 | 0/10 |

- `report-v4`의 실패+NONE "아쉬운 점" 예: "목표 30분 중 24분을 달리고 멈췄어요", "목표 30분 중 24분을 달렸어요", "목표 30분에 비해 36분을 달렸지만 통과하지 못했어요".
- 늘리기 여정 거리 미달 2건은 입력에 고정 시간 안 거리가 없어 "36분을 달렸지만 통과하지 못했어요"처럼 이유 없이 실패만 말한다. 사실과 어긋나지는 않아 그대로 둔다.
- 고칠 점이 있는 run(FATIGUE·SLOW·FAST·VARIATION)의 "아쉬운 점"은 두 버전 모두 고칠 점을 말했다.
- p90 차이 -0.1초로 기준(SC-012, ≤ 2초) 안이다.
- 되돌리기: `LEARNRUN_FEEDBACK_PROMPT_VERSION=report-v3`로 서버를 다시 띄운다. 검사(validator-v5)는 그대로라 실패+NONE run은 중립 문장이면 AI 카드가 접힌다(research R24).

## T134 — `report-v4` 대 `report-v5` 실제 GMS 실측(첫 측정 배치 요약)

상태: **기본값 `report-v5`로 전환(2026-11-10 KST)**.

방법: T124와 같이 dev 서버에서 직접 GMS(`gpt-6-luna`, `max_output_tokens` 1600)를 불렀다. dev DB의 유효한 첫 측정(FIRST) 7건을 고정 시간 30분(DURATION)·고정 거리 5km(DISTANCE) 두 축으로 나눠 14건을 만들고, 004 규칙(VDOT 예상값 × 0.9, 걷기 페이스 510초/km)으로 계산한 `placement`를 붙였다(EXTEND 5, REDUCE 5, HOLD 4). `report-v4`(placement 없음)와 `report-v5`를 각각 두 회차 보내고, 응답은 이 브랜치의 실제 검사기(`validator-v6`, PlacementCheck 포함)로 다시 돌렸다.

| 버전 | 건수 | 오류 | p50 | p90 | 검사 통과 |
| --- | --- | --- | --- | --- | --- |
| `report-v4` | 28 | 0 | 5.7초 | 7.34초 | 28/28 |
| `report-v5` 1차 | 28 | 0 | 6.61초 | 8.07초 | 24/28 |
| `report-v5` 2차(1km 미만 거리 규칙 추가) | 28 | 0 | 6.37초 | 8.92초 | 27/28 |
| `report-v5` 최종(HOLD 측정 페이스 규칙 추가) | 28 | 0 | 6.21초 | 7.38초 | 28/28 |

- 1차 반려 4건: 1km 미만 거리를 "407.8m"·"0.408km"로 쓴 3건, 측정 시간 10분 0초를 "10분 1초"로 쓴 1건(`NUMBER_MISMATCH`). 규칙 11에 "1km보다 짧은 거리는 m 정수로 쓴다"를 더했다.
- 2차 반려 1건: HOLD에서 입력에 없는 측정 페이스를 "1km당 13분 19초"로 계산해 썼다(`NUMBER_MISMATCH`). HOLD 지시에 "측정 페이스는 계산해 쓰지 말고 말로 쓴다"를 더했다.
- 최종 28/28(SC-014 기준 90% 이상), p90 차이 +0.04초(SC-012 기준 2초 안), 앞 칸을 가리키는 말("그 기록이면" 등)로 시작한 칸 0건.
- 예: EXTEND "쉬지 않고 15분 동안 2.07km를 달렸어요." / "이 페이스면 30분에 약 3.99km 갈 수 있어, 조금 여유를 두고 3.59km부터 시작해요." / "1단계는 1km당 8분 6초~8분 36초로 3.59km를 채워 봐요." HOLD "걷는 페이스보다 느려 아직은 쉬지 않고 이어 달리는 거리를 늘리며, 1단계 목표는 여유를 둔 390m로 정했어요."
- 첫 측정이 아닌 run은 placement가 없어 규칙 11이 적용되지 않는다. 이 run의 출력은 `report-v4`와 같다.
- 되돌리기: `LEARNRUN_FEEDBACK_PROMPT_VERSION=report-v4`로 서버를 다시 띄운다. 첫 측정 기록의 배치 요약이 빠지고 측정 기록에는 기존 세 칸이 나온다.

## T098 — quickstart R·W·N·C·O 실행(로컬 서버·fake provider)

### 환경

- 기준 커밋: dev `c7a1b35e1`. 서버는 같은 커밋 WSL `bootJar`를 Docker Desktop 컨테이너(`eclipse-temurin:21-jdk` + `libfaketime`)에서 `--spring.profiles.active=local`, `LEARNRUN_FEEDBACK_PROVIDER=fake`로 띄웠다. PostgreSQL 16은 같은 docker 네트워크의 컨테이너다. 실제 GMS·dev 서버·운영 키는 쓰지 않았다.
- fake 응답은 `fake-script-018.yaml`의 항목을 시나리오마다 잘라 `learnrun.feedback.fake.script`로 넣었다(quickstart의 `fake-feedback` profile은 서버에 없다. 010 T075 기록과 같다).
- 사용자·세션·동의는 DB에 직접 넣고 로컬 서명 키로 access JWT를 만들었다(`scripts/dev_token.py`와 같은 방식). run은 서버 테스트 표본(`RunSamples`)을 시각·종류·비율·거리만 바꿔 `POST /me/runs:sync`(start·tracking·report·judgement)로 올렸다. 측정 run(W7·W8)과 V41 문장형 결과(R8)는 SQL로 넣었다. 004 주간 가이드(`weekly_run_guides`)는 SQL로 넣었다.
- 주간 시나리오의 서버 시각은 `learnrun.feedback.weekly.clock-override` 대신 컨테이너 JVM에 libfaketime(`FAKETIME=@2026-11-09 03:05:00` 등)을 걸어 맞췄다. `clock-override`는 아래 발견 사항 1 때문에 효과가 없다. tick·notify-tick은 10초, worker poll은 2초로 줄였다. 시나리오 묶음마다 DB를 새로 만들었다.
- 확인 일시는 실제 시각(KST)이다. 표의 "서버 시각"은 faketime으로 맞춘 시각이다.

### 발견 사항

1. **`learnrun.feedback.weekly.clock-override`가 어디에도 연결되지 않았다(제품 결함, 검증 도구).** `WeeklyReportProperties.clockOverrideFor`(server/src/main/java/com/learnrun/feedback/weekly/WeeklyReportProperties.java:106)를 부르는 곳이 테스트(`WeeklyReportPropertiesTest`) 말고 없고, scheduler·worker·notifier는 `ClockConfig`의 `Clock.systemUTC()`(shared/time/ClockConfig.java:12)만 쓴다. quickstart 준비의 "서버 시계를 고정하는 설정"으로는 주간 리포트를 바로 돌릴 수 없다. 이번에는 libfaketime으로 대신했다.
2. **W3: 기록 유지 run이 짚어보기 후보가 되지 않는다(제품 결함).** 앱 sync 규칙대로 올린 기록 유지 run은 `judgement_status=NOT_APPLICABLE`이다(004 `StageRules.status`, stage/rule/StageRules.java:127: 도전이 아니면 `NOT_APPLICABLE`). `WeeklyRun.verdict()`(feedback/weekly/summary/WeeklyRun.java:59~66)는 `judgement_status`가 `PASSED`·`FAILED`일 때만 판정으로 보므로, 기록 유지 통과(0.92)·실패(0.60)·기록 도전 통과(0.85) 주에서 도전 run 하나만 남아 `ONLY` 카드 하나가 된다. 기대(가장 좋았던=첫 run, 아쉬웠던=유지 실패 run)와 다르다. 서버 테스트 `WeeklyReportFixture`는 SQL로 `judgement_status='PASSED'`를 넣어 이 경로를 지나지 않는다. 기록 유지 run의 통과·실패는 009 `report.passed`에만 있으니, 판정을 거기서 읽을지 spec FR-017을 고칠지 정해야 한다.
3. (검증 방법 주의, 제품 결함 아님) fake script는 러닝 리포트·주간 리포트가 큐 하나를 같이 쓴다. 주간 응답을 넣은 서버를 띄울 때 러닝 리포트 요청이 `PENDING`으로 남아 있으면 그 요청이 주간 응답을 먼저 가져가 `FORMAT`으로 떨어진다. 그래서 W4·W6은 대기 요청이 0이 된 뒤 서버를 다시 띄워 재실행했고 아래에는 재실행 결과를 적었다. script를 다 쓰면 fake 기본 주간 응답(짚어보기 없음)이 나가서, 짚어보기 카드가 있는 리포트는 `SECTION_MISMATCH`가 된다(W3·W11 회차 1의 AI 상태).

### 러닝 리포트(R)

확인 일시 2026-11-06 11:19~11:24 KST. 결과 화면·011 상세 화면 확인은 아래 "앱 화면" 절에 따로 적는다.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| R1 | 서버 통과 | `CHALLENGE` 통과(비율 0.92) → `GENERATED`, `format_version=SECTIONS_V1`, `sections` good·shortfall·next 세 칸, `displayOnResult=true`, latency 327ms. API `GET /me/runs/{id}/feedback`도 같은 세 칸 |
| R2 | 서버 통과 | 고칠 점 VARIATION·추천 MAINTENANCE에 "다음엔 기록 도전해 봐요."(CHALLENGE) → `REJECTED`·`ACTION_MISMATCH`, sections null, `displayOnResult=false` |
| R3 | 통과 | 고칠 점 NONE에 "이번엔 크게 아쉬운 점이 없었어요." → `GENERATED` |
| R4 | 통과 | `shortfall=""` → `REJECTED`·`EMPTY_SECTION` |
| R5 | 통과 | 실패한 도전 run(비율 0.6)에 "오늘 목표를 통과했어요." → `REJECTED`·`FACT_MISMATCH` |
| R6 | 통과 | 91자 칸 → `TOO_LONG`, 두 문장 칸 → `MULTI_SENTENCE`, 키 두 개(RAW) → `FORMAT`. 세 경우 모두 sections null(세 칸 모두 버림) |
| R7 | 서버 통과 | fake `SLOW(16000)` → 16.0초 뒤 `GENERATED`, `displayOnResult=false`, API에 세 칸 |
| R8 | 서버 통과 | `spring.flyway.target=41`로 V41 DB를 만들고 010 문장형 결과(`GENERATED`, 문장 2개, `feedback-v1`)를 넣은 뒤 이 커밋 서버로 V44까지 migration. `format_version=SENTENCES_V1`, sections null, API에 문장 2개 그대로. `GET`·`POST /me/runs/{id}/feedback` 뒤에도 요청 행 1개(재생성 0) |
| R9 | 통과(모사) | 배포 전 서버를 worker 끔·`prompt-version=feedback-v1`로 띄워 run을 올려 `PENDING`(`prompt_version=feedback-v1`) 요청을 남기고, 기본 설정(report-v1) 서버로 다시 띄움 → 1회 시도 뒤 `GENERATED`, `prompt_version=report-v1`, `SECTIONS_V1` 세 칸. 010 서버 이미지 대신 이 커밋 서버의 설정으로 배포 전을 흉내 냈다 |
| R10 | 해당 없음 | quickstart 표에 R10이 없다(R1~R9까지만 있다) |

### 주간 리포트(W)

대상 주 2026-11-02(월)~11-08, 서버 시각 2026-11-09(월) 03:05 KST. 기본 run 셋은 화 도전 실패(0.60, 4.0km, 26분)·목 도전 통과(0.92, 4.2km, 26분)·토 기록 유지(0.85, 4.2km, 26분), 지지난주 2회(각 5km, 30분), 가이드 빈도 3·인정 run 3개다.

| # | 결과 | 확인 일시 | 확인 내용 |
| --- | --- | --- | --- |
| W1 | 서버 통과 | 11:27~11:29 | 03:05:16에 `weekly_reports` 1행, `summary.runCount=3`·`distanceMeters=12400`·`movingMs=4680000`(1시간 18분), 목표 `ACHIEVED 3/3`, `previous.runCount=2`. 짚어보기 BEST=2번째(도전 통과)·WORST=1번째(도전 실패). AI `GENERATED`, 요청 1행·시도 1회. 목록·상세 API에 같은 값 |
| W2 | 통과 | 11:37~11:38 | "13km" → `REJECTED`·`NUMBER_MISMATCH`, `ai_sections` null, 상세 API에 summary·picks 그대로 |
| W3 | **실패** | 11:38~11:39 | 유지 통과(0.92)·유지 실패(0.60)·도전 통과(0.85) → picks가 도전 통과 `ONLY` 카드 하나. 유지 run 둘은 `judgement_status=NOT_APPLICABLE`이라 후보에서 빠짐(발견 사항 2) |
| W4 | 통과 | 11:43~11:45 | 판정 run 1개 → `ONLY` 카드 하나, 응답의 worst에 `REJECTED`·`SECTION_MISMATCH`("picks.worst가 없어야 하는데 있음") |
| W5 | 통과 | 11:40~11:41 | 워치 run 없음(전부 PHONE), trends "심박" → `HEART_RATE_WITHOUT_WATCH` |
| W6 | 통과(부분) | 11:42~11:43 | 다음 주 가이드 빈도 3·배치 MAINTENANCE/MAINTENANCE/CHALLENGE. "이번 주는 4번" → `PLAN_MISMATCH`("빈도 3에 4번"), "첫 러닝부터 기록 도전" → `PLAN_MISMATCH`("추천 MAINTENANCE에 첫 러닝 기록 도전"). 스테이지 7(`stage_states`)은 넣지 않았다 |
| W7 | 통과 | 11:48~11:49 | 지난주 무효 측정만(`measurement_results.valid=false`) → 리포트 0행, 목록 API 빈 목록 |
| W8 | 통과 | 11:48~11:49 | 유효 첫 측정만 → 리포트 1행, picks `[]`, 목표 `NOT_APPLICABLE`, AI `GENERATED` |
| W9 | 서버 통과 | 11:45~11:46 | 지지난주 run 없음(`previous=null`), "지난주보다" → `COMPARISON_WITHOUT_BASE` |
| W10 | 통과 | 11:51~11:57 | fake 5xx 계속 → 03:05:20·03:06:21·03:11:22 세 번 시도 뒤 `FAILED`·`HTTP_5XX`, 마지막 시도 09:00 전, 리포트 summary·picks 남음. 마감은 월요일 생성분 09:00. 화요일 09:55:51에 처음 만든 리포트(늦은 run)는 `deadline_at` 10:25:51(만든 시각+30분, 10:00 생성이면 10:30) |
| W11 | 통과 | 11:30~11:33 | 월 03:05 생성 뒤 서버 시각 수 12:00에 지난주 일요일 run 추가 → 수요일에는 그대로(`regenerated_count=0`), 목 03:05:16에 `regenerated_count=1`, summary 4회·15.4km·98분이 runs 테이블 같은 주 합(4, 15400, 5880000)과 같음. `notify_state=SENT` 그대로, 새 서버 로그에 push 0건 |
| W12 | 통과 | 11:33~11:36 | W11 뒤 금요일 run 추가 → 토 03:05 다시 만들지 않음(요청 2행 그대로), 상세 `hasLaterRuns=true`, `aggregatedAt` 목 03:05. 다른 계정에서 주 끝 8일 뒤(11-16) run 추가 → 11-17 03:05 다시 만들지 않음, `hasLaterRuns=true` |
| W13 | 통과 | 12:21~12:23 | 같은 DB에 서버 두 대를 같은 서버 시각(월 03:05)으로 동시에 띄움 → 계정 3개 모두 리포트 1행·요청 1행. 한 대를 내리고 03:20으로 다시 띄워도 1행·1행 |
| W14 | 미실행 | 12:23 | dev 서버 GMS 호출이 필요해 이번 작업 범위(fake만 사용)에서 하지 않았다. 대신 fake로 만든 주간 요청 3건의 `input_summary`에서 날짜(`YYYY-MM-DD`)·요일·UUID·좌표형 소수·이메일 패턴이 0건임을 확인했다 |
| W15 | 통과 | 11:46~11:48 | run 16개 → `summary.runCount=16`, 요청 `input_summary.runs` 14줄, `omittedRunCount=2` |

### 알림(N)

푸시는 `LoggingWeeklyReportPushPublisher`(log only)라 실제 FCM 발송·기기 표시는 보지 않았다. 기기는 `PUT /me/push-devices/{id}`로 등록했다.

| # | 결과 | 확인 일시 | 확인 내용 |
| --- | --- | --- | --- |
| N1 | 서버 통과 | 11:29~11:31 | 03:05 생성 리포트가 09:00 전까지 `WAITING`, 서버 시각 09:00:04에 `SENT` 한 번(로그 `weekly push(log only) ... weekStart=2026-11-02`). payload(`WeeklyReportPushMessage.data`)는 schema·type `WEEKLY_REPORT_READY`·sentAt·accountHint·phraseKey·weekStart뿐이고 건강 정보·수치 없음. `PUT /read` 뒤 목록 `readAt` 채워짐. 기기 알림 표시·탭 이동은 미확인 |
| N2 | 통과 | 11:57~11:58 | 012 `notification_settings.enabled=false`·주간 켜짐 → `SENT`, 주간 끔(`PATCH /me/profile weeklyReportNotificationReceive=false`) → `SKIPPED_OFF`. 012 값 false 그대로 |
| N4 | 통과 | 11:57~11:58 | AI `FAILED` 리포트도 09:00:10에 `SENT` |
| N3 | 미실행 | - | 로컬에서 FCM을 실제로 보낼 수 없어(publisher가 log only, 에뮬레이터에 FCM 전달 경로 없음) 앱 handler가 권한 없을 때 버리는지 보지 못했다. 설정 행 권한 안내는 아래 "앱 화면"에서 본다 |
| N6 | 서버 통과 | 12:25 | 같은 계정 세션 A·B. B에서 `PATCH /me/profile weeklyReportNotificationReceive=false` → A의 `GET /me/profile`에 false(revision 1), A에서 true → B에서 true(revision 2). 두 기기 앱 화면 동기화는 보지 않았다 |
| N5 | 통과 | 11:59~12:00 | 서버 시각 화 21:55에 지난주 run 반영 → 21:55:51 처음 생성(21:00 지남), `SKIPPED_LATE`, 목록 `readAt=null`(새 리포트) |

### 동의(C)

서버 시각을 10-26 주 리포트 생성(11-02 월 03:05) → 화·수·목 철회·재동의 → 11-09 월 03:05 순서로 옮겨 가며 확인했다. fake 호출 여부는 요청 행 `attempts`·`first_sent_at`으로 봤다.

| # | 결과 | 확인 일시 | 확인 내용 |
| --- | --- | --- | --- |
| C1 | 서버 통과 | 12:15~12:20 | 10-26 주 리포트(`GENERATED`)가 있는 계정이 수요일 철회 → 11-09 03:05 뒤 11-02 주 리포트 0행·요청 0행. 목록 API에 10-26 주 리포트 그대로. "설정에서 AI 피드백을 켤 수 있어요" 안내·링크는 앱 화면 확인 필요 |
| C2 | 통과 | 12:15~12:20 | 화 철회·수 동의 없이 시작한 run(`aiConsentId=null`)·목 재동의 → 월 03:05 리포트 수치 요약(2회·10km) 있음, `ai_status=NO_CONSENT`, 요청 `NO_CONSENT`·`CONSENT_WITHDRAWN`·`attempts=0`·`first_sent_at` NULL |
| C3 | 통과 | 12:24~12:25 | `consent_documents`에 AI_FEEDBACK 1.2.0(11-08 발효)을 넣고 재동의 전 → `GET /me/consents` `RECONSENT_REQUIRED`, 월 03:05 뒤 리포트 0행·요청 0행. 서버 로그 "주간 입력 항목과 현재 AI_FEEDBACK 동의 문구 버전이 달라 주간 리포트 생성을 멈춘다" |
| C4 | 통과 | 12:16~12:18 | 10-26 주 리포트를 받은 계정이 철회 → 정리 job(20초 주기로 바꿈) 뒤 요청 `input_summary`·`raw_response`·`validation` NULL, `purge_reason=CONSENT_WITHDRAWN`. 리포트 `GENERATED`·AI 글·summary 그대로. 이 계정 표본 링크는 없어 링크 삭제는 보지 못했다 |
| C5 | 통과 | 12:18 | 기록 초기화(`POST /me/data-reset-challenges` → `POST /me/data-reset` 200) 전 리포트 1·요청 1, 뒤 0·0. `weekly_report_notification_receive=true` 그대로 |
| C6 | 통과 | 12:19~12:20 | worker poll을 1시간으로 늘려 월 03:05에 요청을 `PENDING`으로 둔 뒤 철회 → worker 정상 주기로 다시 띄우자 `NO_CONSENT`(`CONSENT_NOT_GRANTED`), `attempts=0`, `first_sent_at` NULL |

### 운영(O)

확인 일시 12:25~12:30 KST. 운영자 API는 로컬 운영자 설정(`LEARNRUN_OPERATOR_LOGINS`·web secret)으로 로그인했다.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| O1 | 통과 | 계정 10개 × run 3개(러닝 리포트 30건 `GENERATED`) → 월 03:05 주간 10건 `GENERATED`. `POST /admin/feedback/samples {kind: WEEKLY_REPORT, size: 10, from, to}` 201·10건. 항목에 `weeklySections`(AI 글)·`inputSummary`(runs·plan·summary 수치 요약 포함)·`latencyMs`·`status`·`promptVersion=weekly-v1`·`validatorVersion=weekly-validator-v1`·`coachRulesVersion`. 응답 전체에 계정 id·reviewItemId·sampleId 밖의 UUID·`YYYY-MM-DD` 날짜·`weekStart` 0건. `kind` 없이 요청하면 `RUN_REPORT` 10건. quickstart 예시처럼 `from`·`to` 없이 보내면 422다(010 계약 그대로) |
| O2 | 서버 통과 | 주간 항목 `PUT /admin/feedback/review-items/{id} {verdict: UNSUITABLE, reason: TONE, hide: true}` 200 → 그 리포트 `ai_status=HIDDEN`, 앱 API 상세 `aiStatus=HIDDEN`·`aiSections=null`, summary(3회)는 그대로 |
| O3 | 통과 | `PUT /admin/feedback/settings {weeklyGenerationEnabled: false}` → 다음 주 run 3개는 러닝 리포트 `GENERATED`, 11-16 월 03:05 주간 3건 `PAUSED`(요청 `PAUSED`·사유 `PAUSED`, 수치 요약 있음). 다시 켠 뒤 25초 지나도 3건 `PAUSED` 그대로(소급 0) |
| O4 | 통과 | 한 계정의 주간 요청 `created_at`을 91일 전으로 바꾸고 정리 job 실행 → `input_summary`·`raw_response`·`validation` NULL, `purge_reason=RETENTION`. 리포트 `GENERATED`·AI 글 그대로, 다른 요청은 정리되지 않음(정리 1건) |

### 앱 화면(에뮬레이터)

환경: 에뮬레이터 `learnrun_s25plus`를 `-read-only -port 5558`로 띄움(API 36, 기기 시간대 UTC), serverDebug(`-Plearnrun.apiBaseUrl=http://10.0.2.2:18080/api/v1/`). 서버는 실제 시각으로 띄운 같은 로컬 서버. 에뮬레이터에 Google 계정이 없어 로컬 사용자·세션을 만들고 커밋하지 않은 임시 계측 테스트로 토큰을 앱 `TokenStore`에 넣었다. 앱에서 온보딩(질문 5개)을 마친 뒤 첫 측정 전 상태로 기록·설정 탭을 봤다. 서버 run 5개(10-20·10-22 유지, 10-27 도전 실패, 10-29 도전 통과, 10-31 유지)는 앱 기록 목록에 내려왔다. 확인 일시 2026-11-06 12:31~12:44 KST.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| W1 | 통과 | 기록 탭 "주간 리포트" → 목록 "10월 26일 ~ 11월 1일 · 3회 · 12.4km · 새 리포트". 상세에 "3회 · 12.4km · 1시간 18분", "주간 목표 3/3 달성", "지지난주보다 1회 더", "거리는 2.4km 더", 한 주 요약 → 러닝별 짚어보기(가장 좋았던·아쉬웠던) → 추세와 몸 상태 → 다음 주 계획, 맨 아래 집계 기준 시각. 상세를 열고 나오면 목록의 "새 리포트"가 사라지고 서버 `read_at`이 채워짐(N1 앞부분) |
| W3(카드 이동) | 통과 | "가장 좋았던 러닝" 카드(10월 29일 기록 도전)를 누르면 그 run의 011 상세가 열림. 판정 후보 문제(발견 사항 2)는 그대로다. 같은 앱의 10-20 기록 유지 run 상세는 "판정 통과"로 보여 사용자 눈에는 판정이 있는 run이다 |
| R1(011 상세) | 통과 | 10-29 run 상세 "AI 피드백"에 "잘한 점 → 아쉬운 점 → 다음엔" 순서로 칸 이름과 한 문장씩. 결과 화면 확인은 아래 첫 측정 줄 |
| R8(011 상세) | 통과 | `SENTENCES_V1` 결과(10-20 run) 상세에 칸 이름 없이 "오늘도 끝까지 잘 달렸어요." "다음에도 같은 페이스로 가요." 두 문장. 앱 로컬 DB는 새로 내려받은 것이라 앱 DB migration 경로는 이 확인에 들어 있지 않다 |
| W2·W9 | 통과 | 10-19 주 리포트(AI `REJECTED`, 지지난주 run 없음) 상세에 "2회 · 10.0km · 1시간 0분", "주간 목표 해당 없음", "비교할 지난 기록이 없어요"만 있고 AI 글·오류 문구 없음 |
| O2 | 통과 | 운영자 감춤(`HIDDEN`) 뒤 앱을 다시 열면 10-26 주 상세에서 AI 글(요약 문장·카드 이유·추세·계획)만 사라지고 수치 요약·짚어보기 카드는 그대로 |
| C1 | 통과 | 앱 설정 → 동의 관리에서 AI 피드백 동의 철회 → 주간 리포트 목록 맨 위 "설정에서 AI 피드백을 켤 수 있어요"와 "설정 열기", 이전 리포트 두 개 그대로. 참고: 서버 API로만 철회했을 때는 앱이 동의 상태를 다시 읽지 않아(`GET /me/consents` 호출 없음) 동의 관리 화면이 "동의했어요"로 남고 안내도 뜨지 않았다(다른 기기 철회 반영은 001 범위) |
| N3(설정 행) | 부분 | `POST_NOTIFICATIONS`를 거둔 뒤 설정 "주간 리포트 알림" 행에 "알림 권한이 없어 받을 수 없어요". 앱 handler가 수신 알림을 버리는지는 FCM 전달이 없어 보지 못함 |
| R2(결과 화면) | 통과 | 첫 측정 뒤 스테이지 1 기록 유지를 3분 넘게 달리고 끝냄(12:56·13:03·13:09 세 번, 서버 시각 실제). 세 번 모두 서버 결과가 `REJECTED`(SHORTFALL_MISMATCH·FACT_MISMATCH)였고, 결과 화면은 "다음에 고칠 점"(009) → "다음 러닝 제안"만 있고 AI 자리·오류 문구가 없었다 |
| R7(결과 화면) | 부분 | 12:56 run은 fake `SLOW(16000)`(서버 latency 16,010ms, `displayOnResult=false`). 종료 3초 뒤부터 50초 동안 결과 화면에 AI 자리·오류 문구 없음. 다만 15초 전 로딩 자리를 화면 위치에서 보지 못했고, 이 응답이 fake 기본 세 칸이라 고칠 점(FAST)과 맞지 않아 `REJECTED`로 끝나 011 상세 세 칸 표시는 이 run으로 보지 못했다(011 세 칸 표시는 R1 줄에서 확인) |
| R1(결과 화면) | 미확인 | 결과 화면에 세 칸이 뜨는 것을 보려고 fake 세 칸 응답을 두 번 넣었지만, 앱이 만든 고칠 점이 run마다 달라(FAST·SLOW) 미리 넣은 "아쉬운 점"이 검사에서 떨어졌다. 결과 화면 세 칸 순서·아래 항목 위치는 이번에 보지 못했다 |
| 첫 측정 | 참고 | 유효 첫 측정(3분 59초, 0.63km) 뒤 요청 `GENERATED`(ASSESSMENT, 세 칸). 측정 결과 화면에는 AI 자리가 없다(010과 같음) |

### 요약

- 통과: R3·R4·R5·R6·R8·R9, W1·W2·W4·W5·W6(스테이지 7 조건 빼고)·W7·W8·W9·W10·W11·W12·W13·W15, N2·N4·N5·N6(서버), C1~C6, O1~O4. R1·R7은 서버와 011 상세까지 통과, R2는 서버·결과 화면 통과.
- 실패: W3(발견 사항 2, 기록 유지 run이 짚어보기 후보에서 빠짐).
- 미실행·일부: W14(dev GMS 필요), N1 기기 알림 표시·탭 이동과 N3 handler 폐기(로컬에서 FCM 전달 불가), R1 결과 화면 세 칸, R7 결과 화면 15초 로딩 구간.
- 해당 없음: R10(quickstart에 없음).
- T098은 W14·N1·N3 일부·R1 결과 화면이 남아 완료로 표시하지 않는다.

### 후속 조치(2026-11-06)

- 발견 사항 1·2는 Bug S15P31E104-485(MR !454, 14:09 머지)로 고쳤다. `WeeklyRun.verdict()`가 기록 유지 run은 009 `report.passed`, 기록 도전은 004 `judgement_status`로 판정하고(앱 011과 같은 규칙), `clock-override`는 주간 전용 시계(`WeeklyClockConfig`, local·test 전용)로 scheduler·worker·notifier에 연결했다. W3와 같은 구성(유지 통과·유지 실패·도전 통과·판정 없는 짧은 run)을 실제 `runs:sync` 경로로 올리는 `WeeklyReviewPickSyncIntegrationTest`가 best=유지 통과, worst=유지 실패를 확인한다(Jenkins #768 통과).
- R1 결과 화면 세 칸은 별도 에뮬레이터 확인(fakeDebug, 12:28 KST)에서 결과 화면 "코치 한마디" 카드와 011 상세 "AI 피드백"에 세 칸이 칸 이름과 함께 나오는 것을 봤다. 로딩 표시와 15초 안 표시 시간은 재지 못했다.
- 확인 중 따로 찾은 문제: 목표 달성 직후 러닝 화면이 경과 3:15인데 "22분을 한 번에 이어 달렸어요 / 22:00 연속 달성"으로 나온다(006 범위, 018과 무관).
- 남은 것: W14(11/09 월 03:00 첫 실제 생성분으로 T097과 함께 기록), N1 기기 알림 표시·탭 이동, N3 handler 폐기, R7 15초 로딩 구간.

## T097 — dev 서버 실제 주간 리포트(quickstart W14)

dev 서버(GMS, `weekly-v1`, `weekly-validator-v1`)에서 실제로 만들어진 주간 요청 7건을 2026-11-10에 DB(`weekly_report_requests`)로 확인했다. 수동으로 만든 요청은 없다.

| 생성 시각(KST) | 주 | 건수 | 결과 | latency |
| --- | --- | --- | --- | --- |
| 11/05 18:00 | 10/26 | 2 | `REJECTED`(SECTION_MISMATCH) 2 | 12.4초, 19.8초 |
| 11/09 03:01(첫 정기 배치) | 11/02 | 4 | `REJECTED`(SECTION_MISMATCH) 3, `NO_CONSENT`(CONSENT_AGREED_AFTER_START) 1 | 8.7초, 11.1초, 12.9초 |
| 11/09 12:07 | 11/02 | 1 | `GENERATED` | 13.4초 |

- 검사 통과율: 보낸 6건 중 1건(17%). 탈락 5건은 모두 짚어보기 후보가 없거나 하나인 주에 모델이 `"picks":{"best":[],"worst":[]}`처럼 빈 배열을 보낸 경우로, 파서가 빈 배열을 칸이 있는 것으로 읽은 버그였다. 나머지 칸 내용은 정상이었다. Bug S15P31E104-501(MR !496, 11/09 17:51 머지)로 고쳤다.
- 잘린 응답: 0건. latency는 8.7~19.8초다.
- `NO_CONSENT` 1건은 주 시작 뒤에 동의한 계정이라 규칙대로 건너뛴 것이다.
- 입력 금지 패턴: 입력 요약 6건(동의 없는 1건은 입력 없음)에서 날짜(`YYYY-MM-DD`)·요일·UUID·이메일 0건. 좌표형 소수(정수 2~3자리 + 소수 5자리 이상) 52건이 걸렸지만 모두 `gapPaceSecPerKm`·`gapSplitPacesSecPerKm`·`cadence*Spm`·`distanceMeters` 값이고 위경도는 없다.

### 판정

- W14는 아직 통과로 보지 않는다. 고친 뒤 실제 생성분이 없어서, 검사 통과율을 다시 재지 못했다. dev 서버는 늦은 run이 들어올 때만 같은 주를 다시 만들어서, 팀원 계정을 건드리지 않고 강제로 다시 만들 방법이 없다.
- 다음 정기 배치(11/16 월 03:00 KST) 생성분으로 통과율·latency를 다시 적고, 그때 T097을 끝낸다. Q1·Q2는 T030·T115·T121에서 dev 경로로 잰 값을 쓴다.
