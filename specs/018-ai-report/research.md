> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

# Research: AI 러닝 리포트 — 러닝 리포트와 주간 리포트

**Input**: [spec.md](spec.md), 010 [plan](../010-ai-feedback/plan.md)·[research](../010-ai-feedback/research.md)·[contracts](../010-ai-feedback/contracts/), dev 코드(2026-11-05 기준 `server/src/main/java/com/learnrun/feedback`, `friends/push`, `profile`, `android/feature/{feedback,report,records}`, `android/app/.../push`·`settings`).

각 항목은 결정 → 이유 → 검토한 대안 순서다. 숫자는 spec Assumptions의 초안 값이며 설정으로 바꾼다(R15).

## R1. 러닝 리포트 출력 형식과 형식 버전

**결정**

- 새 프롬프트 템플릿 `report-v1`(`server/src/main/resources/feedback/prompts/report-v1/`)을 두고 `learnrun.feedback.prompt-version` 기본값을 `report-v1`로 바꾼다. 템플릿마다 출력 형식(`ResponseFormat`)이 정해진다: `feedback-v1` → `JSON_SENTENCES`, `report-v1` → `JSON_SECTIONS`.
- 모델 응답은 JSON `{"sections": {"good": "...", "shortfall": "...", "next": "..."}, "nextAction": "..."}`이다. 칸 이름은 `good`(잘한 점)·`shortfall`(아쉬운 점)·`next`(다음엔)으로 고정한다. 009의 `improvement`(고칠 점)와 헷갈리지 않게 `shortfall`을 쓴다.
- `feedback_results`에 `format_version text NOT NULL DEFAULT 'SENTENCES_V1'`과 `sections jsonb NULL`을 더한다. 기존 행은 마이그레이션 기본값으로 `SENTENCES_V1`이 되고 `sentences`를 그대로 둔다(FR-008). 세 칸 결과는 `format_version='SECTIONS_V1'`, `sentences='[]'`, `sections={good,shortfall,next}`다.
- 어떤 형식으로 만들지는 요청 행의 `prompt_version`이 아니라 **외부 호출 시점의 활성 템플릿**으로 정한다. 010 worker는 이미 호출 시점에 `PromptTemplateRegistry`로 렌더링하고 실제 쓴 버전을 요청 행에 다시 남긴다(010 T055). 그래서 배포 전에 쌓인 `PENDING` 요청도 배포 뒤 처리되면 세 칸이 된다(spec Edge Cases 마지막 줄).
- API `FeedbackView`에 `formatVersion`(`SENTENCES_V1`|`SECTIONS_V1`)과 `sections`(nullable)를 더한다. `sentences`는 기존 형식 결과에서만 채운다.

**이유**: 010 표·검사·worker·재시도·감춤을 그대로 쓰고 출력 모양만 바꾸는 가장 작은 변경이다. 템플릿 버전과 출력 형식을 묶어 두면 "어떤 형식으로 만들었나"를 요청 행만 보고 알 수 있다.

**대안**: (a) `sentences`에 세 문장을 순서대로 넣기 — 칸 이름이 위치로만 정해져 검사·표시가 깨지기 쉽고 V24 CHECK(최대 2개)를 풀어야 한다. (b) 새 표 `run_reports` — 010 반응·감춤·표본·정리 로직을 모두 복제해야 한다.

**구 버전 앱**: 세 칸 결과를 받은 구 버전 앱은 `sentences=[]`이라 AI 자리를 오류 없이 접는다. 팀 내부 배포라 강제 업데이트는 두지 않는다.

## R2. 러닝 리포트 검사

**결정**: `FeedbackOutputValidator` 앞단에 형식별 분기를 둔다. `JSON_SECTIONS`면 `SectionShapeCheck` → 칸별 문장 검사 → 칸 사이 검사 순서로 보고 처음 실패한 사유만 남긴다. 한 칸이라도 걸리면 리포트 전체가 `REJECTED`다(FR-002).

| 순서 | 검사 | 사유 코드 | 근거 |
| --- | --- | --- | --- |
| 1 | JSON 모양: `sections`에 키가 정확히 `good`·`shortfall`·`next`이고 모두 문자열 | `FORMAT` | FR-002 |
| 2 | 빈 칸(NFC·strip 뒤 0자) | `EMPTY_SECTION` | FR-002, US1-3 |
| 3 | 한 칸에 두 문장 이상(종결 부호 `.`·`!`·`?`·`。` 뒤에 글자가 더 있음) | `MULTI_SENTENCE` | FR-001 |
| 4 | 칸별 90자(code point) | `TOO_LONG` | FR-001 |
| 5 | 언어·코치 규칙·통증 원인(010 `LanguageCheck`·`CoachRuleCheck`·`PainCauseCheck`) | 010과 같음 | 010 FR-010·FR-013 |
| 6 | 숫자 일치(010 `NumberCheck`, 세 칸 전체) | `NUMBER_MISMATCH` | 010 FR-011 |
| 7 | "다음엔" 행동 일치(010 `ActionCheck`를 `next` 칸과 `nextAction`에만) | `ACTION_MISMATCH` | FR-004 |
| 8 | "아쉬운 점" 모순: `improvementKind`가 NONE이면 중립 문장 허용, 그 밖에는 `report-lexicon-v1.json`의 고칠 점별 반대 표현(예: VARIATION에 "고르게 유지")이 있으면 탈락 | `SHORTFALL_MISMATCH` | FR-003, US1-3 |
| 9 | "잘한 점" 사실: lexicon의 주장 표현(통과·완주·체크인·목표 범위)이 입력 조건(`passed=true`, 완주, `checkIn != null`, `inRangeTimeRatio` 존재)과 맞지 않으면 탈락 | `FACT_MISMATCH` | FR-003, US1-4 |

- `LengthCheck`의 상한을 생성자 인자로 받게 바꿔 010 형식은 60, 세 칸은 90을 쓴다.
- `ValidatorVersion.CURRENT`를 `validator-v2`로 올린다. 010 형식 검사 결과는 바뀌지 않는다.
- "잘한 점"의 근거 없는 칭찬은 lexicon으로 잡히는 표현만 자동으로 막고, 나머지는 운영자 표본 점검(US6, SC-006)으로 본다. 모든 칭찬을 기계로 판정할 수는 없다.

**대안**: 칸마다 모델에게 근거 필드(`evidenceKey`)를 같이 내게 하는 방법 — 응답이 길어져 SC-001 시간 한도에 불리하고 모델이 근거 키를 지어낼 수 있어 미뤘다.

