# Quickstart: AI 러닝 리포트 검증

010 [quickstart](../010-ai-feedback/quickstart.md)의 환경(로컬 PostgreSQL compose, `--spring.profiles.active=local`, 에뮬레이터 `serverDebug`, `SampleRunGenerator`)을 그대로 쓴다. 자동 테스트는 모두 fake provider로 돈다. 실제 GMS 호출은 Q1·Q2와 W14에서만 한다. Q1은 `report-v1` 전환 전 로컬 서버에서(T030), dev 배포 뒤 dev 서버에서 한 번 더(T097) 하고, Q2·W14는 dev 서버에서 한다. 계약은 [contracts/](contracts/), 저장 구조는 [data-model.md](data-model.md)를 본다.

## 준비

```bash
# 서버: PostgreSQL + fake provider
cd server
docker compose -f compose.yaml up -d
./gradlew bootRun --args='--spring.profiles.active=local,fake-feedback --learnrun.feedback.fake.script=src/test/resources/feedback/fake-script-018.yaml'

# 자동 검증
./gradlew test --tests 'com.learnrun.feedback.*'

# 앱
cd ../android
./gradlew :feature:feedback:testDebugUnitTest :feature:report:testDebugUnitTest :feature:records:testDebugUnitTest :core:data:testFakeDebugUnitTest :core:data:testServerDebugUnitTest :app:testServerDebugUnitTest
./gradlew :app:installServerDebug -Plearnrun.apiBaseUrl=http://10.0.2.2:8080/api/v1/
```

주간 리포트를 바로 돌리려면 서버 시계를 고정하는 local·test 프로필 전용 설정 `learnrun.feedback.weekly.clock-override=2026-11-09T03:05:00+09:00`과 `learnrun.feedback.weekly.tick=10s`를 쓴다(운영 프로필에서는 무시한다).

## GMS 실측 (Q1 로컬·dev, Q2 dev)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| Q1 | 로컬 서버(T030, `report-v1` 전환 조건)와 dev 배포 뒤 dev 서버(T097)에서 각각 `LEARNRUN_FEEDBACK_PROVIDER=gms`, 모델 `gpt-6-luna`, `prompt-version=report-v1`로 서로 다른 샘플 run 20개(기록 유지·도전·실패·피로 각 5개)를 sync | `feedback_requests.latency_ms` p50·p90을 남긴다. p90 ≤ 10초면 통과. 넘으면 research R14 순서(칸당 60자 → 지시 축약 → `reasoning-effort=low`)로 줄이고 다시 잰다. 세 칸 검사 통과율도 같이 기록한다 |
| Q2 | 같은 dev 서버에서 W1 샘플 계정 5개로 주간 리포트를 한 번씩 생성 | 시도별 latency, `max_output_tokens` 부족으로 잘린 응답 0건, 검사 통과율 기록. 60초 timeout 안 |

## 러닝 리포트 (US1)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| R1 | 동의 계정, `CHALLENGE_PASS`, fake `SECTIONS` 정상 응답 | `feedback_results.format_version=SECTIONS_V1`, `sections` 세 칸. 결과 화면 AI 카드에 "잘한 점 → 아쉬운 점 → 다음엔" 순서로 칸 이름과 한 문장씩, 아래 항목 위치 그대로 |
| R2 | 고칠 점 VARIATION·추천 MAINTENANCE에 `next`="다음엔 기록 도전해 봐요" | `REJECTED`·`ACTION_MISMATCH`, 결과 화면 AI 자리 접힘, 009 고칠 점만 보임 |
| R3 | 고칠 점 NONE, `shortfall`="이번엔 크게 아쉬운 점이 없었어요" | `GENERATED` |
| R4 | `shortfall`="" | `REJECTED`·`EMPTY_SECTION` |
| R5 | 실패 run에 `good`="오늘 목표를 통과했어요" | `REJECTED`·`FACT_MISMATCH` |
| R6 | 한 칸 91자 / 한 칸 두 문장 / 키 두 개 | 각각 `TOO_LONG`·`MULTI_SENTENCE`·`FORMAT`, 세 칸 모두 버려짐 |
| R7 | fake `SLOW(16000)` | 결과 화면 15초에 오류 문구 없이 접힘, 011 상세에만 세 칸 |
| R8 | 018 배포 전 V41 DB에 010 문장형 결과가 있는 run | migration 뒤 `SENTENCES_V1`, 011 상세에 칸 이름 없이 문장 그대로, 재생성 요청 0건 |
| R9 | 배포 직전 `PENDING`으로 남은 요청을 배포 뒤 처리 | `prompt_version=report-v1`, 세 칸 |

