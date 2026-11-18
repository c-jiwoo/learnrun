# Data Model: AI 러닝 리포트

010 [data-model](../010-ai-feedback/data-model.md)에 더하거나 바꾸는 것만 적는다. 서버 표는 PostgreSQL, 앱은 Room이다. migration은 018 전체를 V42 한 파일로 둔다(파일 번호는 구현 때 dev 마지막 번호 다음으로 다시 확인한다. 2026-11-05 dev 마지막은 V41).

## 1. 러닝 리포트 — `feedback_results` 변경

| 열 | 타입 | 규칙 |
| --- | --- | --- |
| format_version | text NOT NULL DEFAULT 'SENTENCES_V1' | `SENTENCES_V1`(010 문장형) \| `SECTIONS_V1`(018 세 칸). 기존 행은 기본값으로 채워진다 |
| sections | jsonb NULL | `{"good": str, "shortfall": str, "next": str}`. `SECTIONS_V1`이고 상태가 `GENERATED`일 때만 값이 있다 |

CHECK 추가:

- `format_version = 'SENTENCES_V1' OR jsonb_array_length(sentences) = 0`
- `(sections IS NULL) OR (format_version = 'SECTIONS_V1' AND status = 'GENERATED' AND jsonb_typeof(sections) = 'object')`
- 감추면(`HIDDEN`) 010처럼 문장과 `sections`를 비운다.

`feedback_requests`는 열을 더하지 않는다. 어떤 형식으로 만들었는지는 `prompt_version`(`feedback-v1`|`report-v1`)으로 안다. `validator_version`은 `validator-v2`가 된다.

앱 Room `feedback_results`: `format_version TEXT NOT NULL DEFAULT 'SENTENCES_V1'`, `sections TEXT NULL`(JSON). 도메인 `FeedbackView.Ready`에 `sections: ReportSections?`를 더한다.

## 2. 주간 리포트 — `weekly_reports`

사용자에게 보이는 내용이다. 사용자·소속 주마다 한 행(FR-012).

| 열 | 타입 | 규칙 |
| --- | --- | --- |
| user_id | uuid FK users ON DELETE CASCADE | PK 일부 |
| week_start | date | PK 일부. 월요일(`isodow=1`) |
| zone_id | text | 처음 만들 때의 사용자 시간대(가장 최근 run의 `zone_id`, research R4). 알림 시각과 요청 `deadline_at` 계산에 쓴다 |
| summary | jsonb NOT NULL | `WeeklySummary`(아래). 서버 계산 값 |
| picks | jsonb NOT NULL | `[{role: BEST\|WORST\|ONLY, runId, ordinal, localDate, kind, distanceMeters, verdict}]`. 0~2개 |
| included_run_ids | uuid[] NOT NULL | 집계에 넣은 run. 늦은 run 판정용(research R5) |
| ai_status | text NOT NULL | `PENDING`·`REQUESTING`·`GENERATED`·`FAILED`·`TIMED_OUT`·`REJECTED`·`NO_CONSENT`·`PAUSED`·`HIDDEN` |
| ai_sections | jsonb NULL | `{summary:[..], picks:{best:[..], worst:[..]}, trends:[..], plan:[..]}`. `GENERATED`일 때만 |
| aggregated_at | timestamptz NOT NULL | 집계 기준 시각 |
| first_generated_at | timestamptz NOT NULL | 처음 만든 시각. 알림 시각 기준 |
| regenerated_count | integer NOT NULL DEFAULT 0 | 0~1(설정 `max-regenerations`) |
| last_checked_on | date NULL | 늦은 run 확인을 마친 사용자 zone 날짜 |
| notify_state | text NOT NULL | `WAITING`·`SENT`·`SKIPPED_OFF`·`SKIPPED_LATE`·`SKIPPED_NO_DEVICE` |
| notified_at | timestamptz NULL | `SENT`일 때만 |
| read_at | timestamptz NULL | 처음 연 시각. 한 번 들어가면 바꾸지 않는다 |
| hidden_at | timestamptz NULL | `ai_status='HIDDEN'`과 함께 |
| revision | bigint NOT NULL | 갱신마다 +1 |
| change_seq | bigint NOT NULL | 계정별 증분 조회 순번. `UNIQUE(user_id, change_seq)` |
| updated_at | timestamptz NOT NULL | |