## R3. 결과 화면 고정 높이

**결정**: 009 `FixedAiFeedbackContent`가 지금 측정하는 "2문장 × 60자 + 반응 버튼"을 "칸 이름 3개 + 칸당 90자 본문 3개 + 반응 버튼"으로 바꾼다. 측정용 자리는 `SectionBody("가".repeat(90))` 세 개와 칸 이름 `SectionLabel` 세 개로 만든다. 렌더링 대상은 `AiFeedbackSlot`에 더한 `sections`다. 010 형식(`sentences`)이 오는 경우는 결과 화면에서는 생기지 않지만(새로 만드는 결과는 세 칸) 같은 자리에 문장형으로 그리고 높이는 세 칸 기준을 그대로 쓴다.

**이유**: FR-006. 아래 항목이 밀리지 않는 규칙(010 FR-016)을 유지한다. 큰 글꼴·좁은 화면에서 넘치면 지금처럼 자리 안에서 스크롤한다.

**변경(2026-11-09, T116)**: 실기기(Z플립3)에서 실제 세 칸은 칸당 20~40자라 "도움이 됐어요" 아래가 카드 절반쯤 비었다. 대기(WAITING)만 위 높이를 쓰고, 완료(READY)는 그 높이를 상한으로 실제 내용 높이만 쓴다. 화면을 보는 중 대기에서 완료로 바뀌면 `LearnRunTheme.motion.medium`으로 줄이고, 처음부터 완료면 바로 내용 높이로 그린다. 카드는 커지지 않으므로 아래 항목은 위로만 움직인다. 상한을 넘는 내용은 지금처럼 카드 안에서 스크롤한다.

**변경(2026-11-16, S15P31E104-633)**: 대기(WAITING)와 완료(READY) 카드를 같은 모양·같은 크기로 그린다. 본문 칸은 둘 다 위 상한 높이로 고정하고, 대기는 제목 아래 줄에 "코치 한마디를 쓰고 있어요"를 둔다. 문장이 들어와도 카드 크기가 바뀌지 않아 화면이 출렁이지 않는다. 짧은 글이면 본문 칸 아래가 비는 것은 받아들였다(사용자 후속 의견, 010 Session 2026-11-16, US1 AS7). 같은 날 앞서 정한 "대기는 한 줄 높이" 방식은 이것으로 바꿨다.

**변경(2026-11-17, S15P31E104-661)**: 패널 제목을 "AI 코치 한마디"로 바꾸고 제목 아래 줄(대기 "코치 한마디를 쓰고 있어요", 완료 "AI가 기록을 읽고 썼어요")을 없앴다. 대기 문구는 완료 카드와 같은 크기의 흰 본문 칸 안 왼쪽 가운데에 `typography.bodySmall`·`textSecondary`로 둔다. 카드 크기는 위와 같이 대기·완료가 같다.

## R4. 주간 리포트 생성 시각과 사용자 시간대

**결정** (사용자 시간대 출처는 2026-11-05 확정)

- 서버에는 사용자 프로필 시간대 열이 없다. 사용자 시간대는 **그 사용자의 가장 최근 run(`runs.started_at` 최대)의 `zone_id`**로 정한다. spec FR-011·Edge Cases의 "사용자 시간대"가 이 값이다.
- `WeeklyReportScheduler`가 10분마다(`learnrun.feedback.weekly.tick=10m`) 돈다. 사용자별로 지금 시각을 그 zone으로 바꿔 아래 둘을 본다.
  1. **새 주 생성**: 그 zone 기준 이번 주 월요일 03:00이 지났고, 지난주(`belonging_week = 이번 주 월요일 - 7일`) 리포트 행이 없으며 리포트 대상 run이 있으면 리포트 행을 만든다. tick마다 보므로 리포트가 없던 주에 늦게 들어온 run도 매일 03:00을 기다리지 않고 10분 안에 처음 만든다(spec FR-013, US3-5, US4-6). 이번 주 월요일 03:00 ~ 다음 주 월요일 03:00이 곧 주가 끝난 뒤 7일 창이다.
  2. **늦은 run 확인(매일 03:00)**: 오늘 03:00이 지났고 그 날 아직 확인하지 않은 리포트(`last_checked_on < 오늘`)에서, 주가 끝난 날(일요일) 다음날부터 7일 안이고 `regenerated_count < 1`인데 포함 run 목록(`included_run_ids`)에 없는 대상 run이 있으면 다시 만든다(FR-013). 이때 현재 `AI_FEEDBACK` 동의가 현재 문구 버전이 아니면 다시 만들지 않는다(R11과 같은 기준). 리포트가 없던 주는 2번이 아니라 1번이 처리한다.
- 대상 사용자 후보는 `runs_user_belonging_week_idx`로 "지난 14일 안의 소속 주에 run이 있는 사용자"만 훑는다.
- 소속 주는 run에 저장된 `belonging_week`를 쓰고 다시 계산하지 않는다(spec Edge Cases 첫 줄).

**이유**: run의 `zone_id`는 001 FR-025로 시작 시점에 고정돼 있고, 주간 리포트는 지난주에 달린 사람에게만 만들므로 최근 run이 항상 있다. 10분 주기면 03:00 시작이 최대 10분 늦어도 09:00 완료 목표(SC-002)에 영향이 없다.

**대안**: (a) 001 프로필에 `zoneId` 필드 추가 — 001 계약 변경과 앱 업데이트가 필요하고 기기 시간대 변경 감지까지 만들어야 한다. 범위가 커서 뺐다. (b) 004 `weekly_run_guides.zone_id` — 스테이지 상태가 없는 사용자(첫 측정만 한 주)는 행이 없다.

**결정됨(2026-11-05)**: 해외 여행 중 run을 하면 다음 리포트가 그 시간대 기준으로 나간다. spec Edge Cases("시간대를 바꿔 월요일 03:00이 늦게 오면 그만큼 늦게")와 같은 동작이라 그대로 둔다.

**리포트 행의 `zone_id`**: 처음 만들 때 정한 zone을 행에 남기고 알림 시각(R12)과 시도 마감(R10)은 이 값으로 계산한다. 매일 늦은 run 확인은 tick 시점에 다시 구한 zone을 쓴다.

## R5. 리포트 대상 run과 늦은 run 판정

**결정**