## 주간 리포트 (US2·US3)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| W1 | 주간 빈도 3, 지난주 3회(12.4km, 1시간 18분), 지지난주 2회, 월요일 03:05 KST | `weekly_reports` 1행, `summary.runCount=3`, 목표 `ACHIEVED 3/3`, `previous.runCount=2`. 011 목록·상세에 "3회 · 12.4km · 1시간 18분", "주간 목표 3/3 달성", "지지난주보다 1회 더" |
| W2 | W1에서 fake 응답 summary에 "13km" | `ai_status=REJECTED`·`NUMBER_MISMATCH`, 상세에 수치 요약·짚어보기 카드만, 오류 문구 없음 |
| W3 | 기록 유지 통과(비율 0.92)·기록 유지 실패(0.60)·기록 도전 통과(0.85) | 가장 좋았던=첫 run, 아쉬웠던=실패 run. 카드 누르면 그 run의 011 상세 |
| W4 | 판정 run 1개 | "지난주 러닝" 카드 하나, 응답에 `worst`가 있으면 `SECTION_MISMATCH` |
| W5 | 워치 run 없음, 응답 trends에 "심박" | `HEART_RATE_WITHOUT_WATCH` |
| W6 | 스테이지 7, 빈도 3, 배치 MAINTENANCE/MAINTENANCE/CHALLENGE, plan에 "이번 주 4번" / "첫 러닝부터 기록 도전" | 각각 `PLAN_MISMATCH` |
| W7 | 지난주 무효 측정만 | 리포트 없음, 목록에 그 주 없음 |
| W8 | 유효 첫 측정만 있는 주 | 리포트 있음, 짚어보기 없음, 목표 "해당 없음" |
| W9 | 지지난주 run 없음, 응답에 "지난주보다" | `COMPARISON_WITHOUT_BASE`, 화면 "비교할 지난 기록이 없어요" |
| W10 | fake `ERROR` 계속 | 3회 시도 후 `FAILED`, 마지막 시도가 09:00 전. 수치 요약·카드는 보임. 화요일 10:00에 처음 만든 리포트는 마감이 10:30 |
| W11 | 리포트 뒤 수요일에 지난주 일요일 run 추가 → 목요일 03:05 | `regenerated_count=1`, 수치가 011 같은 주 집계와 같음, 알림 추가 발송 0 |
| W12 | W11 뒤 금요일에 또 run 추가 / 주 끝 8일 뒤 run 추가 | 다시 만들지 않음, 상세에 집계 기준 시각과 "이후 들어온 러닝은 이 리포트에 없어요" |
| W13 | 같은 사용자·주에 scheduler 두 번 동시 실행, 서버 재시작 | 리포트 1행, 요청 1행 |
| W14 | dev 서버 GMS로 W1 계정 리포트 | `GENERATED`, 입력 요약에 날짜·요일·UUID·좌표·이메일 패턴 0건 |
| W15 | 14개 넘는 run(16개) | 수치 요약은 16개 기준, 입력 `runs` 14줄·`omittedRunCount=2` |

## 알림 (US4)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| N1 | 토글 켜짐, 권한 있음, 03:05 생성 | 09:00 KST에 "지난주 리포트가 나왔어요" 한 번, payload에 건강 정보·숫자 없음. 누르면 그 주 상세, 목록 "새 리포트" 사라짐 |
| N2 | 012 러닝 알림 꺼짐·주간 켜짐 / 주간 꺼짐 | 앞은 알림 옴, 뒤는 `SKIPPED_OFF`·"새 리포트"만. 012 설정 값 그대로 |
| N3 | OS 알림 권한 없음 | 서버는 보내도 앱 handler가 버림(표시 0), 설정 행에 권한 안내 |
| N4 | AI 실패 리포트 | 알림 똑같이 옴 |
| N5 | 리포트 없던 주에 늦은 run이 화요일 21:55에 반영돼 22:00대 tick에 처음 생성 | `SKIPPED_LATE`, "새 리포트"만 |
| N6 | 다른 기기에서 토글 변경 | 프로필 동기화 뒤 같은 값 |