CHECK: `(ai_sections IS NULL) = (ai_status <> 'GENERATED')`, `(ai_status = 'HIDDEN') = (hidden_at IS NOT NULL)`, `(notify_state = 'SENT') = (notified_at IS NOT NULL)`, `regenerated_count BETWEEN 0 AND 1`.

인덱스: `(user_id, change_seq)`, 알림 대기 `(notify_state) WHERE notify_state='WAITING'`.

### WeeklySummary (jsonb)

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| runCount | int | 대상 run 수 |
| distanceMeters | number | `tracking.distanceMeters` 합 |
| movingMs | long | `tracking.movingMs` 합 |
| goal | object | `{status: ACHIEVED\|NOT_ACHIEVED\|NOT_APPLICABLE, completed: int?, target: int?}`. 가이드 행이 없거나 대상 run이 모두 측정이면 `NOT_APPLICABLE` |
| previous | object NULL | `{runCount, distanceMeters, movingMs}` 지지난주 값. 대상 run이 없으면 null |

차이는 앱이 `summary - previous`로 계산해 보이고, 서버 숫자 일치 검사도 같은 식으로 허용 숫자를 만든다.

상태 전이(AI 글)

```text
PENDING → REQUESTING → GENERATED → HIDDEN
                     → FAILED | TIMED_OUT | REJECTED | NO_CONSENT
PENDING → NO_CONSENT | PAUSED (생성 시점 판정)
다시 만들기: (모든 최종 상태, HIDDEN 제외) → PENDING (regenerated_count+1, summary·picks·included_run_ids 갱신)
```

감춘 리포트(`HIDDEN`)는 다시 만들지 않는다.

## 3. 주간 리포트 요청 — `weekly_report_requests`

운영 기록. 010 `feedback_requests`와 같은 구조다.

| 열 | 타입 | 규칙 |
| --- | --- | --- |
| id | uuid PK | |
| user_id, week_start | FK → weekly_reports ON DELETE CASCADE | |
| generation | int | 0=처음, 1=다시 만들기. `UNIQUE(user_id, week_start, generation)` |
| status | text | 2절 `ai_status`에서 `HIDDEN` 뺀 값 |
| consent_id, consent_text_version | uuid, text NULL | 판정에 쓴 현재 동의 |
| input_summary | jsonb NULL | `WeeklyReportInput`. 90일 뒤·철회 뒤 NULL |
| prompt_version, input_items_version, validator_version, coach_rules_version | text NOT NULL | 판정 기준 버전(FR-033) |
| attempts | int 0~3 | |
| created_at, first_sent_at, last_sent_at, completed_at | timestamptz | |
| deadline_at | timestamptz NOT NULL | `max(만든 날 사용자 zone 09:00, 요청을 만든 시각 + 30분)`(spec FR-026, research R10) |
| latency_ms, lease_until, next_attempt_at, failure_reason | | 010과 같음 |
| validation, raw_response | jsonb, text NULL | 정리 대상 |
| provider_name, provider_model | text | |
| purged_at, purge_reason | | `RETENTION`\|`CONSENT_WITHDRAWN` |

## 4. 주간 리포트 입력 — `WeeklyReportInput` (외부로 보내는 값)

허용 목록은 `server/src/main/resources/feedback/weekly-input-items-v1.json`. 날짜·요일·run id·좌표·이름·닉네임·연락처·계정 식별자 필드는 두지 않는다.

| 필드 | 내용 |
| --- | --- |
| summary | 2절 `WeeklySummary`에서 `goal`·`previous`까지(날짜 없음) |
| runs[] (최대 14) | `ordinal`, `runKind`, `stageNumber`, `axis`, `distanceMeters`, `movingMs`, `gapPaceSecPerKm`, `cadenceAvgSpm`, `inRangeTimeRatio`, `verdict`(PASSED\|FAILED\|NONE), `fatigueSignal`(유무·시작 offset 초), `checkIn`(통증 여부·부위·피로도), `perceivedExertion`, `heartRateDriftPercent`·`overloadMs`(워치 run만) |
| omittedRunCount | 줄에서 빠진 run 수 |
| picks[] | `role`, `ordinal`, `feedbackInput`(010 `FeedbackInput`) |
| hasWatchRuns | 워치를 찬 run 유무 |
| plan | `currentStage`, `isTopStage`, `weeklyFrequency`, `slotKinds[]`(기본 배치 순서), `lastRecommendationKind` |
| experience | 러닝 경험 |