- 리포트 대상 run: `runs.user_id = ?`, `belonging_week = 대상 주`, `report IS NOT NULL`(결과 저장 완료)이고 무효 측정이 아닌 run. 측정 run은 `measurement_results`가 유효로 있을 때만 넣고, 아직 결과가 없으면 이번 판정에서 빼고 다음 확인 때 늦은 run으로 본다.
- 늦은 run은 "서버에 언제 들어왔나"가 아니라 "리포트를 만들 때 넣은 run 목록에 없던 대상 run"으로 판정한다. `runs`에 생성 시각 열이 없고 `updated_at`은 판정·보고 갱신 때도 바뀌기 때문이다. 판정 시점이 주가 끝난 뒤 7일 안이어야 다시 만든다.
- 리포트 상세의 "이후 들어온 러닝은 이 리포트에 없어요"는 조회 시점에 대상 run 중 `included_run_ids`에 없는 것이 하나라도 있으면 `hasLaterRuns=true`로 내려 준다(FR-013).
- 기록 초기화 뒤에는 run이 지워져 리포트도 함께 지운다(R13). 초기화 뒤 남은 같은 주 run은 그 주 리포트가 없으므로 7일 안이면 처음 만드는 것으로 본다.

## R6. 한 주 요약 계산(FR-015)

**결정**: `WeeklySummaryCalculator`가 서버 DB 값으로 계산한다. AI는 이 값을 입력으로 받기만 한다.

| 값 | 계산 | 011·다른 spec과 맞추는 기준 |
| --- | --- | --- |
| 횟수 | 대상 run 수 | — |
| 총 거리 | 대상 run `tracking.distanceMeters` 합 | 011 `completed_records`의 `distance_meters` 합(011 FR-008)과 같은 필드 |
| 총 이동 시간 | 대상 run `tracking.movingMs` 합 | 011 상세 이동 시간과 같은 필드 |
| 목표 달성 | `weekly_run_guides(user, week).completed_runs`와 `weekly_frequency` | 004 완료 수, 012 FR-009(그 주 월요일 빈도). 행이 없거나 대상 run이 모두 측정(첫 측정·재측정)이면 `NOT_APPLICABLE`(spec Edge Cases) |
| 지지난주 대비 | 지지난주 대상 run으로 같은 세 값을 구해 차이 | 지지난주 대상 run이 없으면 `previous=null`(화면 "비교할 지난 기록이 없어요") |

- 화면 표기(`12.4km`, `1시간 18분`)는 앱이 001 표기 규칙으로 만든다. 숫자 일치 검사(R9)는 서버가 같은 표기 규칙으로 만든 허용 문자열 집합을 쓴다.
- 서버·앱 값이 같은지는 같은 샘플로 서버 계산 테스트와 앱 `WeeklySummaryDaoTest` 값을 대조하는 계약 테스트로 확인한다(SC-005).

## R7. 짚어보기 러닝 선택(FR-017)

**결정**: `ReviewPicker`가 서버에서 고른다. 비교 값은 `judgement`의 범위 안 시간 비율이다. 판정이 없는 run(`judgement_status IN ('PENDING','NOT_APPLICABLE')`, 측정, 저장 여부를 물은 짧은 기록)은 후보에서 뺀다. 동점 규칙은 spec 그대로(이동 시간 긴 것 → 늦게 시작한 것)이고, 고른 결과는 `picks` jsonb에 run id·소속 주 안 순번·날짜·종류·거리·판정과 함께 남긴다. 카드 값은 이 저장값을 그대로 쓴다(FR-018).

**이유**: 같은 입력이면 늘 같은 run을 고른다. AI가 실패해도 카드가 남는다(FR-025).

## R8. 주간 리포트 입력 요약(FR-022·FR-023)

**결정**

- `WeeklyReportInput` record를 허용 필드만으로 만든다. 날짜·요일·run id·좌표·이름·닉네임·연락처·계정 식별자를 담을 필드가 없다. run은 그 주 안 순번(`ordinal`, 시작 시각 순 1부터)으로만 가리킨다.
- 러닝별 줄(`WeeklyRunLine`)은 짚어보기 run과 최근 run을 합쳐 14개까지다. 나머지는 수치 요약에만 들어간다.
- 짚어보기 run에는 010 `FeedbackInput`을 그대로 붙인다(`FeedbackInputAssembler` 재사용). `FeedbackInput`은 이미 날짜 없는 허용 목록이다.
- 항목 목록 파일 `weekly-input-items-v1.json`을 두고, 각 항목이 010 `feedback-input-items`(010 FR-005·FR-006, 001 `AI_FEEDBACK` 동의 문구 1.1.0과 맞춘 목록)의 어느 항목을 묶은 값인지, 또는 건강 정보가 아닌 값(종류·판정·스테이지·횟수)인지 `consentBasis` 칸에 적는다. 010 목록에 없는 건강 항목은 넣지 않는다(spec FR-023). `InputItemsVersionGuard`처럼 기동 때 동의 문구 버전과 맞지 않으면 주간 생성만 멈춘다(FR-023).
- 동의 문구 버전은 올리지 않는다(spec FR-023, 2026-11-05 결정).

## R9. 주간 리포트 출력과 검사

**결정**: 프롬프트 `weekly-v1`, 응답 JSON은 아래 하나다.

```json
{"summary": ["..."], "picks": {"best": ["..."], "worst": ["..."]}, "trends": ["..."], "plan": ["..."]}
```

`picks.worst`는 서버가 아쉬웠던 run을 골랐을 때만 있어야 하고, 후보가 하나면 `picks.best`만(카드 이름은 "지난주 러닝"), 후보가 없으면 `picks` 자체가 없어야 한다. 입력에 `picks` 구성이 들어 있어 모델이 따를 수 있다.

| 순서 | 검사 | 사유 코드 |
| --- | --- | --- |
| 1 | JSON 모양·섹션 구성(입력의 picks 구성과 같은지), 문장 수(summary 1~2, picks 각 1~2, trends 2~3, plan 2~3) | `FORMAT`, `SECTION_MISMATCH` |
| 2 | 문장별 90자, 전체 700자 | `TOO_LONG`, `TOO_LONG_TOTAL` |
| 3 | 언어·코치 규칙·통증 원인(010 검사 재사용) | 010과 같음 |
| 4 | 숫자 일치: 모든 숫자가 입력 숫자나 서버가 만든 표기 문자열(예: `12.4`, `1시간 18분`, 차이 `1회`)에 있어야 함 | `NUMBER_MISMATCH` |
| 5 | 비교 문장: `previous=null`인데 "지지난주·전 주·보다" 계열 비교 표현 | `COMPARISON_WITHOUT_BASE` |
| 6 | 심박: 워치 run이 없는데 "심박" 계열 표현 | `HEART_RATE_WITHOUT_WATCH` |
| 7 | 다음 주 계획: 주간 빈도보다 큰 횟수, 기본 배치에 없는 종류(예: 배치에 CHALLENGE가 없는데 "기록 도전"), 009 추천이 CHALLENGE가 아닌데 "첫 러닝(부터) 기록 도전" | `PLAN_MISMATCH` |