## 동의 (US5)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| C1 | 수요일 철회 후 월요일까지 철회 | 리포트 행 없음, fake 호출 0, 목록 위 "설정에서 AI 피드백을 켤 수 있어요"와 링크, 이전 리포트 보임 |
| C2 | 화요일 철회·목요일 재동의, 수요일 run 있음 | 수치·카드만, `ai_status=NO_CONSENT`, fake 호출 0 |
| C3 | 문구 버전 변경 후 재동의 전 | C1과 같음 |
| C4 | 리포트 받은 사용자 철회 → 매시 job | 요청 `input_summary`·`raw_response`·`validation`·표본 링크 NULL, `purge_reason=CONSENT_WITHDRAWN`, 리포트 내용 유지 |
| C5 | 기록 초기화 | `weekly_reports`·요청·표본 0행, `weekly_report_notification_receive=true` |
| C6 | 생성 중 호출 직전 철회 | 외부 호출 0, `NO_CONSENT` |

## 운영 (US6)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| O1 | 러닝 리포트 10건·주간 10건 뒤 `POST /admin/feedback/samples {kind: WEEKLY_REPORT}` | 항목에 AI 글·입력 요약·수치 요약·latency·상태·버전, userId·runId·weekStart·날짜 없음 |
| O2 | 주간 항목 `UNSUITABLE`+hide | 그 리포트 `ai_status=HIDDEN`, 앱 상세에서 AI 글만 사라짐 |
| O3 | `weeklyGenerationEnabled=false` 뒤 월요일 | 수치·카드는 생성, `ai_status=PAUSED`, 러닝 리포트는 정상. 다시 켜도 그 주 소급 0 |
| O4 | 91일 지난 주간 요청 | 입력 요약 등 정리, `purge_reason=RETENTION`, 리포트 내용 유지 |

## 추천 이유 (US7)

| # | 시나리오 | 기대 |
| --- | --- | --- |
| Q3 | 로컬 서버에서 실제 GMS로 같은 샘플 run 20개(기록 도전 추천 10·기록 유지 10)를 `report-v1`, `report-v2`로 각각 sync | p90 차이 ≤ 2초, `report-v2` 세 칸 통과율 ≥ `report-v1`, 이유 통과율 기록. 통과하면 기본값을 `report-v2`로(SC-012) |
| R1 | fake provider로 기록 도전 추천 run에 "목표 페이스를 97% 지켰고 피로 신호가 없었어요" | 결과 화면 추천 문구 아래 이유 한 줄. `recommendation_reason_status=GENERATED` |
| R2 | 체감 강도 5로 기록 유지가 된 run에 "다음엔 도전해 봐요" 이유 | 이유만 `REJECTED`(`REASON_ACTION_MISMATCH`), 세 칸은 보임 |
| R3 | 사유에 FATIGUE_SIGNAL이 없는 기록 유지 run에 "피로 신호가 있었어요" | `REASON_BASIS_MISMATCH`, 추천 문구만 |
| R4 | 결과 화면에서 이유가 붙은 뒤 체감 강도를 바꿔 추천 종류가 바뀜 | 이유가 사라지고 다시 요청하지 않음 |
| R5 | 세 칸 탈락 응답(칸 누락)에 정상 이유 | 이유도 안 보임 |
| R6 | 측정 run | `recommendationReason` 요청·저장 없음 |
| R7 | 결과 화면 15초 뒤 도착 | 결과 화면·011 상세 모두 이유 없음 |
| R8 | 표본 `target=RECOMMENDATION_REASON` UNSUITABLE+hide | 이유만 `HIDDEN`, 세 칸 유지 |

결과는 `specs/018-ai-report/verification.md`에 시나리오별로 남긴다.