## 5. 주간 리포트 알림 설정 — `user_profiles` 열 (001 공통 계약 1.5.0)

| 열 | 타입 | 규칙 |
| --- | --- | --- |
| weekly_report_notification_receive | boolean NOT NULL DEFAULT true | 001 Profile 1.5.0 선택 필드 `weeklyReportNotificationReceive`. 012 `notification_settings`와 따로 둔다 |

앱 Room `user_profiles`에도 같은 열을 더한다.

## 6. 운영 — `feedback_settings`·표본 변경

| 표 | 변경 |
| --- | --- |
| feedback_settings | `weekly_generation_enabled boolean NOT NULL DEFAULT true` |
| feedback_settings_history | `target text NOT NULL DEFAULT 'RUN_REPORT' CHECK (target IN ('RUN_REPORT','WEEKLY_REPORT'))` |
| feedback_review_items | `kind text NOT NULL DEFAULT 'RUN_REPORT'`, `sections jsonb NULL`(세 칸 러닝 리포트 표본의 칸 복사본), `weekly_sections jsonb NULL`(주간 표본의 AI 글 복사본). reason에 `NUMBER_MISMATCH` 추가 |
| weekly_report_review_links (새 표) | `review_item_id` FK review_items CASCADE, `request_id` FK weekly_report_requests CASCADE |

주간 요청 삭제 때 표본 항목을 지우는 trigger를 010 `feedback_requests_delete_review_items`와 같은 모양으로 둔다.

## 7. 앱 Room — `weekly_reports`

| 열 | 타입 | 설명 |
| --- | --- | --- |
| week_start | TEXT PK | ISO 날짜 |
| summary | TEXT(JSON) | 2절 WeeklySummary |
| picks | TEXT(JSON) | 카드 값 |
| ai_status | TEXT | |
| ai_sections | TEXT(JSON) NULL | |
| aggregated_at | INTEGER | |
| has_later_runs | INTEGER(bool) | 서버가 조회 시 계산 |
| read_at | INTEGER NULL | 로컬에서 먼저 채우고 outbox로 보낸다 |
| revision | INTEGER | `upsertIfNewer`로 뒤집힌 응답을 막는다(010 T062와 같음) |
| updated_at | INTEGER | |

Room version 20 → 21(AutoMigration). 계정별 DB라 탈퇴·초기화 때 함께 지워진다.

## 8. 추천 이유 — `feedback_results`·표본 변경 (US7, 2026-11-09)

migration은 dev 마지막 다음 번호(2026-11-09 기준 V48) 한 파일이다.

| 표 | 열 | 타입 | 규칙 |
| --- | --- | --- | --- |
| feedback_results | recommendation_reason | text NULL | 이유 한 문장. `status='GENERATED'`이고 이유 상태가 `GENERATED`일 때만 값 |
| feedback_results | recommendation_reason_status | text NULL | `GENERATED`\|`REJECTED`\|`HIDDEN`. `report-v2`로 만든 결과에서만 값. 추천이 없는 run(측정)은 null |
| feedback_results | recommendation_basis | jsonb NULL | 이유를 만들 때 본 추천 `{"kind": "MAINTENANCE"\|"CHALLENGE", "reasons": [코드...]}` |
| feedback_review_items | recommendation_reason, recommendation_basis | text NULL, jsonb NULL | 표본 복사본 |

CHECK: `recommendation_reason IS NULL OR (status = 'GENERATED' AND recommendation_reason_status = 'GENERATED')`. 결과 전체를 감추면(`HIDDEN`) 이유도 비운다. 이유 검사 상세(사유 코드·통과 단계)는 요청 행의 기존 검사 report map에 `recommendationReason` 키로 남긴다.

`FeedbackInput` 추가 필드(외부로 보내는 값): `recommendationReasons: List<String>`, `challengeThresholdPercent: Integer`. 추천이 없으면 빈 목록과 null이다. 목록은 `input-items-v2.json`에 "코칭 기준" 그룹으로 적는다.

앱 Room `feedback_results`: `recommendation_reason TEXT NULL`, `recommendation_basis_kind TEXT NULL`, `recommendation_basis_reasons TEXT NULL`(쉼표 목록). 2026-11-09 dev 버전 24 → 25 AutoMigration(번호는 구현 때 다시 확인). 도메인 `FeedbackView.Ready`에 `recommendationReason: RecommendationReasonText?`를 더한다.