- 한 섹션이라도 걸리면 AI 글 전체를 버린다(FR-024). 수치 요약·카드는 남는다(FR-025).
- 표현 목록은 `weekly-lexicon-v1.json`에 둔다.

## R10. 주간 리포트 worker·재시도·시간 한도

**결정**

- 요청 표 `weekly_report_requests`는 리포트 생성 회차마다 한 행(`generation` 0=처음, 1=다시 만들기)이고 `(report_id, generation)` unique다. worker는 010과 같은 `FOR UPDATE SKIP LOCKED` + lease 방식이다(별도 클래스 `WeeklyReportWorker`, 010 `FeedbackWorker`는 고치지 않는다).
- 시도는 처음 포함 최대 3회, 재시도 대상은 timeout·네트워크·5xx·429뿐이다(FR-026). 시도별 timeout 60초(배치라 15초 한도가 없다), 재시도 간격 1분·5분. 요청의 `deadline_at`은 `max(만든 날 사용자 zone 09:00, 만든 시각 + 30분)`이다(spec FR-026, 설정 `attempt-window`). 월요일 03:00대에 만든 리포트는 09:00, 09:00 뒤에 처음 만들거나 다시 만든 리포트는 30분 뒤가 마감이다. 다음 시도 예정 시각이 `deadline_at`을 넘으면 시도하지 않고 마지막 실패 상태로 끝낸다.
- 모두 timeout이면 `TIMED_OUT`, 그 밖은 `FAILED`와 사유를 남긴다.

**GMS 호출량**: 010과 같은 GMS endpoint·모델·credential을 쓰되 주간용 provider bean은 동시 실행 1, 초당 1회 limiter를 따로 둔다. 월요일 03:00~09:00은 러닝이 적은 시간대라 010 결과 화면 경로와 겹치는 일이 드물고, 겹쳐도 010 limiter는 그대로라 러닝 리포트 지연이 늘지 않는다. 한 건 20초로 잡아도 6시간에 1,000건 넘게 처리한다.

**max_output_tokens**: `GmsFeedbackProvider`의 고정값 1000을 `RenderedPrompt.maxOutputTokens`로 옮긴다. 세 칸은 1000, 주간은 3000(추론 토큰 포함)으로 시작하고 R14 실측으로 조정한다.

## R11. 동의(FR-014)

**결정**

- 생성 시점에 사용자의 현재 `AI_FEEDBACK` 동의가 현재 문구 버전으로 유효하지 않으면 리포트 행 자체를 만들지 않는다(수치 요약 포함).
- 유효하면 대상 run마다 010 `ConsentGate.check(userId, runId)`(run 시작 snapshot 동의 + 서버 이력)를 부른다. 하나라도 막히면 수치 요약·카드만 만들고 AI 상태를 `NO_CONSENT`로 둔다. 외부 요청은 없다.
- worker는 외부 호출 직전에 같은 두 판정을 다시 하고, 막히면 본문 없이 `NO_CONSENT`로 끝낸다. 응답 저장 직전에도 다시 본다(010 T072와 같음).
- 철회 정리: 010 `FeedbackPurgeService`가 받는 `ConsentWithdrawn`을 `WeeklyReportPurgeService`도 받아 그 사용자의 `weekly_report_requests` 입력 요약·응답 원문·검사 상세와 표본 링크를 지운다. 매시 `FeedbackRetentionJob` 실행 때 주간 표도 같이 훑는다(FR-034, SC-011).

## R12. 알림(FR-030·FR-031)

**결정**

- 설정 값은 001 `user_profiles.weekly_report_notification_receive boolean NOT NULL DEFAULT true`로 둔다. 014 `friendNotificationReceive`와 같은 방식(001 공통 계약 1.5.0 선택 필드 — 001 계약은 2026-11-03 002 개정으로 이미 1.4.0이다, `PATCH /me/profile`, 앱 Room `user_profiles` 열)이다. 기록 초기화는 `user_profiles` 행을 지우고 기본값으로 다시 넣으므로 자동으로 기본값(켜짐)이 된다(FR-035).
- 발송은 014 FCM 경로를 같이 쓴다(2026-11-05 확정). `FcmSender`가 `FriendPushMessage`에 묶여 있으므로 `friends/push`에 `PushMessage` interface(`recipientId`, `data(Instant)`, `priority`, `ttl`, `collapseKey`)를 두고 `FriendPushMessage`와 새 `WeeklyReportPushMessage`가 구현한다. token 관리·무효 token 삭제·재시도는 그대로다. FCM credential도 `learnrun.friends.push.*`를 같이 쓴다.
- payload(data-only): `schema=1`, `type=WEEKLY_REPORT_READY`, `sentAt`, `accountHint`, `phraseKey=weekly_report.ready`, `weekStart`(ISO 날짜). 건강 정보·숫자는 넣지 않는다. 문구는 앱이 `phraseKey`로 고른다("지난주 리포트가 나왔어요").
- `WeeklyReportNotifier`가 5분마다 `notified_at IS NULL AND notify_state='WAITING'`인 리포트를 본다. 처음 만든 시각이 사용자 zone 09:00 전이면 09:00 이후에, 뒤면 바로 보낸다. 지금이 그날 21:00 이후면 보내지 않고 `notify_state='SKIPPED_LATE'`다. 보내기 직전에 설정이 꺼져 있으면 `SKIPPED_OFF`다. 다시 만들기는 `notify_state`를 건드리지 않는다.
- OS 알림 권한은 서버가 모른다. 앱 `WeeklyReportPushHandler`가 014 handler 4단계처럼 `PermissionState.notification`이 허용이 아니면 버리고, 로컬 프로필의 토글이 꺼져 있어도 버린다(다른 기기에서 막 끈 경우).
- 탭하면 `MainActivity`에 `destination=weekly_report`, `weekStart` extra를 넘겨 그 리포트 상세를 연다. 채널은 `weekly_report`(중요도 DEFAULT, 이름 "주간 리포트")다.

**대안**: 012 기기 안 예약 알림 — 서버가 리포트를 만든 뒤 알려야 해서 쓸 수 없다(spec Assumptions).

