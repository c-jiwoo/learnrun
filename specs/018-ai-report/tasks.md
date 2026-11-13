> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

Epic: S15P31E104-446

# Tasks: AI 러닝 리포트 — 러닝 리포트와 주간 리포트

**Input**: `specs/018-ai-report/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 010 전 phase 완료(피드백 요청·결과 표, worker, 검사기, `ConsentGate`, GMS adapter, 운영자 API), 공용 FCM 발송(`FcmSender`·`push_devices`), 001 프로필 patch·outbox·기록 초기화, 011 기록 상세·요약.

**Tests**: 010과 같이 계약 테스트(입력 허용 목록·금지 패턴 0건), 검사기 표본 테스트, embedded PostgreSQL 통합 테스트(fake provider), 시계 고정 scheduler·notifier 테스트, 앱 JVM·Robolectric Compose 테스트를 넣는다. 테스트 task는 같은 phase 구현 task보다 앞에 둔다.

**Provider 원칙**: 모든 자동 테스트는 `FakeFeedbackProvider`로 돈다. 실제 GMS 호출은 quickstart Q1·Q2·W14 실측 task에서만 한다. 운영 설정의 `prompt-version=report-v1` 전환은 Q1 실측(T030)이 통과한 뒤 한다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US6)
- 경로는 레포 루트 기준 전체 경로로 적는다. 괄호 안 두 번째 파일부터 디렉터리가 같으면 파일 이름만 적는다

---

## Phase 1: Setup (S15P31E104-447)

**Purpose**: 주간 리포트 package 뼈대와 설정 값만 만든다.

- [x] T001 서버 `feedback.weekly` package 하위 구조(schedule·summary·input·validation·application·notify·retention·api)와 `package-info.java` 생성 (server/src/main/java/com/learnrun/feedback/weekly/)
- [x] T002 [P] `WeeklyReportProperties`(`learnrun.feedback.weekly.*`: generate-at 03:00, deadline-at 09:00, notify-at 09:00, notify-until 21:00, late-window 7d, max-regenerations 1, max-attempts 3, attempt-window 30m, gms-timeout 60s, max-run-lines 14, max-sentence-length 90, max-total-length 700, tick 10m, notify-tick 5m, worker lease 120s, clock-override는 local·test 프로필에서만)와 `learnrun.feedback.report.max-section-length=90` 추가, 범위 밖 값은 바인딩 실패 (server/src/main/java/com/learnrun/feedback/weekly/WeeklyReportProperties.java, server/src/main/resources/application.yml)
- [x] T003 [P] Android `core/domain`에 `weeklyreport` 패키지와 `core/data`에 `weeklyreport` 패키지 뼈대, Hilt 모듈 자리 생성 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/weeklyreport/, android/core/data/src/main/kotlin/com/learnrun/core/data/weeklyreport/)

---

## Phase 2: Foundational (S15P31E104-448)

**Purpose**: 출력 형식 버전, provider 확장, 018 전체 migration, 앱 Room·DTO 기반. 이 phase는 동작을 바꾸지 않는다(활성 템플릿은 아직 `feedback-v1`).

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 V42 migration 작성: `feedback_results.format_version`(기본 `SENTENCES_V1`)·`sections`와 CHECK, `weekly_reports`·`weekly_report_requests`·`weekly_report_review_links`와 표본 삭제 trigger, `feedback_settings.weekly_generation_enabled`·이력 `target`, `feedback_review_items.kind`·`sections`·`weekly_sections`·reason `NUMBER_MISMATCH`, `user_profiles.weekly_report_notification_receive DEFAULT true`. 번호는 작성 시점 dev 마지막 다음으로 다시 확인한다 (server/src/main/resources/db/migration/V42__ai_report.sql)
- [x] T005 [P] V42 migration 테스트(embedded PostgreSQL): 기존 010 결과 행이 `SENTENCES_V1`로 채워짐, `SECTIONS_V1`에 문장이 있으면 CHECK 실패, `weekly_reports` (user, week) 중복 실패, `ai_sections`와 상태 CHECK, 요청 삭제 시 주간 표본 항목 삭제, users 삭제 cascade. 마지막 번호를 숫자로 검사하는 기존 migration 테스트가 있으면 함께 고친다 (server/src/test/java/com/learnrun/feedback/weekly/AiReportMigrationTest.java)
- [x] T006 [P] port 변경: `ResponseFormat`에 `JSON_SECTIONS`·`JSON_WEEKLY`, `RenderedPrompt.maxOutputTokens`, `ProviderOutput`을 sealed interface(`Sentences`·`Sections`·`Weekly`)로 바꾸고 010 호출부(`FeedbackOutputValidator`·`FeedbackWorker`·`PromptTemplateRegistry`·테스트)를 함께 고친다. `feedback-v1`은 `JSON_SENTENCES`·1000 (server/src/main/java/com/learnrun/feedback/port/)
- [x] T007 provider 계약 테스트를 세 형식으로 매개변수화: 형식별 파싱 실패 시 `parsed=null`, `Sections.keys`가 실제 키 집합, 주간 `picks` 없음/`worst` 없음 구분, `max_output_tokens`가 prompt 값 (server/src/test/java/com/learnrun/feedback/port/FeedbackProviderContractTest.java, server/src/test/java/com/learnrun/feedback/adapter/ProviderOutputParserTest.java)
- [x] T008 `ProviderOutputParser`를 `responseFormat`별로 나눠 구현. T007 통과 (server/src/main/java/com/learnrun/feedback/adapter/ProviderOutputParser.java)
- [x] T009 [P] `GmsFeedbackProvider`가 `max_output_tokens`를 `RenderedPrompt`에서 읽고, 선택 설정 `learnrun.feedback.gms.reasoning-effort`가 있으면 `reasoning.effort`를 넣도록 변경. MockWebServer 테스트에 두 값 확인 추가 (server/src/main/java/com/learnrun/feedback/adapter/gms/GmsFeedbackProvider.java, server/src/main/java/com/learnrun/feedback/FeedbackProperties.java, server/src/test/java/com/learnrun/feedback/adapter/gms/)
- [x] T010 [P] `FakeFeedbackProvider`·`FakeScript`에 `SECTIONS`(세 칸·nextAction 지정)·`WEEKLY`(섹션별 문장 지정) 응답 종류와 quickstart 시나리오용 `fake-script-018.yaml` 추가 (server/src/main/java/com/learnrun/feedback/adapter/fake/, server/src/test/resources/feedback/fake-script-018.yaml)
- [x] T011 `FeedbackResultEntity`에 `formatVersion`(enum `FeedbackFormatVersion`)·`sections`(record `ReportSections`) 매핑, `FeedbackResultWriter`가 감춤 때 `sections`도 비우게 변경 (server/src/main/java/com/learnrun/feedback/application/FeedbackResultEntity.java, FeedbackResultWriter.java)
- [x] T012 [P] API `FeedbackView`에 `formatVersion`·`sections` 추가(contracts/openapi.yaml `FeedbackView`). `GENERATED`가 아니면 `sections=null`. 010 API 통합 테스트 기대값 갱신 (server/src/main/java/com/learnrun/feedback/api/FeedbackView.java)
- [x] T013 [P] 앱 도메인: `ReportSections`, `FeedbackView.Ready.sections`, `AiFeedbackSlot.sections`(기본 null) 추가 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/FeedbackRepository.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/slot/ResultSlots.kt)
- [x] T014 Room 20→21 AutoMigration: `feedback_results.format_version`·`sections`, `weekly_reports` 표(`WeeklyReportEntity`), `user_profiles.weekly_report_notification_receive`. `LearnRunDatabase` KDoc 변경 이력에 21 줄 추가, schema 21.json 생성, version 20을 숫자로 검사하는 테스트(RecordsMigrationTest·WeightPaceNoticeMigrationTest·RunSessionsSchemaTest·StageGuideOutboxMigrationTest·PreRunChallengeTargetMigrationTest·ProfileBodyFieldsMigrationTest·StageMigrationsTest)를 21로 고치고 StageMigrationsTest에 20→21 케이스 추가 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/weeklyreport/WeeklyReportEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/AccountEntities.kt)
- [x] T015 [P] `FeedbackViewDto`에 `formatVersion`·`sections` 추가하고 `FeedbackMappers`가 Room·도메인으로 옮김. 필드가 없는 구 서버 응답은 `SENTENCES_V1`로 본다. MockWebServer `FeedbackApiTest`에 두 형식 응답 추가 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackApi.kt, FeedbackMappers.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/FeedbackApiTest.kt)

**Checkpoint**: 형식 버전을 저장·전달할 수 있고, 활성 템플릿은 그대로라 사용자 화면은 바뀌지 않는다.

---

## Phase 3: User Story 1 - 러닝이 끝나면 세 칸 리포트를 받는다 (Priority: P1) 🎯 MVP (S15P31E104-449)

**Goal**: 활성 템플릿을 `report-v1`로 바꾸면 새 결과는 세 칸으로 만들어지고 검사를 통과한 것만 009 결과 화면과 011 상세에 칸 이름과 함께 보인다. 기존 문장형 결과는 그대로 보인다.

**Independent Test**: fake `SECTIONS` 응답으로 R1~R10(quickstart)을 돌려 세 칸 표시·검사 탈락·고정 높이·문장형 유지가 기대대로면 통과.

### Tests for User Story 1 ⚠️

- [x] T016 [P] [US1] 세 칸 검사 표본 테스트: 키 둘·다른 키 `FORMAT`, 빈 칸 `EMPTY_SECTION`, 한 칸 두 문장 `MULTI_SENTENCE`(소수점 `12.4km`는 한 문장), 91자 `TOO_LONG`(90자 통과), 고칠 점 VARIATION·추천 MAINTENANCE에 `next` 기록 도전 `ACTION_MISMATCH`, 고칠 점 NONE에 중립 `shortfall` 통과, 고칠 점 VARIATION에 "고르게 유지" `SHORTFALL_MISMATCH`, 실패 run에 "통과했어요" `FACT_MISMATCH`, 체크인 없는데 "체크인을 마쳤어요" `FACT_MISMATCH`, 7km 숫자 `NUMBER_MISMATCH`, 한 칸만 걸려도 전체 탈락 (server/src/test/java/com/learnrun/feedback/validation/ReportOutputValidatorTest.java)
- [x] T017 [P] [US1] 형식 선택 통합 테스트(embedded PostgreSQL): 활성 `report-v1`이면 `SECTIONS_V1`·`sections` 저장·`sentences=[]`, `feedback-v1`로 만든 기존 결과는 그대로 `SENTENCES_V1`, `feedback-v1` 시절 `PENDING` 요청을 `report-v1` 활성 상태에서 처리하면 `prompt_version=report-v1`·세 칸, 재조회·보강 요청으로 다시 만들지 않음, 감춤 시 `sections` 비움 (server/src/test/java/com/learnrun/feedback/application/ReportFormatIntegrationTest.java)
- [x] T018 [P] [US1] `FeedbackAiSource` 테스트: `sections`가 있으면 `READY` 슬롯에 `sections` 전달, 문장형이면 `sentences` 전달, 15초 경과·실패·탈락·중지·감춤 접힘은 010과 같음 (android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/FeedbackAiSourceTest.kt)
- [x] T019 [P] [US1] 결과 화면 AI 카드 Compose 테스트: 세 칸이 "잘한 점 → 아쉬운 점 → 다음엔" 순서와 칸 이름으로 보임, 칸당 90자 세 칸이 좁은 화면·큰 글꼴에서 고정 높이 안에 들어감, WAITING→READY 전환 때 아래 항목 y 좌표 유지, 문장형 슬롯도 같은 높이 (android/feature/report/src/test/kotlin/com/learnrun/feature/report/sections/ResultSectionsTest.kt)
- [x] T020 [P] [US1] 011 상세 Compose 테스트: 세 칸 결과는 칸 이름과 함께, 문장형 결과는 칸 이름 없이 문장만, `Empty(HIDDEN)`은 카드 없음, 상세 진입으로 `request` 미호출 (android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt)

### Implementation for User Story 1

- [x] T021 [P] [US1] 프롬프트 `report-v1` 작성(contracts/feedback-provider.md 지시 1~7, 세 칸 JSON 응답 요구) (server/src/main/resources/feedback/prompts/report-v1/system.txt, user.txt)
- [x] T022 [P] [US1] `report-lexicon-v1.json` 작성: 고칠 점 종류별 "아쉬운 점" 반대 표현, 중립 문장 패턴, "잘한 점" 주장 표현과 필요한 입력 조건(통과·완주·체크인·범위 안 비율) (server/src/main/resources/feedback/report-lexicon-v1.json)
- [x] T023 [US1] `PromptTemplateRegistry`가 템플릿 버전마다 `ResponseFormat`·`maxOutputTokens`를 정하도록 변경(`feedback-v1` 문장형, `report-v1` 세 칸·1000) (server/src/main/java/com/learnrun/feedback/prompt/PromptTemplateRegistry.java)
- [x] T024 [US1] `LengthCheck` 상한을 생성자 인자로 바꾸고 `SectionShapeCheck`·`ShortfallCheck`·`GoodFactCheck`와 형식 분기 `ReportOutputValidator`(research R2 순서, `ActionCheck`는 `next` 칸만) 구현, `ValidatorVersion`을 `validator-v2`로. T016 통과 (server/src/main/java/com/learnrun/feedback/validation/)
- [x] T025 [US1] `FeedbackWorker`가 렌더링한 형식에 맞는 검사를 고르고 통과 시 `FeedbackResultWriter`로 `SECTIONS_V1`·`sections` 저장. 실제 쓴 템플릿·검사 버전을 요청 행에 남김. T017 통과 (server/src/main/java/com/learnrun/feedback/application/FeedbackWorker.java, FeedbackResultWriter.java)
- [x] T026 [US1] `FakeFeedbackApi`에 세 칸 정상·문장형(구 결과) 시나리오 추가, debug 메뉴 선택지 연결 (android/core/data/src/fake/kotlin/com/learnrun/core/data/feedback/FakeFeedbackApi.kt)
- [x] T027 [US1] `FeedbackAiSource`가 `Ready.sections`를 `AiFeedbackSlot.sections`로 넘기도록 변경. T018 통과 (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/FeedbackAiSource.kt)
- [x] T028 [US1] 009 `AiFeedbackSlotSection`·`FixedAiFeedbackContent`를 칸 이름 3개 + 칸당 90자 3개 + 반응 버튼 기준 고정 높이로 바꾸고 칸형·문장형을 그림. 칸 이름은 문자열 리소스, 색·글자·간격은 `LearnRunTheme` 토큰만. T019 통과 (android/feature/report/src/main/kotlin/com/learnrun/feature/report/sections/ResultSections.kt)
- [x] T029 [P] [US1] 011 `FeedbackContent`와 010 `AiFeedbackDetailSection`이 세 칸을 칸 이름과 함께, 문장형은 그대로 그리도록 변경. T020 통과 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/AiFeedbackDetailSection.kt)
- [x] T030 [US1] 로컬 서버에 실제 GMS(`provider=gms`, 모델 `gpt-6-luna`, `prompt-version=report-v1`)를 연결해 quickstart Q1 20회 실측: `latency_ms` p50·p90과 검사 통과율을 결과 기록 파일에 남긴다. p90 > 10초면 research R14 순서로 줄이고 다시 잰다 (specs/018-ai-report/verification.md)
- [x] T031 [US1] T030 통과 뒤 `learnrun.feedback.prompt-version` 기본값을 `report-v1`로 바꾸고 `infra/dev-server/server.env.example` 주석에 전환 사실과 되돌리는 방법(`LEARNRUN_FEEDBACK_PROMPT_VERSION=feedback-v1`)을 적는다 (server/src/main/resources/application.yml, infra/dev-server/server.env.example)
- [x] T122 [US1] 목표를 못 채운 실패 러닝이면 "아쉬운 점"에 중립 문장을 받지 않는다. 고칠 점이 NONE이어도 `SHORTFALL_MISMATCH`로 버리고 `validator-v5`로 올린다 (T016·T024 변경) (server/src/main/java/com/learnrun/feedback/validation/ShortfallCheck.java) (S15P31E104-507)
- [x] T123 [US1] 프롬프트 `report-v4`: `report-v3`에서 지시 4만 바꿔, 통과하지 못했고 고칠 점이 NONE이면 목표를 못 채운 사실을 오늘 값과 목표 값으로 쓰게 한다. `PromptTemplateRegistry`에 등록(추천·수준 안내 이유 포함, 1600) (T021 변경) (server/src/main/resources/feedback/prompts/report-v4/, server/src/main/java/com/learnrun/feedback/prompt/PromptTemplateRegistry.java) (S15P31E104-507)
- [x] T124 [US1] 실제 GMS로 `report-v3`·`report-v4` 같은 샘플 실측(실패+NONE run 포함), 세 칸 통과율·p90을 기록하고 기준(SC-012) 통과 시 기본값을 `report-v4`로 바꾼다 (T031 변경) (specs/018-ai-report/verification.md, server/src/main/resources/application.yml, infra/dev-server/server.env.example) (S15P31E104-507)

- [x] T116 [US1] 결과 화면 AI 카드는 기다리는 동안만 최대 높이로 자리를 잡고, 도착하면 내용 높이로 줄여 빈 공간을 없앤다(010 FR-016·018 R3 개정) (T019·T028 변경) (android/feature/report/src/, specs/010-ai-feedback/spec.md, specs/018-ai-report/) (S15P31E104-498)
- [x] T139 [US1] designsystem에 AI 세 칸 패널 `LearnRunAiReportPanel` 추가: 옅은 보라 패널, 흰 칸 세 개, 칸 이름 알약(초록·노랑·파랑, 배치 요약은 회색), 상태별 `@Preview`, `DESIGN.md` 등록 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunAiReportPanel.kt, DESIGN.md) (S15P31E104-540)
- [x] T140 [US1] 결과 화면 "코치 한마디"를 `LearnRunAiReportPanel`로 바꾸고 고정 높이 기준도 같은 패널로 잰다. 좁은 화면·큰 글꼴 테스트 통과 (T028·T116 변경) (android/feature/report/src/main/kotlin/com/learnrun/feature/report/sections/ResultSections.kt) (S15P31E104-540)
- [x] T141 [US1] 011 기록 상세 `FeedbackContent`도 같은 패널로 그리고, 배치 요약 칸 이름에는 회색 알약을 쓴다. `docs/design/screens.md`에 기록 (T029·T132 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, docs/design/screens.md) (S15P31E104-540)

**Checkpoint**: 새 러닝은 세 칸, 이전 러닝은 문장형으로 보인다. US1만으로 배포할 수 있다.

---

## Phase 4: User Story 2 - 월요일에 지난주 주간 리포트를 본다 (Priority: P1) (S15P31E104-450)

**Goal**: 월요일 03:00(사용자 시간대)부터 지난주 리포트를 사용자·주당 하나 만들고, 서버 계산 수치 요약·짚어보기 카드와 검사를 통과한 AI 글을 011 주간 리포트 목록·상세에 보여 준다.

**Independent Test**: W1~W9, W15를 fake provider로 돌려 수치가 011 같은 주 집계와 같고, 카드가 FR-017 규칙의 run을 가리키며, 검사 탈락 때 AI 글만 숨겨지면 통과.

### Tests for User Story 2 ⚠️

- [x] T032 [P] [US2] `WeeklySummaryCalculator` 테스트: 대상 run(무효 측정 제외, 결과 미측정 측정 제외, 짧은 보관 run 포함)의 횟수·`tracking.distanceMeters` 합·`movingMs` 합, `weekly_run_guides` 완료 수·빈도로 목표 달성, 가이드 행 없거나 대상 run이 모두 측정이면 `NOT_APPLICABLE`, 지지난주 없음 `previous=null`, 주 중간 빈도 변경 시 그 주 월요일 빈도 (server/src/test/java/com/learnrun/feedback/weekly/summary/WeeklySummaryCalculatorTest.java)
- [x] T033 [P] [US2] `ReviewPicker` 테스트: spec FR-017 규칙 전부(통과 중 최고, 동점 이동 시간→늦게 시작, 통과 없음, 실패 중 최저, 실패 없으면 피로 신호 중 최저, 그다음 최저, 판정 없는 run 제외, 후보 1개 `ONLY`, 0개 빈 목록) (server/src/test/java/com/learnrun/feedback/weekly/summary/ReviewPickerTest.java)
- [x] T034 [P] [US2] 주간 입력 계약 테스트: 직렬화 key 집합이 `weekly-input-items-v1.json`과 같음, 날짜·요일 단어·UUID·ISO 날짜·좌표·이메일·전화번호 패턴이 입력과 fake가 받은 prompt에 0건, run 16개면 줄 14개·`omittedRunCount=2`이고 짚어보기 run이 줄에 반드시 포함, 워치 없는 run은 심박 null (server/src/test/java/com/learnrun/feedback/weekly/input/WeeklyReportInputContractTest.java)
- [x] T035 [P] [US2] 주간 검사 표본 테스트: 섹션 구성(`worst` 있어야 하는데 없음·없어야 하는데 있음·picks 없어야 하는데 있음) `SECTION_MISMATCH`, 문장 수 범위 밖 `FORMAT`, 91자·701자, "13km" `NUMBER_MISMATCH`와 "12.4km"·"1시간 18분"·"1회 더" 통과, `previous=null`에 "지난주보다" `COMPARISON_WITHOUT_BASE`, 워치 없는데 "심박" `HEART_RATE_WITHOUT_WATCH`, 빈도 3에 "4번" / 배치에 없는 "기록 도전" / 추천 MAINTENANCE에 "첫 러닝부터 기록 도전" `PLAN_MISMATCH`, "무릎 염증" 코치 규칙 탈락 (server/src/test/java/com/learnrun/feedback/weekly/validation/WeeklyOutputValidatorTest.java)
- [x] T036 [P] [US2] 생성 흐름 통합 테스트(embedded PostgreSQL, 시계 고정): Asia/Seoul 사용자 월요일 02:55 tick은 생성 0, 03:05 tick은 리포트 1행·요청 1행, America/New_York 사용자는 그 zone 03:00 전까지 0, 대상 run 0이면 행 없음, fake `WEEKLY` 정상이면 `GENERATED`·`ai_sections`, 탈락이면 `REJECTED`·수치와 카드 유지, 요청 행에 `prompt_version=weekly-v1`·입력 항목·검사·코치 규칙 버전과 `latency_ms` 기록(FR-033) (server/src/test/java/com/learnrun/feedback/weekly/application/WeeklyReportFlowIntegrationTest.java)
- [x] T037 [P] [US2] `UserZoneResolver` 테스트: 가장 최근 run의 `zone_id`, 최근 run이 다른 zone이면 그 zone, run 없으면 대상 아님 (server/src/test/java/com/learnrun/feedback/weekly/schedule/UserZoneResolverTest.java)
- [x] T038 [P] [US2] 앱 `DefaultWeeklyReportRepository` 테스트: `syncChanges` cursor 저장과 revision 비교 upsert, `observeList` 최신 주부터·`isNew=readAt==null`, `markRead` 첫 값 유지·outbox 1건, `refresh` 404면 아무 것도 저장 안 함 (android/core/data/src/test/kotlin/com/learnrun/core/data/weeklyreport/DefaultWeeklyReportRepositoryTest.kt)
- [x] T039 [P] [US2] 주간 리포트 화면 Compose 테스트: 목록에 주 기간·횟수·총 거리와 "새 리포트", 상세 순서(한 주 요약 → 짚어보기 → 추세와 몸 상태 → 다음 주 계획), 내용 없는 영역 생략, AI `Hidden`이면 수치·카드만 보이고 오류 문구 없음, "지지난주보다 1회 더"·"비교할 지난 기록이 없어요"·"주간 목표 3/3 달성"·"해당 없음" 표기, 카드 누르면 `onOpenRun(runId)` (android/feature/records/src/test/kotlin/com/learnrun/feature/records/weekly/WeeklyReportScreensTest.kt)

### Implementation for User Story 2

- [x] T040 [P] [US2] `weekly_reports`·`weekly_report_requests` JPA 엔티티·repository와 상태 enum(`WeeklyAiStatus`·`WeeklyNotifyState`) 작성 (server/src/main/java/com/learnrun/feedback/weekly/application/)
- [x] T041 [P] [US2] `UserZoneResolver`·`WeeklyTargetQuery`(지난 14일 소속 주에 run이 있는 사용자 후보, 대상 run 조회: `report IS NOT NULL`, 측정은 유효 `measurement_results`만) 구현. T037 통과 (server/src/main/java/com/learnrun/feedback/weekly/schedule/)
- [x] T042 [US2] `WeeklySummaryCalculator`·`ReviewPicker` 구현. T032·T033 통과 (server/src/main/java/com/learnrun/feedback/weekly/summary/)
- [x] T043 [P] [US2] `weekly-input-items-v1.json`(항목·`consentBasis`·대응 `AI_FEEDBACK` 문구 버전 1.1.0)과 `WeeklyReportInput` record를 허용 필드만으로 작성 (server/src/main/resources/feedback/weekly-input-items-v1.json, server/src/main/java/com/learnrun/feedback/weekly/input/WeeklyReportInput.java)
- [x] T044 [US2] `WeeklyReportInputAssembler` 구현: run 순번은 그 주 시작 시각 순, 줄 14개 선택(짚어보기 run 우선, 나머지는 최근 순), 짚어보기 run은 010 `FeedbackInputAssembler` 결과를 붙임, 계획 입력은 현재 `stage_states`·그 주 `weekly_run_guides` 빈도·`slot_kinds`·마지막 판정 run의 009 추천. T034 통과 (server/src/main/java/com/learnrun/feedback/weekly/input/WeeklyReportInputAssembler.java)
- [x] T045 [P] [US2] 프롬프트 `weekly-v1`(contracts/feedback-provider.md 지시 1~7, JSON 응답 요구)과 `weekly-lexicon-v1.json`(비교·심박·계획 종류·첫 러닝 기록 도전 표현) 작성, `PromptTemplateRegistry`에 `weekly-v1`(`JSON_WEEKLY`·3000) 등록 (server/src/main/resources/feedback/prompts/weekly-v1/, server/src/main/resources/feedback/weekly-lexicon-v1.json, server/src/main/java/com/learnrun/feedback/prompt/PromptTemplateRegistry.java)
- [x] T046 [US2] `WeeklyAllowedNumbers`와 `WeeklyOutputValidator`(research R9 순서, 010 언어·코치 규칙·통증 원인 검사 재사용) 구현. T035 통과 (server/src/main/java/com/learnrun/feedback/weekly/validation/)
- [x] T047 [US2] `WeeklyConsentGate` 구현: 현재 `AI_FEEDBACK` 동의가 현재 문구 버전이 아니면 리포트 행을 만들지 않음, 대상 run마다 010 `ConsentGate.check`로 하나라도 막히면 `NO_CONSENT`. 기동 때 `weekly-input-items-v1.json` 문구 버전 불일치면 주간 생성 중지(010 `InputItemsVersionPolicy` 재사용) (server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyConsentGate.java)
- [x] T048 [US2] `WeeklyReportService.createIfAbsent`(`INSERT ... ON CONFLICT DO NOTHING`, 수치·카드·`included_run_ids`·`aggregated_at`·`first_generated_at`·`notify_state=WAITING` 저장, 동의·중지 판정에 따라 요청 `PENDING`/`NO_CONSENT`/`PAUSED`)와 `WeeklyReportScheduler`(tick마다 후보 사용자의 zone 기준 월요일 03:00 경과 확인) 구현 (server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyReportService.java, server/src/main/java/com/learnrun/feedback/weekly/schedule/WeeklyReportScheduler.java)
- [x] T049 [US2] `WeeklyReportWorker` 기본 흐름 구현: 별도 provider bean `weeklyReportProvider`(같은 GMS adapter, 동시 1·초당 1·timeout 60초, fake면 같은 fake), `FOR UPDATE SKIP LOCKED`·lease, 호출 직전 `WeeklyConsentGate` 재확인, 검사 통과 시 `GENERATED`·`ai_sections`, 탈락 시 `REJECTED`, `revision`·`change_seq` 증가. T036 통과 (server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyReportWorker.java, server/src/main/java/com/learnrun/feedback/adapter/FeedbackProviderConfig.java)
- [x] T050 [US2] `GET /me/weekly-reports?cursor`, `GET /me/weekly-reports/{weekStart}`, `PUT /me/weekly-reports/{weekStart}/read`(첫 값 유지, mutationId 멱등) 구현. `hasLaterRuns`는 조회 시 계산, 응답에 입력 요약 없음. 통합 테스트 포함 (server/src/main/java/com/learnrun/feedback/weekly/api/WeeklyReportController.java, server/src/test/java/com/learnrun/feedback/weekly/api/WeeklyReportApiIntegrationTest.java)
- [x] T051 [P] [US2] 서버·앱 집계 일치 계약 테스트: 같은 run 샘플로 서버 `WeeklySummaryCalculator`의 총 거리와 앱 `completed_records` 요일별 거리 합이 같음을 공용 사례 `shared/records/weekly-summary-cases.json`으로 양쪽에서 확인 (shared/records/weekly-summary-cases.json, server/src/test/java/com/learnrun/feedback/weekly/summary/WeeklySummaryParityTest.java, android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeeklySummaryParityTest.kt)
- [x] T052 [P] [US2] 앱 도메인 `WeeklyReportRepository`·`WeeklyReport`·`WeeklyReportListItem`·`WeeklyPick`·`WeeklyAi` 작성(contracts/android-interfaces.md) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/weeklyreport/)
- [x] T053 [US2] Retrofit `WeeklyReportApi`, `WeeklyReportDao`(`upsertIfNewer`), `WeeklyReportReadMutation`(001 outbox 등록 종류, 404는 행 삭제), `DefaultWeeklyReportRepository`(`syncChanges`는 `SyncCoordinator.lastSucceededAt` 변경 뒤 이어 부름), Hilt 모듈. T038 통과 (android/core/data/src/main/kotlin/com/learnrun/core/data/weeklyreport/)
- [x] T054 [P] [US2] `FakeWeeklyReportApi`(fake flavor)와 `FakeRecordsDependencies` 주간 리포트 시나리오(정상·AI 숨김·짚어보기 1개·0개·비교 없음) 추가 (android/core/data/src/fake/kotlin/com/learnrun/core/data/weeklyreport/FakeWeeklyReportApi.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/)
- [x] T055 [P] [US2] designsystem에 `LearnRunNewBadge`("새 리포트" 표시) 추가와 상태별 `@Preview`, 필요한 색·크기 토큰이 없으면 `DESIGN.md`에 먼저 추가 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunNewBadge.kt, DESIGN.md)
- [x] T056 [US2] 주간 리포트 목록·상세 화면과 ViewModel 구현: `LearnRunCard`·`LearnRunListRow`·`RecordsCardTitle`·`LearnRunNewBadge`, 상세 진입 때 `markRead`, 카드 누르면 기록 상세. T039 통과 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weekly/)
- [x] T057 [US2] route `records/weekly`·`records/weekly/{weekStart}`를 `RecordsDestinations`·`recordsGraph`에 더하고, 기록 메인에 체중 진입과 같은 방식의 "주간 리포트" 진입 줄과 app `LearnRunNavHost` 연결 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/navigation/RecordsDestinations.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T142 [US2] 결과 화면 `CoachRow`·`CheckRow`를 designsystem `LearnRunCoachRow`·`LearnRunCheckRow`로 옮기고 `LearnRunCard`에 누르기(`onClick`)를 더한다. 상태별 `@Preview`, `DESIGN.md` 등록 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/, android/feature/report/src/main/kotlin/com/learnrun/feature/report/, DESIGN.md) (S15P31E104-541)
- [x] T143 [US2] 주간 리포트 상세를 기록 탭 하늘 바탕(`recordsSky`)·기간 태그·제목, 2×2 숫자 칸, 비교 줄, 코치 한마디, A안처럼 세로로 쌓은 짚어보기 카드(아이콘 타일·이유 칸), 추세·계획 코치 노트 카드로 바꾼다. AI 글이 없으면 수치·카드만 보인다 (T056·T064 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weekly/WeeklyReportDetailScreen.kt) (S15P31E104-541)
- [x] T144 [US2] 주간 리포트 목록을 하늘 바탕, 가장 최근 리포트 큰 카드(숫자 칸·열기 버튼), 지난 리포트 목록으로 바꾼다. 동의 안내·빈 상태는 그대로. `docs/design/screens.md`에 기록 (T056·T084 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weekly/WeeklyReportListScreen.kt, docs/design/screens.md) (S15P31E104-541)

**Checkpoint**: 월요일에 지난주 리포트가 만들어지고 011에서 목록·상세를 볼 수 있다.

---

## Phase 5: User Story 3 - 실패하거나 늦은 러닝이 와도 주간 리포트 숫자는 맞다 (Priority: P2) (S15P31E104-451)

**Goal**: 외부 서비스가 실패해도 정해진 횟수·마감 안에서만 다시 시도하고, 늦게 들어온 run은 7일 안 한 번만 다시 만들어 숫자를 011과 맞춘다.

**Independent Test**: W10~W13을 시계 고정 fake로 돌려 시도 횟수·마감·다시 만들기 횟수·리포트 유일성이 기대대로면 통과.

### Tests for User Story 3 ⚠️

- [x] T058 [P] [US3] 주간 worker 재시도 테스트: 5xx 세 번 `FAILED`·`attempts=3`, timeout 세 번 `TIMED_OUT`, 5xx 후 OK `GENERATED`, 4xx·검사 탈락 재시도 없음, 다음 시도 예정이 `deadline_at`을 넘으면 시도하지 않고 마지막 실패로 종료, 월요일 03:05 생성은 마감 09:00·화요일 10:00 생성은 마감 10:30, lease 만료 복구 (server/src/test/java/com/learnrun/feedback/weekly/application/WeeklyReportWorkerRetryTest.java)
- [x] T059 [P] [US3] 늦은 run 통합 테스트(시계 고정): 수요일 추가 → 목요일 03:05 `regenerated_count=1`·수치 갱신·`included_run_ids` 갱신·요청 `generation=1`·`notify_state` 그대로, 두 번째 늦은 run 다시 만들지 않음, 주 끝 8일 뒤 run 다시 만들지 않음, 리포트 없던 주에 화요일 run → 매일 03:00을 기다리지 않고 다음 tick에 처음 생성, 철회 상태면 다시 만들지 않음, 감춘 리포트 다시 만들지 않음, 같은 날 두 번째 tick은 확인하지 않음(`last_checked_on`) (server/src/test/java/com/learnrun/feedback/weekly/application/WeeklyLateRunIntegrationTest.java)
- [x] T060 [P] [US3] 동시 실행 테스트: scheduler 두 인스턴스가 같은 tick에 같은 사용자를 처리해도 리포트 1행·요청 1행, worker 두 개가 같은 요청을 집지 않음, 서버 재시작(lease 남은 행) 뒤 중복 없음 (server/src/test/java/com/learnrun/feedback/weekly/application/WeeklyReportConcurrencyIntegrationTest.java)
- [x] T061 [P] [US3] 상세 화면 테스트: `hasLaterRuns=true`면 집계 기준 시각과 "이후 들어온 러닝은 이 리포트에 없어요", `FAILED`·`TIMED_OUT`·`REJECTED` 모두 AI 자리 없음·오류 문구 없음 (android/feature/records/src/test/kotlin/com/learnrun/feature/records/weekly/WeeklyReportLateNoticeTest.kt)

### Implementation for User Story 3

- [x] T062 [US3] `WeeklyReportWorker`에 재시도 추가: 대상은 timeout·네트워크·5xx·429뿐, 최대 3회, 간격 1분·5분(429는 `Retry-After` 우선), 요청 `deadline_at`(`max(만든 날 zone 09:00, 만든 시각 + attempt-window)`) 넘으면 중단, lease 만료는 실패 1회. T058 통과 (server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyReportWorker.java)
- [x] T063 [US3] 매일 확인과 다시 만들기 구현: scheduler가 zone 기준 오늘 03:00 뒤 `last_checked_on < 오늘`인 리포트를 훑어 7일 안·`regenerated_count < 1`·`HIDDEN` 아님·현재 문구 버전 동의 있음·새 대상 run 있음이면 `WeeklyReportService.regenerate`(수치·카드 다시 계산, 새 요청 `generation=1`, 동의·중지 다시 판정), 없던 주는 `createIfAbsent`. T059·T060 통과 (server/src/main/java/com/learnrun/feedback/weekly/schedule/WeeklyReportScheduler.java, server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyReportService.java)
- [x] T064 [US3] 상세에 집계 기준 시각과 늦은 run 안내를 그림. T061 통과 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weekly/WeeklyReportDetailScreen.kt)

**Checkpoint**: 실패·늦은 run에도 수치는 011과 같고 리포트는 사용자·주당 하나다.

---

## Phase 6: User Story 4 - 주간 리포트 알림을 받거나 끈다 (Priority: P2) (S15P31E104-452)

**Goal**: 리포트를 처음 만든 주마다 사용자 시간대 09:00(늦으면 즉시, 21:00 이후 생략)에 한 번 알림을 보내고, 누르면 상세가 열린다. 설정 > 알림에서 따로 끌 수 있다.

**Independent Test**: N1~N6을 시계 고정 서버·fake FCM transport·Robolectric으로 돌려 발송 조건·횟수·탭 이동·토글 저장이 기대대로면 통과.

### Tests for User Story 4 ⚠️

- [x] T065 [P] [US4] 프로필 필드 통합 테스트: `weeklyReportNotificationReceive` 기본 true, PATCH 반영, 기록 초기화 뒤 true, 012 `notification_settings`와 서로 영향 없음 (server/src/test/java/com/learnrun/profile/ProfileWeeklyReportFieldIntegrationTest.java)
- [x] T066 [P] [US4] `FcmSender` 일반화 테스트: `PushMessage` 구현 둘(친구·주간)에 같은 token 처리·무효 token 삭제·재시도, 기존 `FcmSenderTest` 그대로 통과 (server/src/test/java/com/learnrun/friends/push/FcmSenderTest.java)
- [x] T067 [P] [US4] `WeeklyReportNotifier` 테스트(시계 고정, fake transport): 03:05 생성 → 08:59 미발송·09:00 발송 1회, 화요일 10:00 생성 → 즉시, 22:00 생성 → `SKIPPED_LATE`, 토글 꺼짐 → `SKIPPED_OFF`, 기기 없음 → `SKIPPED_NO_DEVICE`, AI 실패 리포트도 발송, 다시 만들기 뒤 추가 발송 0, notifier 두 번 실행해도 1회, payload key가 schema·type·sentAt·accountHint·phraseKey·weekStart뿐이고 숫자·건강 단어 없음 (server/src/test/java/com/learnrun/feedback/weekly/notify/WeeklyReportNotifierTest.java)
- [x] T068 [P] [US4] 앱 `WeeklyReportPushHandler` 테스트: schema·phraseKey 다름 → 버림, accountHint 다름 → 버림, 로컬 토글 꺼짐 → 버림, 알림 권한 없음 → 버림, 정상 → `weekly_report` 채널 알림 1개와 `destination=weekly_report`·`weekStart` extra, `syncChanges` work 예약. `LearnRunMessagingService`가 `WEEKLY_REPORT_READY`를 이 handler로 넘김 (android/core/data/src/test/kotlin/com/learnrun/core/data/weeklyreport/WeeklyReportPushHandlerTest.kt, android/app/src/test/kotlin/com/learnrun/app/push/LearnRunMessagingServiceTest.kt)
- [x] T069 [P] [US4] 알림 탭 이동·설정 토글 테스트: extra로 시작하면 그 주 상세가 열리고 `markRead` 1회, Room에 없으면 `refresh` 뒤 표시, 설정 > 알림에 "주간 리포트 알림" 토글이 012 항목 아래 있고 바꾸면 프로필 patch 1회, 권한이 없으면 "알림 권한이 없어 받을 수 없어요" (android/app/src/test/kotlin/com/learnrun/app/navigation/WeeklyReportNavigationTest.kt, android/app/src/test/kotlin/com/learnrun/app/settings/SettingsWeeklyReportToggleTest.kt)

### Implementation for User Story 4

- [x] T070 [US4] 서버 프로필 선택 필드 `weeklyReportNotificationReceive` 추가(001 공통 계약 1.5.0): `ProfileFields`·`ProfileService` 병합·patch. T065 통과 (server/src/main/java/com/learnrun/profile/ProfileFields.java, ProfileService.java)
- [x] T071 [US4] `friends/push`에 `PushMessage` interface를 두고 `FriendPushMessage`가 구현, `FcmSender.send(PushMessage)`로 일반화, 주간용 `WeeklyReportPushPublisher` bean을 `FriendPushConfig`와 같은 조건(fcm·credential)으로 등록하고 아니면 로그 구현. T066 통과 (server/src/main/java/com/learnrun/friends/push/PushMessage.java, FcmSender.java, server/src/main/java/com/learnrun/friends/notify/FriendPushConfig.java)
- [x] T072 [US4] `WeeklyReportPushMessage`(collapse `weekly_report`, ttl 12시간, high)와 `WeeklyReportNotifier`(notify-tick마다 `WAITING` 리포트, zone 기준 09:00/즉시/21:00 규칙, 발송 직전 토글 확인, 상태 저장 후 커밋 뒤 발송) 구현. T067 통과 (server/src/main/java/com/learnrun/feedback/weekly/notify/)
- [x] T073 [P] [US4] 앱 프로필에 `weeklyReportNotificationReceive` 추가: Room 열(T014)·DTO·`ProfileRepositoryImpl` 병합·`ProfilePatch` 필드 (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/AccountDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImpl.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/)
- [x] T074 [US4] `WeeklyReportPushHandler`·`WeeklyReportNotificationPublisher`(채널 `weekly_report`, 문구 "지난주 리포트가 나왔어요", PendingIntent extra) 구현과 `LearnRunMessagingService` 분기 추가. T068 통과 (android/core/data/src/main/kotlin/com/learnrun/core/data/weeklyreport/, android/app/src/main/kotlin/com/learnrun/app/push/LearnRunMessagingService.kt)
- [x] T075 [US4] `MainActivity`가 `destination=weekly_report` extra를 `openWeeklyReportSignal(weekStart)`로 올리고 `LearnRunNavHost`가 상세로 이동 (android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T076 [US4] 설정 `SettingsItem.WEEKLY_REPORT` 토글을 알림 그룹 012 항목 아래 추가, 014 `FriendSettingsViewModel`처럼 프로필 patch로 저장, 권한 없음 안내. T069 통과 (android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt, SettingsSummaryViewModel.kt)
- [x] T099 [US4] 001 공통 계약을 1.5.0으로 올림: `contracts/openapi.yaml` 버전·변경 이력에 "1.5.0(018) UserProfile 선택 필드 weeklyReportNotificationReceive"와 필드 정의, `data-model.md` 프로필 표에 `weeklyReportNotificationReceive` 행(서버 열 `weekly_report_notification_receive boolean NOT NULL DEFAULT true`, 1.4.0 클라이언트가 보내지 않으면 유지) 추가 (specs/001-foundation/contracts/openapi.yaml, specs/001-foundation/data-model.md)

**Checkpoint**: 알림이 조건대로 한 번 오고 누르면 상세가 열린다. 토글은 다른 기기와 같다.

---

## Phase 7: User Story 5 - 동의를 철회하면 주간 리포트도 만들지 않는다 (Priority: P2) (S15P31E104-453)

**Goal**: 동의가 없거나 부분적으로 없던 주는 외부 요청 없이 처리하고, 목록에 동의 안내를 보이며, 철회·초기화·탈퇴 때 주간 운영 기록과 리포트를 규칙대로 지운다.

**Independent Test**: C1~C6을 fake provider로 돌려 fake 호출 수·화면·정리 결과가 기대대로면 통과.

### Tests for User Story 5 ⚠️

- [x] T077 [P] [US5] 주간 동의 시나리오 통합 테스트: 수요일 철회 후 월요일까지 철회 → 리포트 행 없음·호출 0, 화요일 철회·목요일 재동의·수요일 run → 수치·카드만·`NO_CONSENT`·호출 0, 문구 버전 변경 후 재동의 전 → 행 없음, 호출 직전 철회 → `NO_CONSENT`·호출 0, 호출 중 철회 → 응답 본문 저장 안 함, 탈퇴 대기 계정 → 행 없음 (server/src/test/java/com/learnrun/feedback/weekly/application/WeeklyConsentIntegrationTest.java)
- [x] T078 [P] [US5] 철회 정리 통합 테스트: 철회 뒤 이벤트·매시 job 모두 그 사용자 주간 요청의 `input_summary`·`raw_response`·`validation`·표본 링크·표본 항목 입력 요약이 NULL, `purge_reason=CONSENT_WITHDRAWN`, 리포트 수치·AI 글·상태 유지, 다른 계정 그대로, 24시간 안 처리 (server/src/test/java/com/learnrun/feedback/weekly/retention/WeeklyConsentPurgeIntegrationTest.java)
- [x] T079 [P] [US5] 기록 초기화·탈퇴 테스트: 초기화 뒤 `weekly_reports`·`weekly_report_requests`·주간 표본 0행·토글 true, `AccountResetIntegrationTest` 표 목록 갱신, 탈퇴 cascade (server/src/test/java/com/learnrun/profile/AccountResetIntegrationTest.java, server/src/test/java/com/learnrun/feedback/weekly/WeeklyReportAccountDeletionIntegrationTest.java)
- [x] T080 [P] [US5] 목록 동의 안내 Compose 테스트: 동의 꺼짐·재동의 필요면 목록 위 "설정에서 AI 피드백을 켤 수 있어요"와 개인정보·동의 링크, 이전 리포트는 그대로 보임, 동의 켜짐이면 안내 없음 (android/feature/records/src/test/kotlin/com/learnrun/feature/records/weekly/WeeklyReportConsentNoticeTest.kt)

### Implementation for User Story 5

- [x] T081 [US5] 탈퇴 대기 계정 제외와 저장 직전 동의 재확인을 scheduler·worker에 추가. T077 통과 (server/src/main/java/com/learnrun/feedback/weekly/schedule/WeeklyTargetQuery.java, server/src/main/java/com/learnrun/feedback/weekly/application/WeeklyReportWorker.java)
- [x] T082 [US5] `WeeklyReportPurgeService`: 001 `ConsentWithdrawn`(커밋 뒤)을 받아 그 사용자 주간 요청 정리, `FeedbackRetentionJob` 매시 실행에 같은 조건 재훑기 연결. T078 통과 (server/src/main/java/com/learnrun/feedback/weekly/retention/WeeklyReportPurgeService.java, server/src/main/java/com/learnrun/feedback/retention/FeedbackRetentionJob.java)
- [x] T083 [US5] `AccountResetService.USER_TABLES`에 `weekly_report_review_links`는 trigger로 지워지므로 빼고 `weekly_report_requests`·`weekly_reports`를 참조 순서대로 추가. T079 통과 (server/src/main/java/com/learnrun/profile/AccountResetService.java)
- [x] T084 [US5] 목록 위 동의 안내: 010 `AiFeedbackConsentNotice` 재사용, 로컬 동의 상태 구독, 링크는 설정 > 개인정보·동의. T080 통과 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weekly/WeeklyReportListScreen.kt, WeeklyReportListViewModel.kt)
- [x] T085 [US5] 001 spec FR-031 표에 "주간 리포트·요청·품질 점검 표본(018) — 지움", "주간 리포트 알림 설정(018) — 처음 가입한 기본값" 행 추가(spec FR-035) (specs/001-foundation/spec.md)

**Checkpoint**: 동의 상태별로 외부 요청이 막히고, 정리·초기화가 규칙대로 된다.

---

## Phase 8: User Story 6 - 운영자가 러닝 리포트와 주간 리포트 품질을 점검한다 (Priority: P3) (S15P31E104-454)

**Goal**: 운영자가 종류별 표본을 계정 식별자 없이 뽑아 판정하고, 주간 리포트 AI 글을 감추고, 주간 생성만 따로 멈춘다. 90일 보관 정리를 주간 요청에도 적용한다.

**Independent Test**: O1~O4를 운영자 토큰으로 돌려 표본 내용·감춤 반영·중지·정리가 기대대로면 통과.

### Tests for User Story 6 ⚠️

- [x] T086 [P] [US6] 운영자 API 통합 테스트: `kind=WEEKLY_REPORT` 표본에 AI 글·입력 요약·수치 요약·latency·상태·판정 기준 버전이 있고 userId·runId·weekStart·날짜 없음, `kind` 없으면 러닝 리포트(세 칸 결과는 `sections` 복사), 주간 항목 `UNSUITABLE`+hide → `ai_status=HIDDEN`·`hidden_at`·`ai_sections=null`·수치·카드 유지·`revision` 증가, 판정 이력 저장 (server/src/test/java/com/learnrun/feedback/admin/WeeklyReviewIntegrationTest.java)
- [x] T087 [P] [US6] 일시 중지 테스트: `weeklyGenerationEnabled=false`면 주간 생성 `PAUSED`·호출 0·러닝 리포트 정상, 반대도 독립, 다시 켜도 멈춘 주 소급 0, 이력 `target` 기록 (server/src/test/java/com/learnrun/feedback/admin/WeeklyPauseIntegrationTest.java)
- [x] T088 [P] [US6] 90일 정리 테스트: 91일 지난 주간 요청 정리·`RETENTION`, 리포트 내용 유지, 배치·잠금 규칙은 010과 같음 (server/src/test/java/com/learnrun/feedback/weekly/retention/WeeklyRetentionJobTest.java)
- [x] T089 [P] [US6] 앱 감춤 테스트: 증분 조회로 `HIDDEN`을 받으면 Room `ai_sections`를 비우고 상세에서 AI 글만 사라짐, 뒤집힌 과거 응답이 감춤을 되돌리지 않음 (android/core/data/src/test/kotlin/com/learnrun/core/data/weeklyreport/WeeklyReportHiddenTest.kt)

### Implementation for User Story 6

- [x] T090 [US6] `FeedbackSettingsService`·`FeedbackSettingsController`에 `weeklyGenerationEnabled`와 이력 `target` 추가, 주간 scheduler·worker가 호출 직전까지 확인. T087 통과 (server/src/main/java/com/learnrun/feedback/application/FeedbackSettingsService.java, server/src/main/java/com/learnrun/feedback/admin/FeedbackSettingsController.java)
- [x] T091 [US6] `FeedbackReviewService`에 `kind` 추출(주간은 `weekly_report_requests`에서 `GENERATED` 중 무작위, 추출 시점 AI 글·입력 요약 복사, `weekly_report_review_links`)과 주간 감춤 구현. T086 통과 (server/src/main/java/com/learnrun/feedback/admin/FeedbackReviewService.java, FeedbackReviewController.java)
- [x] T092 [US6] `FeedbackRetentionJob` 90일 정리에 주간 요청 추가(`FeedbackPurgeService` 배치 규칙 재사용). T088 통과 (server/src/main/java/com/learnrun/feedback/retention/)
- [x] T093 [US6] 앱 `HIDDEN` 처리 구현. T089 통과 (android/core/data/src/main/kotlin/com/learnrun/core/data/weeklyreport/DefaultWeeklyReportRepository.kt, WeeklyReportDao.kt)

**Checkpoint**: 운영 점검·감춤·종류별 중지·보관 정리가 동작한다.

---

## Phase 9: Polish & Cross-Cutting Concerns (S15P31E104-455)

**Purpose**: 지표, 문서, 실제 GMS 확인, 전체 검증

- [x] T094 [P] 지표 SQL 추가: SC-001(세 칸 결과의 결과 화면 15초 안 표시 비율), SC-002(대상자 중 zone 09:00까지 리포트 생성 비율), SC-005(표본 `NUMBER_MISMATCH` 판정 수), SC-006(종류별 `UNSUITABLE` 비율), SC-007(run당 결과 2개·사용자·주당 리포트 2개 0건 확인), SC-009(꺼짐 상태 발송·주당 2회 발송 0건), SC-010(그 주 안 `read_at` 비율) (server/src/main/resources/feedback/metrics.sql)
- [x] T095 [P] `docs/design/screens.md` 기록 절에 "주간 리포트 목록·상세(011, 018) — 시안 없음", 설정 절에 "설정 > 알림 > 주간 리포트 알림(018) — 시안 없음"과 쓴 공용 컴포넌트를 적고, 결과·기록 절에 세 칸 AI 카드가 시안의 한 줄 피드백과 다르다는 점을 적는다 (docs/design/screens.md)
- [x] T096 [P] `infra/dev-server/server.env.example`에 주간 리포트 설정(`LEARNRUN_FEEDBACK_WEEKLY_*`)과 주간 알림이 014 FCM credential(`LEARNRUN_FRIENDS_FCM_CREDENTIALS`)을 같이 쓴다는 안내 주석 추가 (infra/dev-server/server.env.example)
- [ ] T097 dev 서버 배포 뒤 실제 GMS로 quickstart Q1 재측정(운영 경로 기준 p90)과 Q2·W14(주간 리포트 5건) 실행, latency·잘린 응답·검사 통과율·입력 금지 패턴 0건을 결과 기록 파일에 남긴다 (specs/018-ai-report/verification.md)
- [ ] T098 quickstart R1~R10, W1~W15, N1~N6, C1~C6, O1~O4를 로컬 서버(fake provider)와 에뮬레이터로 실행하고 시나리오별 결과·확인 일시(KST)·실패 원인을 결과 기록 파일에 남긴다 (specs/018-ai-report/verification.md)

---

## Phase 10: User Story 7 - 결과 화면 추천에 AI가 이유를 붙인다 (Priority: P2) (S15P31E104-493)

**Goal**: 활성 템플릿을 `report-v2`로 바꾸면 기록 도전·기록 유지 추천(009 FR-019·FR-020) 아래에 AI 이유 한 문장이 붙는다. 이유가 탈락하거나 추천이 바뀌면 추천 문구만 남고 세 칸 리포트는 영향받지 않는다. 결과 수준 안내(009 FR-044)는 이 phase 범위 밖이다(spec Clarifications 2026-11-09).

**Independent Test**: fake 응답으로 quickstart R1~R8을 돌려 이유 표시·이유만 탈락·추천 변경 시 숨김·세 칸 탈락 시 숨김이 기대대로면 통과. Q3 실측으로 `report-v2` 전환을 정한다.

### Tests for User Story 7 ⚠️

- [x] T100 [P] [US7] 이유 검사 표본 테스트(research R19 표): 추천 없음에 값 `REASON_UNEXPECTED`, 추천 있음에 null `REASON_EMPTY`, 두 문장·91자, 금지 표현, 입력에 없는 숫자(95는 통과), MAINTENANCE에 "도전해" `REASON_ACTION_MISMATCH`, 사유에 없는 "피로 신호" `REASON_BASIS_MISMATCH`, CHALLENGE에 억제 사유 표현 탈락, 정상 통과 (server/src/test/java/com/learnrun/feedback/validation/RecommendationReasonValidatorTest.java)
- [x] T101 [P] [US7] `report-v2` 통합 테스트(embedded PostgreSQL): 세 칸 통과 + 이유 통과면 `recommendation_reason`·`_status=GENERATED`·`recommendation_basis` 저장, 이유만 탈락이면 결과 `GENERATED`·이유 `REJECTED`·이유 비움, 세 칸 탈락이면 이유도 저장 안 함, 측정 run은 이유 열 모두 null, `report-v1` 활성이면 이유 열 null, 결과 감춤 시 이유도 비움, 입력에 `recommendationReasons`·`challengeThresholdPercent` 포함·`input-items-v2` 기록·가드가 생성을 멈추지 않음 (server/src/test/java/com/learnrun/feedback/application/RecommendationReasonIntegrationTest.java)
- [x] T102 [P] [US7] provider 계약 테스트에 `report-v2` 추가: `recommendationReason` 누락·null·비문자열이어도 세 칸 파싱 유지 (server/src/test/java/com/learnrun/feedback/adapter/FeedbackProviderContractTest.java)
- [x] T103 [P] [US7] `RecommendationReasonMatcher` 테스트: 종류·사유 집합이 같으면 true, 순서만 다르면 true, 체감 강도 변경으로 사유가 늘거나 종류가 바뀌면 false, 지금 추천 null이면 false (android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/RecommendationReasonMatcherTest.kt)
- [x] T104 [P] [US7] 결과 화면 Compose 테스트: 15초 안에 온 맞는 이유는 추천 문구 아래 한 줄, 이유 없음·불일치·15초 뒤 도착이면 추천 문구만, 이유가 붙어도 "알겠어요" 버튼 동작 그대로 (android/feature/report/src/test/kotlin/com/learnrun/feature/report/RecommendationBlockTest.kt)

### Implementation for User Story 7

- [x] T105 [US7] migration: `feedback_results`에 `recommendation_reason`·`recommendation_reason_status`·`recommendation_basis`와 CHECK, `feedback_review_items`에 복사본 열 추가(data-model 8절, 번호는 dev 마지막 다음) (server/src/main/resources/db/migration/V48__recommendation_reason.sql)
- [x] T106 [P] [US7] 프롬프트 `report-v2`(contracts/feedback-provider.md 지시 1~9), `input-items-v2.json`(v1 + 두 항목, `consentTextVersion` 같게), `recommendation-reason-lexicon-v1.json`(추천 종류별 금지 표현·사유별 표현) 작성 (server/src/main/resources/feedback/)
- [x] T107 [US7] `PromptTemplateRegistry`에 `report-v2 → JSON_SECTIONS` 등록, `ProviderOutput.Sections`·`ProviderOutputParser`에 `recommendationReason` 추가. T102 통과 (server/src/main/java/com/learnrun/feedback/prompt/PromptTemplateRegistry.java, port/ProviderOutput.java, adapter/ProviderOutputParser.java)
- [x] T108 [US7] `FeedbackInput`·`FeedbackInputAssembler`에 `recommendationReasons`(Report.recommendation.reason 쉼표 목록 파싱, 모르는 코드 제외)·`challengeThresholdPercent` 추가 (server/src/main/java/com/learnrun/feedback/input/)
- [x] T109 [US7] `RecommendationReasonValidator` 구현과 `ValidatorVersion` `validator-v3`. T100 통과 (server/src/main/java/com/learnrun/feedback/validation/RecommendationReasonValidator.java)
- [x] T110 [US7] `FeedbackWorker`·`FeedbackResultWriter`·`FeedbackResultEntity`가 세 칸 통과 뒤 이유 검사를 돌려 이유·상태·basis를 저장하고 검사 report map에 `recommendationReason`을 남김. `FeedbackView`에 `recommendationReason {text, basis}` 추가(contracts/openapi.yaml). T101 통과 (server/src/main/java/com/learnrun/feedback/application/, api/FeedbackView.java)
- [x] T111 [US7] 운영자 표본에 이유·basis 복사, 판정 PUT `target=RECOMMENDATION_REASON`으로 이유만 감춤(research R22) (server/src/main/java/com/learnrun/feedback/admin/FeedbackReviewService.java, FeedbackReviewController.java)
- [x] T112 [US7] 앱 data: `FeedbackViewDto`·`FeedbackEntity`(Room AutoMigration)·mapper에 이유·basis 추가, 도메인 `RecommendationReasonText`·`FeedbackView.Ready.recommendationReason`. fake API는 run의 추천을 몰라 basis를 맞출 수 없어 이유 시나리오를 두지 않는다(검증은 T104·서버 fake provider) (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/, core/data/.../db/LearnRunDatabase.kt, core/domain/.../port/FeedbackRepository.kt)
- [x] T113 [US7] `RecommendationReasonMatcher` 구현. T103 통과 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/RecommendationReasonMatcher.kt)
- [x] T114 [US7] `ResultUiState.RecommendationLine.aiReason`을 15초 polling 결과와 matcher로 채우고 `RecommendationBlock`이 추천 문구 아래 한 줄로 그림. 색·글자·간격은 `LearnRunTheme` 토큰만. T104 통과 (android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt, ResultUiState.kt, ResultViewModel.kt)
- [x] T115 [US7] 로컬 서버 실제 GMS로 quickstart Q3 실측(`report-v1`·`report-v2` 같은 샘플 20개), p90 차이·세 칸 통과율·이유 통과율 기록. 기준(SC-012) 통과 시 기본값을 `report-v2`로 바꾸고 `infra/dev-server/server.env.example`에 되돌리는 방법 적기 (specs/018-ai-report/verification.md, server/src/main/resources/application.yml)

- [x] T117 [US7] 결과 수준 안내(009 FR-044)에도 AI 이유를 붙이고, 사유가 NOT_CHALLENGE 하나뿐인 기록 유지와 "알겠어요" 버튼은 뺀다 (T100·T105·T114 변경) (server/src/main/java/com/learnrun/feedback/, android/feature/report/src/, specs/018-ai-report/, specs/009-run-result-report/spec.md) (S15P31E104-499)
- [x] T118 [US7] 서버 입력에 `levelGuidance`(kind, stageNumber)와 근거(오늘 고정 시간 안 거리 또는 기록, N단계 목표)를 더한다. N단계 목표는 run의 사다리로 `JourneyLadder.step`에서 구한다. 근거를 못 구하면 이유를 요청하지 않는다 (server/src/main/java/com/learnrun/feedback/input/, server/src/main/resources/feedback/input-items-v3.json) (S15P31E104-499)
- [x] T119 [US7] `report-v3` 프롬프트와 검사: 결과 수준 안내면 단계 번호와 근거 숫자만 쓰고, CAN_CLEAR_HIGHER에 쉬어 가라는 말·TRY_AGAIN에 단계를 올리라는 말은 탈락. NOT_CHALLENGE 하나뿐인 기록 유지는 이유를 받지 않는다 (server/src/main/resources/feedback/prompts/report-v3/, server/src/main/java/com/learnrun/feedback/validation/RecommendationReasonValidator.java) (S15P31E104-499)
- [x] T120 [US7] 앱: 결과 수준 안내 문구 아래에도 이유를 보이고(근거 대조는 kind·stageNumber), 추천 블록의 "알겠어요" 버튼을 지운다. 009 FR-021은 응답을 항상 "응답 없음"으로 저장하도록 고친다 (android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/RecommendationReasonMatcher.kt) (S15P31E104-499)
- [x] T121 [US7] 실제 GMS로 `report-v2`·`report-v3` 같은 샘플 실측(결과 수준 안내가 있는 run 포함), 기준(SC-012) 통과 시 기본값을 `report-v3`로 바꾼다 (specs/018-ai-report/verification.md, server/src/main/resources/application.yml) (S15P31E104-499)

**Checkpoint**: 기록 도전·기록 유지 추천 아래 AI 이유가 붙고, 이유가 없어도 추천과 세 칸 리포트는 그대로 보인다.

---

## Phase 11: User Story 8 - 첫 측정 뒤 왜 이 1단계에서 시작하는지 요약을 본다 (Priority: P2) (S15P31E104-508)

**Goal**: 유효한 첫 측정으로 첫 여정이 만들어지면 그 측정 run의 러닝 리포트를 "측정 결과 / 이렇게 정했어요 / 1단계는" 배치 요약으로 만들고, 011 기록 상세와 첫 러닝 전 홈 카드에 보여 준다. 배치 계산은 004 규칙 그대로이고 AI는 설명만 한다(spec Clarifications 2026-11-10, research R25).

**Independent Test**: fake 응답으로 늘리기·줄이기·버티기 첫 측정 샘플을 돌려 입력에 placement가 붙는지, 여정이 없으면 10분까지 기다렸다가 일반 세 칸으로 만드는지, 1단계 목표와 다른 값·지시 표현은 탈락하는지, 011 상세 칸 이름과 홈 카드가 조건대로 보이는지 확인하면 통과.

### Tests for User Story 8 ⚠️

- [x] T125 [P] [US8] 배치 요약 검사 표본 테스트: 1단계 목표 값 없음 탈락, 다른 단계 번호 탈락, 칸 첫머리 "그 기록이면"·"그래서" 탈락, 입력에 없는 거리 탈락, 갈 수 있는 거리(소수 1자리)·1단계 목표(소수 2자리)·여유 표현 통과, placement 없는 측정 run은 검사하지 않음 (server/src/test/java/com/learnrun/feedback/validation/PlacementCheckTest.java)
- [x] T126 [P] [US8] 배치 요약 통합 테스트(embedded PostgreSQL): 늘리기·줄이기·버티기 첫 측정 + 여정이면 입력 `placement` 값이 004 계산과 같고 `input-items-v4` 기록, 여정이 아직 없으면 claim하지 않다가 10분 뒤 placement 없이 생성, 재측정은 placement 없음, `FeedbackView.placement` true/false (server/src/test/java/com/learnrun/feedback/application/PlacementIntegrationTest.java)
- [x] T127 [P] [US8] 앱 테스트: 011 상세가 placement면 칸 이름 "측정 결과 / 이렇게 정했어요 / 1단계는", 아니면 지금 이름. 홈 카드는 첫 측정 피드백이 placement·Ready이고 기록 유지·기록 도전 run이 없고 닫지 않았을 때만 보이며 닫으면 다시 안 보임 (feature/records/src/test/, feature/engagement/src/test/)

### Implementation for User Story 8

- [x] T128 [US8] `PlacementReader`와 `FeedbackInput.placement`, `input-items-v4.json`: 측정 결과(FIRST·valid)와 `journeys.start_basis_id`로 이어진 여정, 사다리 1단계 목표·범위, `Vdot`으로 갈 수 있는 거리·기록, 여유 0.9, 버티기면 걷기 기준 510초/km (server/src/main/java/com/learnrun/feedback/input/, server/src/main/resources/feedback/input-items-v4.json)
- [x] T129 [US8] worker claim: FIRST 측정 run은 연결된 여정이 생기거나 요청 뒤 10분이 지나야 집는다. `FeedbackView`·openapi에 `placement` boolean (server/src/main/java/com/learnrun/feedback/application/FeedbackWorker.java, api/FeedbackView.java, specs/018-ai-report/contracts/openapi.yaml)
- [x] T130 [US8] 프롬프트 `report-v5`(report-v4 + 배치 요약 지시), `PlacementCheck`, 숫자 허용 집합에 placement 값, `validator-v6`. T125·T126 통과 (server/src/main/resources/feedback/prompts/report-v5/, server/src/main/java/com/learnrun/feedback/validation/)
- [x] T131 [US8] 앱 data·domain: `FeedbackViewDto.placement`, Room `feedback_results.placement` 열(AutoMigration), `FeedbackView.Ready.placement` (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/FeedbackRepository.kt)
- [x] T132 [US8] 011 상세 `FeedbackContent`가 placement면 배치 요약 칸 이름을 쓴다. T127 통과 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, android/feature/records/src/main/res/values/strings.xml)
- [x] T133 [US8] 홈 배치 요약 카드: 주간 목표 카드처럼 홈 슬롯에 두고 닫힘을 기기에 저장, 색·글자·간격은 `LearnRunTheme` 토큰만, 상태별 `@Preview`. T127 통과 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/home/, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [x] T134 [US8] 실제 GMS로 `report-v4`·`report-v5` 같은 샘플 실측(첫 측정 placement 입력 포함), 배치 요약 검사 통과율·p90 기록, 기준(SC-012·SC-014) 통과 시 기본값을 `report-v5`로 바꾼다 (specs/018-ai-report/verification.md, server/src/main/resources/application.yml, infra/dev-server/server.env.example)
- [x] T135 [US8] 홈 배치 요약 카드를 004 홈 상태 카드보다 위 슬롯에 두어 첫 측정 직후 스크롤 없이 보이게 한다 (T133 변경) (android/feature/stage/.../home/StageHomeScreen.kt, android/app/.../MainActivity.kt, docs/design/screens.md) (S15P31E104-516)
- [x] T136 [US8] `PlacementCheck`: 늘리기·줄이기 배치 요약이 "갈 수 있는 거리·기록" 자리에 1단계 값을 말하면(갈 수 있는 값이 입력에 있는데 문장에 없고 1단계 값만 있으면) `PLACEMENT_MISMATCH`로 버린다(Bug 513 재발 방지) (T125·T130 변경) (server/src/main/java/com/learnrun/feedback/validation/PlacementCheck.java, server/src/test/java/com/learnrun/feedback/validation/PlacementCheckTest.java) (S15P31E104-516)
- [x] T137 [US8] 배치 요약을 홈 카드에서 1단계 단계 시트의 출발 버튼 위로 옮기고 홈 카드·닫힘을 없앤다. 004 `StageSheet`에 `stageSheetContent` 슬롯 (T133·T135 변경) (android/feature/stage/.../home/, android/feature/engagement/.../home/, android/app/.../MainActivity.kt) (S15P31E104-520)
- [x] T138 [US8] 배치 요약을 보는 동안 결과가 기다리는 중이면 그 run 결과만 다시 받는다(`refreshPending`, 생성 요청 없음). 앱을 다시 켜야 보이던 문제 (T133 변경) (android/feature/engagement/.../home/PlacementSummaryViewModel.kt) (S15P31E104-520)

**Checkpoint**: 첫 여정을 시작한 첫 측정 기록의 011 상세와 홈 카드에 배치 요약이 보이고, 요약이 없어도 첫 여정 화면의 이유 한 줄과 일반 흐름은 그대로다.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup(Phase 1)** → **Foundational(Phase 2)** → User Story phase들
- **US1(Phase 3)**: Foundational 뒤. MVP. 운영 전환(T031)은 실측(T030) 뒤
- **US2(Phase 4)**: Foundational 뒤. US1과 독립(같은 port·validator 파일을 건드리므로 US1 MR이 먼저 머지되면 dev를 합친 뒤 시작한다)
- **US3(Phase 5)**: US2의 worker·scheduler를 확장하므로 US2 뒤
- **US4(Phase 6)**: US2의 리포트 행(`notify_state`)과 상세 화면 뒤. US3와는 독립
- **US5(Phase 7)**: US2 뒤. 기본 동의 판정(T047)은 US2에 있고 이 phase는 시나리오 검증·정리·초기화·화면 안내를 더한다
- **US6(Phase 8)**: US1(세 칸 표본)과 US2 뒤
- **Polish(Phase 9)**: 원하는 User Story가 끝난 뒤. T097은 dev 배포 뒤

### 같은 파일을 건드리는 phase

`FeedbackWorker`·`PromptTemplateRegistry`(US1·US2), `WeeklyReportWorker`·`WeeklyReportScheduler`(US2·US3·US5·US6), `LearnRunNavHost`(US2·US4), `specs/001-foundation/*`(US4 T099·US5 T085), `FeedbackRetentionJob`(US5·US6)는 phase MR을 차례로 머지한다(동시에 열지 않는다).

### 다른 spec 연동(통합 때 확인할 것)

- **001 공통 계약 1.5.0**: `weeklyReportNotificationReceive` 선택 필드를 더한다(T070·T073). 001은 2026-11-03에 이미 1.4.0(002 weeklyFrequency)이라 다음 minor인 1.5.0을 쓴다. 001 data-model·contracts 수정은 T099다(001 담당 승인).
- **001 FR-031 표**: T085에서 행 두 개를 더한다(spec FR-035가 요구, 001 담당 승인 2026-11-05).
- **001 동의 문구**: 버전을 올리지 않는다(FR-023, 2026-11-05 결정). `weekly-input-items-v1.json`의 `consentBasis`로 근거를 남긴다.
- **009 결과 화면**: `FixedAiFeedbackContent` 고정 높이 기준을 세 칸으로 바꾼다(T028). 009 스크린샷 테스트 기준이 바뀐다.
- **010**: `ProviderOutput`이 sealed interface가 되고 `RenderedPrompt`에 필드가 생긴다(T006). `validator-v2`, 활성 템플릿 `report-v1`(T031).
- **011**: 기록 메인에 진입 줄, 상세 AI 카드 세 칸, 주간 리포트 목록·상세(T029·T056·T057). 서버·앱 거리 합계 공용 사례(T051).
- **공용 push**: 2026-11-13 014 제거 뒤 `FcmSender`·`PushMessage`·기기 등록은 공용 패키지에서 유지한다. `LearnRunMessagingService`는 주간 리포트 수신을 맡으며 현재 계약은 [android-interfaces.md](contracts/android-interfaces.md)에 둔다.
- **004·012**: `weekly_run_guides` 완료 수·빈도·`slot_kinds`를 읽기만 한다.
- **Room version**: 21을 쓴다. 다른 spec이 먼저 21을 쓰면 나중에 합치는 쪽이 다음 번호로 올리고 version 숫자 검사 테스트를 함께 고친다.
- **Flyway 번호**: V42. 먼저 머지된 migration이 있으면 다음 번호로 바꾼다.

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 서버 저장 → 계산·조립 → 검사 → worker → API → 앱 data → 화면 순서다.

---

## Parallel Example: User Story 2

```text
# 테스트 먼저 병렬로
T032 WeeklySummaryCalculatorTest
T033 ReviewPickerTest
T034 WeeklyReportInputContractTest
T035 WeeklyOutputValidatorTest
T037 UserZoneResolverTest
T038 DefaultWeeklyReportRepositoryTest
T039 WeeklyReportScreensTest

# 서로 다른 파일
T040 엔티티·repository
T043 weekly-input-items-v1.json·WeeklyReportInput
T045 weekly-v1 프롬프트·lexicon
T052 앱 도메인 모델
T055 LearnRunNewBadge
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다(형식 버전·provider 확장·V42·Room 21).
2. Phase 3 US1을 끝내고 R1~R10을 fake로 확인한다.
3. T030 실측이 통과하면 T031로 `report-v1`을 켠다. 여기서 배포할 수 있다.

### Incremental Delivery

- US7(Phase 10, 2026-11-09 추가)은 US1이 배포된 상태에서 따로 진행한다. 서버 T105~T111 → 앱 T112~T114 → 실측 T115 순서다. 결과 수준 안내 이유는 009 FR-044 표시와 001 근거 값이 들어온 뒤 별도 phase로 더한다.

1. US2로 주간 리포트(생성·화면)를 더한다. 알림 없이도 011에서 볼 수 있다.
2. US3로 실패·늦은 run을 다듬고, US4로 알림·토글을 더한다.
3. US5로 동의 정리·초기화를, US6로 운영 점검을 더한다.
4. Polish에서 지표·문서·dev 서버 실측을 마친다.