## R13. 저장·보관·삭제

**결정**

- 사용자에게 보이는 내용은 `weekly_reports`, 운영 기록은 `weekly_report_requests`에 둔다. 010의 결과/요청 분리와 같다.
- 90일 보관과 철회 정리는 요청 행의 `input_summary`·`raw_response`·`validation`만 지우고 `purged_at`·`purge_reason`을 남긴다(FR-034).
- 탈퇴: `weekly_reports.user_id → users ON DELETE CASCADE`, 요청은 리포트 cascade. 표본 항목은 010처럼 요청 삭제 trigger가 지운다.
- 기록 초기화: `AccountResetService.USER_TABLES`에 두 표를 넣고 001 spec FR-031 표에 행 두 개를 더한다(FR-035). `AccountResetIntegrationTest`가 계정 열이 있는 표를 모두 찾으므로 빠뜨리면 테스트가 잡는다.
- 앱 Room에는 `weekly_reports`(목록·상세용 사용자 내용과 `readAt`)만 둔다. 계정별 DB라 탈퇴·초기화는 기존 `UserDatabaseProvider.delete`·초기화 경로로 지워진다.

## R14. SC-001 지연 위험과 실측

**위험**: 세 칸·칸당 90자로 출력이 010(최대 2×60자)의 두 배 이상이다. dev 서버 모델 `gpt-6-luna`는 추론 토큰이 응답 시간을 좌우해 출력 증가분보다 더 늘 수 있다. SC-001은 결과 화면 진입부터 15초 안 표시 90% 이상이다.

**결정**

- US1 구현(프롬프트·검사·worker, T021~T029)을 마친 뒤 quickstart Q1로 **로컬 서버**에 실제 GMS를 연결해 20회 부르고 `feedback_requests.latency_ms` p50·p90을 기록한다(T030). 서버 처리 기준 p90이 10초(앱 동기화·polling 여유 5초) 이내여야 `report-v1`을 기본값으로 켠다(T031, 2026-11-05 결정). dev 서버 배포 뒤 같은 측정을 한 번 더 한다(T097).
- 넘으면 spec Assumptions 순서대로 출력 길이를 먼저 줄인다: 칸당 90자 → 60자(`learnrun.feedback.report.max-section-length`) → 프롬프트 지시 축약. 그래도 넘으면 GMS Responses API의 `reasoning.effort=low` 옵션(`learnrun.feedback.gms.reasoning-effort`, 기본 비움)을 켜 본다. 15초 한도는 바꾸지 않는다.
- 측정 결과는 `verification.md`에 남긴다.

## R15. 초안 값 정리

| 값 | 설정 키 | 기본 |
| --- | --- | --- |
| 러닝 리포트 칸당 길이 | `learnrun.feedback.report.max-section-length` | 90 |
| 주간 생성 시작·매일 확인 | `learnrun.feedback.weekly.generate-at` | `03:00` |
| 주간 완료 목표·시도 마감 | `learnrun.feedback.weekly.deadline-at` | `09:00` |
| 09:00 뒤에 만든 리포트의 시도 시간 | `learnrun.feedback.weekly.attempt-window` | 30m |
| 알림 발송·마지막 발송 | `learnrun.feedback.weekly.notify-at`·`notify-until` | `09:00`·`21:00` |
| 늦은 run 반영 기간·다시 만들기 횟수 | `learnrun.feedback.weekly.late-window`·`max-regenerations` | `7d`·1 |
| 시도 수·시도별 timeout | `learnrun.feedback.weekly.max-attempts`·`gms-timeout` | 3·60s |
| 러닝별 줄 최대 | `learnrun.feedback.weekly.max-run-lines` | 14 |
| 문장당·전체 길이 | `learnrun.feedback.weekly.max-sentence-length`·`max-total-length` | 90·700 |
| scheduler·notifier 주기 | `learnrun.feedback.weekly.tick`·`notify-tick` | 10m·5m |
| 보관 기간 | 010 `learnrun.feedback.retention.period` 공용 | 90d |

## R16. 운영자 기능(FR-027·FR-033)

**결정** (어드민 웹 변경 없음은 2026-11-05 확정)

- 일시 중지: `feedback_settings`에 `weekly_generation_enabled boolean NOT NULL DEFAULT true`를 더하고, 이력 표에 `target`(`RUN_REPORT`|`WEEKLY_REPORT`)을 더한다. `PUT /admin/feedback/settings`가 `weeklyGenerationEnabled`를 받는다. 멈춘 동안 만든 주간 리포트는 AI 상태 `PAUSED`이고 다시 켜도 소급하지 않는다.
- 표본: `POST /admin/feedback/samples`에 `kind`(`RUN_REPORT` 기본 | `WEEKLY_REPORT`)를 더한다. `feedback_review_items`에 `kind`, 러닝 리포트 세 칸 복사본(`sections`), 주간 섹션 복사본(`weekly_sections`)을 더하고, 주간 요청과의 대응은 `weekly_report_review_links`에 둔다. 감추면 `weekly_reports.ai_status='HIDDEN'`이고 AI 글만 비운다.
- 어드민 웹(016 `web/`)은 고치지 않는다. 010 품질 점검도 웹 화면 없이 운영자 API로만 쓰고 있어 같은 방식을 따른다.

## R17. 앱 구성

**결정**

- 서버 API: `GET /me/weekly-reports?cursor`(변경분, 010 `/me/feedback`과 같은 cursor 규칙), `GET /me/weekly-reports/{weekStart}`(단건), `PUT /me/weekly-reports/{weekStart}/read`(outbox, 처음 읽은 시각만 유지). 상세는 Room에서 그린다.
- Android 도메인: `core/domain/.../weeklyreport/`에 `WeeklyReportRepository`·`WeeklyReport` 모델. 데이터: `core/data/.../weeklyreport/`(Api·Entity·Dao·Repository·ReadMutation), Room 20 → 21 AutoMigration(`weekly_reports` 표, `feedback_results.format_version`·`sections`, `user_profiles.weekly_report_notification_receive`).
- 화면은 011이 소유하므로 `feature/records`에 `weekly/` 패키지를 두고 route `records/weekly`(목록)·`records/weekly/{weekStart}`(상세)를 더한다. 진입점은 기록 메인의 체중 버튼과 같은 방식의 "주간 리포트" 줄이다.
- "새 리포트" 표시용 공용 컴포넌트가 designsystem에 없어 `LearnRunNewBadge`를 designsystem에 먼저 더하고 상태별 `@Preview`를 붙인다(DESIGN.md 공용 UI 우선). 색은 기존 강조 토큰을 쓴다.
- 설정 토글은 `app/settings/SettingsScreen.kt`의 `SettingsGroup.NOTIFICATION`에 `WEEKLY_REPORT` 항목을 012 항목 아래 더하고, 014 `FriendSettingsViewModel`처럼 `profiles.patch(ProfilePatch(weeklyReportNotificationReceive = ...))`로 저장한다. 권한이 없으면 행 설명에 "알림 권한이 없어 받을 수 없어요"를 보인다.

## R18. 추천 이유 출력 형식과 프롬프트 `report-v2` (US7, 2026-11-09)

**결정**

- 새 템플릿 `report-v2`(`server/src/main/resources/feedback/prompts/report-v2/`)를 두고 `PromptTemplateRegistry.SHAPES`에 `report-v2 → JSON_SECTIONS`로 등록한다. 응답은 `report-v1` JSON에 `recommendationReason` 키 하나를 더한 모양이다: `{"sections": {...}, "nextAction": "...", "recommendationReason": "문장" | null}`.
- 형식 버전(`SECTIONS_V1`)은 올리지 않는다. 세 칸 모양이 그대로라 앱이 형식으로 분기할 일이 없고, 추천 이유는 결과 행의 별도 열과 API 별도 필드로 둔다(R20). 구 버전 앱은 모르는 필드를 무시한다(`NetworkJson` `ignoreUnknownKeys`).
- `recommendationKind`가 null(측정 run)이면 프롬프트가 `recommendationReason`을 null로 내라고 지시하고, 값이 와도 버린다(FR-036).
- 기본 템플릿 전환은 `report-v1` 때처럼 실측 뒤 한다(R21). 되돌릴 때는 `LEARNRUN_FEEDBACK_PROMPT_VERSION=report-v1`이다.

**이유**: 요청 한 번에 같이 받아야 지연·비용이 그대로다(FR-037). 템플릿 버전으로 켜고 끌 수 있어 SC-012를 넘으면 설정만 바꿔 되돌린다.

**대안**: (a) 추천 이유용 요청을 따로 보내기 — 요청 수·크레딧이 두 배이고 15초 안에 두 응답을 기다려야 한다. (b) `SECTIONS_V2` 형식으로 네 번째 칸 — DB CHECK·앱 분기·세 렌더러(009·011·feedback)를 모두 바꿔야 하고, 추천 이유는 AI 카드가 아니라 추천 자리에 붙으므로 칸으로 볼 이유가 없다.

## R19. 추천 이유 입력과 검사 (FR-038·FR-039)

**입력**

- `FeedbackInput`에 `recommendationReasons`(문자열 목록: `BELOW_THRESHOLD`·`FATIGUE_SIGNAL`·`RPE_HIGH`·`CHECKIN_FATIGUE_HIGH`·`NOT_CHALLENGE`)와 `challengeThresholdPercent`(95)를 더한다. 값은 worker 시점 `run.getReport().recommendation()`의 `kind`와 `reason`(앱 `RecommendationPolicy`가 쉼표로 이은 값)에서 만든다. 알 수 없는 사유 코드는 빼고 로그에 남긴다.
- 입력 항목 목록은 `input-items-v2.json`으로 새로 만든다. `consentTextVersion`은 v1과 같게 둬서 `InputItemsVersionGuard`가 생성을 멈추지 않는다(가드는 동의 문구 버전만 비교한다). 두 항목은 추천 종류에서 나온 코칭 기준 값이라 동의 문구를 바꾸지 않는다(FR-038, FR-023과 같은 판단).
- 입력 항목 파일은 템플릿과 상관없이 `input-items-v2` 하나를 쓴다(`InputItemsFile`이 한 파일만 읽는다). `report-v1`에도 두 항목이 들어가지만 v1 프롬프트는 쓰지 않는다. 010 `FeedbackInput` 계약(010 contracts/openapi.yaml)에도 두 필드를 더했다.

**검사** — `RecommendationReasonValidator`를 세 칸 검사(`ReportOutputValidator`) 뒤에 따로 돌린다. 세 칸이 `Rejected`면 돌리지 않는다. 처음 실패한 사유만 남긴다.

| 순서 | 검사 | 사유 코드 |
| --- | --- | --- |
| 1 | 추천이 없는데 값이 옴 / 추천이 있는데 null·빈 문자열 | `REASON_UNEXPECTED` / `REASON_EMPTY` |
| 2 | 두 문장 이상, 90자 초과 | `REASON_MULTI_SENTENCE`, `REASON_TOO_LONG` |
| 3 | 010 `LanguageCheck`·`CoachRuleCheck`·`PainCauseCheck` | 010과 같음 앞에 `REASON_` |
| 4 | 010 `NumberCheck`(허용 집합에 `challengeThresholdPercent` 더함) | `REASON_NUMBER_MISMATCH` |
| 5 | 행동 일치: `recommendation-reason-lexicon-v1.json`의 추천 종류별 금지 표현(MAINTENANCE에 "도전해", CHALLENGE에 "쉬어 가요"·"유지로 가요" 등) | `REASON_ACTION_MISMATCH` |
| 6 | 사유 일치: MAINTENANCE면 문장이 `recommendationReasons` 중 하나의 lexicon 표현을 담아야 하고, 목록에 없는 사유의 표현(예: 사유에 FATIGUE_SIGNAL이 없는데 "피로 신호")을 담으면 탈락. CHALLENGE면 억제 사유 표현이 있으면 탈락. 억제 사유 표현은 뒤로 절 경계(lexicon `clauseBreaks`: "지만"·"고"·"며" 등) 전까지 '없'·'않'이 있으면 부정으로 보고 세지 않는다. 기록 유지가 말해야 할 사유는 표현 뒤 6글자 안만 본다 | `REASON_BASIS_MISMATCH` |

- 결과는 세 칸 결과와 따로 저장한다(R20). 세 칸 `GENERATED` + 이유 탈락이면 결과 상태는 `GENERATED`이고 이유 상태만 `REJECTED`다.
- `ValidatorVersion.CURRENT`를 `validator-v3`으로 올린다. 세 칸 검사는 바뀌지 않는다.
- 부정 범위는 처음에 "표현 뒤 6글자"였는데, T115 실측에서 모델이 "피로 신호와 높은 체감 강도, 높은 체크인 피로도가 없었어요"처럼 사유를 나열하고 끝에서 한 번에 부정해 기록 도전 이유 3건이 모두 떨어졌다. 그래서 억제 사유는 절 끝까지로 넓혔다. "피로 신호가 보였지만 페이스는 문제없었어요", "피로 신호가 보이고 무리하지 않게 지켰어요"처럼 절이 바뀐 뒤의 부정은 세지 않는다. 기록 유지가 말해야 할 사유는 넓히면 "기록 유지 달리기라 부담 없이"를 부정으로 읽어 맞는 문장을 떨어뜨리므로 6글자를 유지한다. `ValidatorVersion`은 `validator-v3` 그대로다. 이 규칙이 바뀌기 전에는 기본 템플릿이 `report-v1`이라 이유 검사 결과가 하나도 저장되지 않았다.

**대안**: 사유 일치를 모델이 낸 사유 코드로 검사(`reasonCodes` 필드를 더 받기) — 출력이 길어지고 모델이 코드를 지어낼 수 있다. 문장 lexicon으로 잡히지 않는 어긋남은 운영자 표본(FR-042)으로 본다.

## R20. 추천이 바뀌는 경우와 저장 (FR-040)

**사실(2026-11-09 dev 코드)**: 결과 화면에서 체감 강도를 나중에 고르면 `ResultViewModel`이 `RecommendationUpdates.recalculated`로 추천을 다시 계산하고 REPORT 영역을 outbox로 다시 올린다. 서버 `FeedbackRequestService.ensure`는 이미 요청이 있으면 다시 만들지 않고, worker는 처리 시점의 `run.getReport()`를 읽는다. 그래서 이유가 바뀌기 전 추천으로 만들어질 수 있다(기존 "다음엔" 행동 검사도 같은 경쟁이 있다).

**결정**

- 결과 행에 이유를 만들 때 쓴 추천을 `recommendation_basis`(`{"kind": "...", "reasons": [...]}`)로 함께 남긴다. API `FeedbackView.recommendationReason`이 `{text, basis}`를 내려주고, 앱은 지금 화면의 `RecommendationLine`(kind)과 로컬 추천의 `reason`을 정렬한 집합으로 비교해 같을 때만 그린다.
- 다르면 그리지 않고, 다시 만들지 않는다(spec FR-040). 추천이 바뀐 run의 비율은 SC-013 표본과 함께 본다.
- 앱 비교는 순수 함수(`RecommendationReasonMatcher`, core/domain)로 두고 JVM 테스트한다.

**대안**: 추천이 바뀌면 이유만 다시 생성 — 요청이 늘고 15초 안에 다시 오기 어렵다. 추천 확정(`recommendationClosedAt`) 뒤에만 생성 — 결과 화면에서 이유를 볼 수 없게 된다.

## R21. 표시와 실측 (FR-040, SC-012)

- 009 `ResultScreen`의 `RecommendationBlock` 안, 추천 문구 아래에 이유 한 줄을 그린다. 로딩 표시와 고정 높이는 두지 않는다. 결과 화면 AI 카드와 같은 `FeedbackPoller` 결과(15초 polling)를 써서 15초 안에 온 경우에만 붙인다. 글자·색은 기존 본문 보조 토큰(`LearnRunTheme`)을 쓰고 새 컴포넌트는 만들지 않는다(designsystem `LearnRunLabeledText`가 맞지 않으면 그때 designsystem에 더한다).
- 011 상세와 `feature/feedback` `AiFeedbackDetailSection`은 바꾸지 않는다(FR-041).
- 실측: quickstart Q3. 로컬 서버에서 `report-v1`과 `report-v2`를 같은 샘플 20개로 각각 재서 p90 차이 ≤ 2초, 세 칸 통과율이 v1 이상이면 기본값을 `report-v2`로 바꾼다(SC-012). 넘으면 이유 최대 길이 90 → 60자, 그다음 지시 축약 순서로 줄인다.

## R22. 운영자 점검 (FR-042)

- `feedback_review_items`에 `recommendation_reason text NULL`, `recommendation_basis jsonb NULL` 복사본을 더한다. 표본 응답에 추천 종류·사유·이유를 같이 내린다.
- 판정 PUT에 `target`(`REPORT` 기본 | `RECOMMENDATION_REASON`)을 더한다. `RECOMMENDATION_REASON`으로 UNSUITABLE + hide면 결과 행의 이유만 비우고 이유 상태를 `HIDDEN`으로 바꾼다. 세 칸은 그대로다.
- 어드민 웹은 바꾸지 않는다(R16과 같음).

## R23. 결과 수준 안내 이유 `report-v3` (FR-036·FR-038·FR-040, T117~T121, 2026-11-09)

- 사용자가 원한 피드백은 "지금 달리기 수준을 보면 다음엔 N단계까지 도전해 봐도 괜찮아요"였다. 그래서 결과 수준 안내(009 FR-044)에 이유를 붙이고, 이유가 늘 "기록 유지 달리기였어요"뿐인 NOT_CHALLENGE 단독 기록 유지는 이유를 받지 않는다. 화면의 "알겠어요" 버튼도 없앤다(009 FR-021 개정).
- 입력: `FeedbackInput.levelGuidance`(kind, stageNumber, journeyKind, today 값, 안내 단계 목표). `LevelGuidanceReader`가 run 시작 조건의 사다리(`StageStore.ladder`)를 `JourneyLadder.step`으로 다시 풀어 안내 단계 유지 목표를 얻고, 오늘 값은 앱 `ResultLevelRule.basisOf`와 같이 고른다(HOLD 시간·거리는 최대 연속 값, EXTEND는 고정 시간 안 거리, REDUCE는 목표 거리 기록). 사다리·측정이 맞지 않으면 단계만 남기고 이유를 받지 않는다. 단계는 report 값 그대로이며 모델이 정하지 않는다.
- 입력 항목 파일은 `input-items-v3`. 오늘 값은 동의 문구의 "달린 시간·거리", 안내 단계와 목표는 v1부터 보내던 스테이지 단계·목표라 동의 문구 버전 1.1.0을 유지한다.
- 검사(validator-v4): 안내 단계를 "N단계"로 말해야 하고, 안내 단계·지금 단계 말고 다른 단계 번호를 말하면 탈락(`REASON_BASIS_MISMATCH`). 반대 행동은 기록 도전과 같은 표현(쉬기·유지·단계 낮추기)을 막는다. 근거 거리는 차이가 수십 m라 km 소수 2자리까지 허용한다.
- 저장·표시: 결과 basis에 `levelStageNumber`를 더한다(추천 이유면 키 없음). 앱은 지금 안내가 CAN_CLEAR_HIGHER이고 단계가 같을 때만 안내 문구 아래 이유를 그린다. 체감 강도를 바꿔 안내가 사라지면 숨긴다.
- 켜기 판단: p90 차이 2.07초로 SC-012를 0.07초 넘었지만 사용자 확인 뒤 기본값으로 켰다(spec SC-012 예외). dev 실사용 run 20건이 쌓이면 처리 시간 p90과 세 칸 통과율을 다시 보고, 기준을 넘으면 `report-v2`로 되돌린다.
- `report-v3`의 `max_output_tokens`는 1600이다. 1000이면 안내 이유까지 쓰는 응답의 추론 토큰이 500~770개라 30건 중 3건이 끊겨 비었다(T121).


## R24. 실패 러닝의 "아쉬운 점" `report-v4` (FR-003, T122~T124, 2026-11-10)

- 009 고칠 점은 페이스 계열(FATIGUE·VARIATION·FAST·SLOW)과 NONE뿐이라, 목표 시간·거리를 못 채워 실패한 러닝도 페이스가 범위 안이면 NONE이다. `report-v3` 지시 4는 NONE이면 중립 문장을 쓰라고 해서, 실기기에서 30분 도전을 24분에 멈춘 실패에 "이번엔 크게 아쉬운 점이 없었어요"가 나왔다.
- 009 고칠 점에 목표 미달 종류를 더하는 안은 001 계약·앱·서버·Room이 함께 바뀌어 고르지 않았다. AI 규칙만 바꾼다.
- 프롬프트 `report-v4`: `report-v3`에서 지시 4 한 줄만 바꿔, `passed=false`이고 고칠 점이 NONE이면 목표를 못 채운 사실을 오늘 값(`movingMs`·`distanceMeters`)과 목표 값으로 쓰게 한다. 입력·출력 모양·토큰 한도(1600)는 `report-v3`와 같다.
- 검사(validator-v5): `ShortfallCheck`가 `passed=false`이고 고칠 점이 NONE·없음이면 칸 전체가 중립 문장일 때 `SHORTFALL_MISMATCH`(`GOAL_MISSED:<표현>`)로 버린다. 판정이 없는 러닝(`passed=null`)은 전처럼 중립 문장을 받는다. 검사는 프롬프트 버전과 상관없이 적용해서, `report-v3` 이하로 되돌리면 실패+NONE 러닝은 중립 문장이 와서 AI 카드가 접힐 수 있다(틀린 문장을 보이는 것보다 낫다).

## R25. 첫 측정 배치 요약 `report-v5` (FR-043~FR-047, User Story 8, 2026-11-10)

- 출력 모양: 세 칸 키(good·shortfall·next)를 그대로 쓰고 뜻만 "측정 결과 / 이렇게 정했어요 / 1단계는"으로 바꾼다. 새 키를 만들면 파서·검사·`sections` 저장·앱 DTO·Room이 모두 바뀌는데, 칸 수와 길이 규칙이 같아 얻는 것이 없다. 앱은 응답의 `placement` 표시를 보고 칸 이름만 바꾼다.
- 입력(`input-items-v4`): `FeedbackInput.placement` = {journeyKind, axis, fixedDurationMs·fixedDistanceMeters, measuredSustainedMs, measuredDistanceMeters, reachableDistanceMeters 또는 reachableTimeMs, marginRatio(0.9), stage1Goal(durationMs·distanceMeters·targetTimeMs), stage1PaceFastSecPerKm·SlowSecPerKm, walkingPaceSecPerKm(버티기만, 510)}. `PlacementReader`가 측정 run의 `measurement_results`(type FIRST, valid)와 `journeys.start_basis_id`로 이어진 여정을 찾고, 사다리를 `JourneyLadder.step(plan, 1)`로 풀어 1단계 목표·범위를 얻는다. 갈 수 있는 거리·기록은 서버 `Vdot.of`·`distanceFor`·`durationFor`로 004와 같게 계산한다. 하나라도 못 구하면 null이고 지금 세 칸을 만든다.
- 기다리기: 측정 결과는 체감 강도를 고른 뒤 저장되고, 여정은 첫 여정 화면에서 "시작"을 눌러야 생긴다. worker는 FIRST 측정 run이면 연결된 여정이 생기거나 요청 뒤 10분이 지날 때까지 집어 가지 않는다(claim 조건). 10분이 지나면 placement 없이 만든다.
- 프롬프트 `report-v5`: `report-v4` + 지시 하나. `placement`가 있으면 세 칸을 배치 요약으로 쓰고, 칸마다 따로 읽혀도 자연스럽게 쓰며("그 기록이면" 금지), VDOT·예상 거리 같은 용어 대신 "이 페이스면 30분에 4.4km쯤 갈 수 있어요"처럼 풀어 쓴다. 여유 비율은 "조금 여유를 두고"처럼 말한다.
- 검사(`validator-v6`, `PlacementCheck`): placement가 있을 때만 돈다. "이렇게 정했어요"와 "1단계는" 중 하나 이상에 1단계 목표 값(거리 km 소수 2자리·시간 분)이 있어야 하고, 1이 아닌 단계 번호, 칸 첫머리의 지시 표현("그 기록이면", "그래서", "이 기록으로", "그러니")은 탈락. 숫자 허용 집합에 placement 값을 더한다. 고칠 점·행동 일치 검사는 측정 run에 대상이 없어 그대로 지나간다.
- 검사(`validator-v7`, 2026-11-11 T136): v6에 더해 늘리기·줄이기는 "이렇게 정했어요"에 갈 수 있는 거리·기록이 있어야 한다. 1단계 값만 말하면 탈락(Bug 513 재발 방지). 1단계 값·갈 수 있는 값은 숫자 앞뒤 경계로 찾는다.
- 앱: `FeedbackView.Ready.placement`(서버 `placement` boolean, Room 열)로 011 상세 칸 이름을 바꾸고, 홈 카드는 첫 측정 run의 피드백이 placement이고 GENERATED이며 기록 유지·기록 도전 run이 없고 닫지 않았을 때만 보인다. 닫힘은 DataStore에 run id로 남긴다. (2026-11-11 T137 개정) 홈 카드와 닫힘을 없애고 004 단계 시트 slot(`stageSheetContent`)으로 1단계 시트 출발 버튼 위에 그린다. 첫 러닝은 이 시트를 지나야 시작하므로 놓치지 않는다. 기다리는 중이면 `refreshPending`을 10초 간격 18번까지 부른다(저장소가 같은 run은 30초에 한 번만 조회).
