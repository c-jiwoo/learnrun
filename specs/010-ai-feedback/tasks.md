Epic: S15P31E104-208

# Tasks: AI 한 줄 피드백

**Input**: `specs/010-ai-feedback/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·outbox·SyncCoordinator, 동의 이력, `CoachPhraseRuleChecker`, `SampleRunGenerator`, 001 계약 1.1.0의 `FeedbackProvider` port 선언)

**Tests**: plan·quickstart가 정한 계약 테스트(입력 허용 목록·금지 패턴 0건), 출력 검사기 표본 테스트, Testcontainers(runId 유일성·동시 trigger·lease 복구), provider 계약 테스트, Compose UI test를 넣는다. 테스트 task는 같은 phase의 구현 task보다 앞에 둔다.

**Provider 원칙**: `FeedbackProvider` port는 001이 선언만 하고(시그니처는 contracts/feedback-provider.md), 구현·fake·`ConsentGate`·설정 키 `feedback.provider`는 010이 만든다. 기본 provider는 `FakeFeedbackProvider`(`feedback.provider=fake`)다. 실제 GMS adapter는 모델·endpoint·rate limit·보관 정책·국외 처리가 확인되기 전까지 설정 플래그 뒤에 꺼 둔다(research R10). 모든 자동 테스트는 fake provider로 돈다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US4)
- 경로는 001 plan의 monorepo 구조와 010 plan의 Project Structure를 따른다

---

## Phase 1: Setup (S15P31E104-209)

**Purpose**: 010 기능 모듈과 서버 package 뼈대만 만든다. 저장소 전체 초기화는 001이 맡는다.

- [x] T001 `android/feature/feedback` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `core:domain`·`core:designsystem` 의존성 추가. 루트 빌드 규칙상 feature 모듈은 `core:data`를 참조하지 않고, `core:data`가 `core:domain`의 `FeedbackRepository`를 구현해 Hilt로 넘긴다 (android/feature/feedback/build.gradle.kts)
- [x] T002 [P] 서버 `feedback` package 하위 구조(api·admin·application·input·prompt·validation·adapter·retention) 생성. `port`는 001이 선언한 `FeedbackProvider` port를 그대로 쓴다 (server/src/main/java/com/learnrun/feedback/)
- [x] T003 [P] `feedback.*` 설정 기본값 추가: `feedback.provider=fake`, `feedback.display-deadline=8s`(보조 지표 `displayOnResult` 계산용. 결과 화면 표시 한도는 앱이 결과 화면 진입부터 센다), `feedback.gms.timeout=20s`, `feedback.max-attempts=2`, worker lease 60초, retention 90일·매시 실행(동의 철회 정리 포함). `feedback.gms.*`는 비워 둔다. 설정 prefix는 001이 이미 둔 `learnrun.feedback`을 따르고 `FeedbackProperties`로 묶는다 (server/src/main/resources/application.yml)

---

## Phase 2: Foundational (S15P31E104-210)

**Purpose**: 모든 User Story가 기다리는 저장 구조, provider 구현의 공통 기반, fake provider, 동의 판정

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 `feedback_requests`(runId unique), `feedback_results`(PK runId), `feedback_reactions`, `feedback_review_samples`·`feedback_review_items`·`feedback_review_links`, `feedback_settings`·`feedback_settings_history` 테이블 migration 작성. `feedback_requests`에 `purged_at`·`purge_reason` 포함. 파일 이름은 Flyway 정수 버전 규칙에 맞춰 dev의 마지막 번호 다음(작성 시점 V24)으로 둔다(`V010_1`은 10.1로 읽혀 이미 적용된 V22·V23보다 앞서므로 쓰지 않는다. 다른 spec 연동 참고) (server/src/main/resources/db/migration/V24__feedback.sql)
- [x] T005 [P] `FeedbackStatus` enum과 `FeedbackRequest`·`FeedbackResult`·`FeedbackSettings` JPA 엔티티·repository 작성(이름은 레포 관례대로 `*Entity`) (server/src/main/java/com/learnrun/feedback/application/)
- [x] T006 [P] `FeedbackInput` DTO를 research R3 허용 필드만으로 작성(`checkIn.painAreas` 목록, 인터벌 다섯 값 `interval*` 포함). 좌표·이름·닉네임·연락처·계정 식별자·날짜를 담을 필드를 두지 않는다 (server/src/main/java/com/learnrun/feedback/input/FeedbackInput.java)
- [x] T007 [P] 입력 항목 목록(인터벌 항목 포함)과 대응 `AI_FEEDBACK` 동의 문구 버전을 담은 `input-items-v1.json` 작성. 인터벌 항목이 들어간 001 동의 문구 버전이 아직 없으므로 그 버전 값은 다른 spec 연동에 적은 협의 결과를 따른다 (server/src/main/resources/feedback/input-items-v1.json)
- [x] T008 001이 선언한 `FeedbackProvider` port(`ProviderOutcome generate(ProviderRequest request)`)를 대상으로 provider 공통 계약 테스트 작성: timeout 준수, 예외 대신 `Failure`, 4xx/5xx/429 분류, 파싱 실패 시 `parsed=null`, 로그에 본문 없음 (server/src/test/java/com/learnrun/feedback/port/FeedbackProviderContractTest.java)
- [x] T009 `FakeFeedbackProvider` 구현(001은 fake를 만들지 않는다): `OK`·`SLOW`·`ERROR`·`RAW` script를 `enqueue`와 `feedback.fake.script` YAML로 받고, 받은 `RenderedPrompt`를 메모리에 남긴다. T008 계약 테스트 통과 (server/src/main/java/com/learnrun/feedback/adapter/fake/FakeFeedbackProvider.java)
- [x] T010 provider 선택 설정 구현: 설정 키 `feedback.provider`(010 소유)의 기본값 `fake`, `gms`는 `feedback.gms.*`가 모두 채워졌을 때만 bean 등록, 아니면 기동 경고 후 fake 유지 (server/src/main/java/com/learnrun/feedback/adapter/FeedbackProviderConfig.java)
- [x] T011 [P] 수동 검증용 fake script 작성(quickstart 시나리오별 응답 순서) (server/src/test/resources/feedback/fake-script.yaml)
- [x] T012 `ConsentGate` 단위 테스트 작성: `aiConsentId` null, 다른 계정 동의 행, `agreedAt > startedAt`, 시작 시점 철회, 판정 시점 철회, `RECONSENT_REQUIRED` 각각 실패 (server/src/test/java/com/learnrun/feedback/application/ConsentGateTest.java)
- [x] T013 `ConsentGate` 구현(010 소유, 001은 동의 gate를 만들지 않는다): 001 `ConsentPolicyService`(시작 snapshot 동의 참조 + 서버 이력)와 effective 상태로 research R2의 네 조건을 판정하고 실패 사유 `CONSENT_*`를 돌려준다 (server/src/main/java/com/learnrun/feedback/application/ConsentGate.java)
- [x] T014 [P] 앱 도메인 `FeedbackView` sealed class와 `FeedbackRepository` 확장 interface(`observe`·`request`·`startResultPolling`·`markResultOpened`·`markShownOnResult`·`markHelpful`·`syncChanges`) 작성 (001이 선언한 `core/domain/port/FeedbackRepository.kt`에 메서드를 더한다. 001 주석이 010이 더하라고 정했다)
- [x] T015 [P] Room `FeedbackEntity`·`FeedbackReactionEntity`(`resultOpenedAt`·`shownOnResultAt`·`helpfulAt`)·`FeedbackDao` 작성, 001 Room database에 엔티티 등록과 Room migration 추가(7→8) (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/)
- [x] T016 [P] Retrofit `FeedbackApi`(getRunFeedback·ensureRunFeedback·putFeedbackReaction·listFeedbackChanges) 작성 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackApi.kt)
- [x] T017 [P] `FakeFeedbackApi` 작성: report 반영 300ms 뒤 `GENERATED`, debug 메뉴에서 지연·실패·검사 탈락·미동의·감춤 시나리오 선택. `core:fixtures`는 `core:data`에 의존할 수 없어(core:data가 fixtures에 의존) 002 `FakeOnboardingApi`처럼 fake flavor 소스에 두고 flavor별 DI 모듈을 함께 둔다. 시나리오는 `FakeFeedbackApi.scenario`로 바꾸며, app debug 메뉴 화면 연결은 AI 자리를 붙이는 US1에서 한다 (android/core/data/src/fake/kotlin/com/learnrun/core/data/feedback/FakeFeedbackApi.kt)

**Checkpoint**: 저장 구조·provider 구현 기반·fake provider·동의 판정 준비 완료

---

## Phase 3: User Story 1 - 러닝 끝에 코치의 한 줄을 받는다 (Priority: P1) 🎯 MVP (S15P31E104-211)

**Goal**: 동의한 사용자의 run report가 서버에 반영되면 허용 항목만 담은 입력으로 문장을 만들고, 사실·행동 검사를 통과한 문장을 009 결과 화면과 011 상세에 보여 준다.

**Independent Test**: 동의 GRANTED 계정으로 `CHALLENGE_PASS`·`FATIGUE`·`HIGH_HEART_RATE` 샘플을 sync하고 fake provider 응답이 결과 화면 AI 자리에 보이며, 입력 요약 key 집합이 허용 목록과 같고 금지 패턴이 0건이면 통과(quickstart 1~7, 14~17).

### Tests for User Story 1 ⚠️

- [x] T018 [P] [US1] `FeedbackInputAssembler` 테스트: `SampleRunGenerator`의 `FATIGUE`(startOffsetSec=900), `HIGH_HEART_RATE`(`Tracking.fatigueEvaluation`에서 overloadMs=180000), PHONE 모드·`fatigueEvaluation` null(심박 null), `INTERVAL`(`Tracking.intervalSummary`의 달성률·통과·계획/끝낸 구간 수·완료가 `interval*`에 들어가고, 인터벌이 아닌 run은 다섯 값 모두 null, `judgeable=false` 인터벌은 달성률·통과가 null이고 다른 값으로 채우지 않음), `CHALLENGE_PASS`(`Report.improvement` 종류·근거), `FIRST_VALID`(비율·통과·추천·스테이지·고칠 점 null, `goal` null), 통증 부위 두 개(`painAreas`) 입력 검증 (server/src/test/java/com/learnrun/feedback/input/FeedbackInputAssemblerTest.java)
- [x] T019 [P] [US1] `FeedbackInputContractTest`: 직렬화 key 집합을 `input-items-v1.json`과 비교하고 좌표 쌍·`@`·전화번호·UUID·ISO 날짜 패턴이 입력과 fake가 받은 prompt에 0건인지 전수 검사 (server/src/test/java/com/learnrun/feedback/input/FeedbackInputContractTest.java)
- [x] T020 [P] [US1] 형식·개수·숫자 일치·행동 일치 검사 표본 테스트: 7km 문장 `NUMBER_MISMATCH`, 고칠 점 VARIATION·추천 MAINTENANCE에 도전 권유 `ACTION_MISMATCH`, research R6 `nextAction` 충돌표(추천 MAINTENANCE에 `CHALLENGE`, 추천 CHALLENGE에 `REST`, 측정에 `CHALLENGE`, 고칠 점 SLOW에 `SLOW_DOWN`) 각각 `ACTION_MISMATCH`, `nextAction` null은 표현만 검사, enum 밖 값은 `FORMAT`, 빈 문장을 뺀 3문장이면 `TOO_MANY` (server/src/test/java/com/learnrun/feedback/validation/FactAndActionValidatorTest.java)
- [x] T021 [P] [US1] Testcontainers 통합 테스트: report 반영 트랜잭션에서 요청 행 1개 생성, 같은 runId 재sync·`POST .../feedback` 3회에도 행 1개·fake 호출 1회, `SAME_TIME_DIFFERENT_IDS`는 행 2개, 정상 응답 시 `GENERATED`·`displayOnResult=true` (server/src/test/java/com/learnrun/feedback/application/FeedbackFlowIntegrationTest.java)
- [x] T022 [P] [US1] `DefaultFeedbackRepository` 단위 테스트: Room 행 없음→`Waiting`, `GENERATED`→`Ready`, 재열람 시 `request` 미호출, `syncChanges` cursor 저장 (android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepositoryTest.kt)
- [x] T023 [P] [US1] `FeedbackAiSource` 테스트(009 `AiFeedbackSource` 구현): 동의 run은 `WAITING`으로 시작하고 진입 시각을 한 번만 남김, 진입 8초 안에 `Ready`면 `READY`·`markShownOnResult` 1회, 8초가 지나면 `EXPIRED`(접힘), 다시 열면 `shownOnResultAt`이 있는 run만 `READY`, `Empty`는 `EXPIRED`, 무효 측정은 `HIDDEN`. 009가 AI 자리를 직접 그리므로 화면 높이 검사는 009 몫이다(다른 spec 연동) (android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/FeedbackAiSourceTest.kt)

### Implementation for User Story 1

- [x] T024 [US1] `FeedbackInputAssembler` 구현: research R3 산출 규칙(`stageRunOrdinal`, 케이던스 앞·뒤 1/3, 완주 1km GAP 구간, 시각 offset 변환, 워치 모드에서만 심박 값). 001 계약 1.1.0의 `Report.improvement`(종류·근거 숫자), `Tracking.fatigueEvaluation`(디커플링·과강도 누적), `Tracking.intervalSummary`(인터벌 run만), `CheckIn.painAreas`를 읽고, 선택 필드가 null이면 대응 입력도 null(근거는 빈 객체)로 둔다 (server/src/main/java/com/learnrun/feedback/input/FeedbackInputAssembler.java)
- [x] T025 [P] [US1] 프롬프트 템플릿 `feedback-v1`(코치 이름·해요체·1~2문장·각 60자·입력 숫자만·원인/질환 금지·고칠 점/추천 방향, JSON `{sentences, nextAction}` 응답 요구) 작성 (server/src/main/resources/feedback/prompts/feedback-v1/)
- [x] T026 [US1] `PromptTemplateRegistry` 구현: 활성 `promptVersion`으로 `RenderedPrompt` 렌더링, 요청 행에 `promptVersion`·`inputItemsVersion`·`validatorVersion`·`coachRulesVersion` 기록 (server/src/main/java/com/learnrun/feedback/prompt/PromptTemplateRegistry.java)
- [x] T027 [P] [US1] 행동 충돌표 `action-lexicon-v1.json` 작성: 문장 표현 충돌표(추천 MAINTENANCE·NONE·CHALLENGE, 고칠 점 FATIGUE·FAST·SLOW·VARIATION)와 research R6의 `nextActionConflicts`(추천 MAINTENANCE·NONE→`CHALLENGE`, 추천 CHALLENGE→`REST`·`MAINTENANCE`, 추천 null→`CHALLENGE`, 고칠 점 SLOW→`SLOW_DOWN`)를 따로 둔다. enum 철자는 009 plan과 맞춤 (server/src/main/resources/feedback/action-lexicon-v1.json)
- [x] T028 [US1] `FeedbackOutputValidator` 파이프라인과 형식(`FORMAT`, `nextAction` enum 확인)·개수(빈 문장 제외 0개 `EMPTY`, 3개 이상 `TOO_MANY`)·숫자 일치(`NUMBER_MISMATCH`, 허용 숫자 집합)·행동 일치(`ACTION_MISMATCH`, 표현 표와 `nextAction` 표 둘 다) 검사 구현 (server/src/main/java/com/learnrun/feedback/validation/)
- [x] T029 [US1] `FeedbackTrigger` 구현: 001 `RunAreaApplied(REPORT)`를 커밋 뒤(`AFTER_COMMIT`, 001 이벤트 규칙) 받아 새 트랜잭션에서 요청 행과 결과 행을 만든다. `ConsentGate` 통과 시 `PENDING`(아니면 `NO_CONSENT`), 생성 중지면 `PAUSED`. 같은 runId는 unique로 한 번만. 커밋과 이벤트 사이에 서버가 멈춰 행이 빠지면 앱의 `POST .../feedback` 보강이 같은 경로로 만든다. 측정 run은 `MeasurementResult`가 생길 때까지 worker가 집지 않고, 무효면 worker가 행을 지운다 (server/src/main/java/com/learnrun/feedback/application/FeedbackTrigger.java)
- [x] T073 [P] [US1] 동의 문구 반영 대기 가드 테스트: `input-items-v1.json`의 `pendingConsentUpdate`에 항목이 있고 provider가 `gms`면 기동 때 `generationEnabled=false`·`reason=INPUT_ITEMS_PENDING_CONSENT`, 그 상태에서 만든 요청은 외부 호출 0·`PAUSED`. provider가 `fake`이거나 `pendingConsentUpdate`가 비면 막지 않음 (server/src/test/java/com/learnrun/feedback/application/InputItemsPendingConsentGuardTest.java)
- [x] T074 [US1] `InputItemsPendingConsentGuard` 구현과 worker 호출 직전 같은 조건 확인. provider 선택 단계의 같은 검사(`FeedbackProviderConfig.choose`, T010 수정)는 이미 있다. 001 동의 문구에 없는 항목(인터벌)이 든 입력을 외부로 보내지 않는다(spec FR-008, research R4). T073 통과 (server/src/main/java/com/learnrun/feedback/application/InputItemsPendingConsentGuard.java)
- [x] T030 [US1] `FeedbackWorker` 기본 흐름 구현: after-commit 즉시 실행 + 1초 poller, `FOR UPDATE SKIP LOCKED`·lease 60초, 호출 직전 `ConsentGate` 재확인, 계정별 `createdAt` 순 처리, 검사 통과 시 `feedback_results`에 `GENERATED`·`displayOnResult`(latency ≤ 8초) 저장 (server/src/main/java/com/learnrun/feedback/application/FeedbackWorker.java)
- [x] T031 [US1] `GET /me/runs/{runId}/feedback`, `POST /me/runs/{runId}/feedback`(멱등 보강), `GET /me/feedback?cursor` 구현. 응답에 입력 요약을 넣지 않는다 (server/src/main/java/com/learnrun/feedback/api/FeedbackController.java)
- [x] T032 [US1] `DefaultFeedbackRepository` 구현: Room 결과를 `FeedbackView`로 변환, report 반영 후 상태 미수신일 때만 `request`, `syncChanges`는 001 `SyncCoordinator.observeStatus()`의 `lastSucceededAt`이 바뀔 때 이어서 부른다(001 `SyncCoordinatorImpl`은 고치지 않는다) (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepository.kt)
- [x] T033 [US1] `FeedbackPoller` 구현: 결과 화면이 보이는 동안 1초 간격 조회, 최종 상태·`resultOpenedAt+8초`·화면 이탈 중 먼저 오는 조건에서 종료 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackPoller.kt)
- [x] T034 [US1] `FeedbackAiSource` 구현(009 `AiFeedbackSource`): 결과 화면 진입 때 `markResultOpened`로 처음 진입 시각을 받고 polling 시작, `resultOpenedAt+8초` 안에 받은 `Ready`만 `READY`로 내고 `markShownOnResult` 호출, 8초가 지나면 `EXPIRED`로 접고 polling 중단, 다시 열면 `shownOnResultAt`이 있는 run만 `READY`. 화면은 009 `AiFeedbackSlotSection`이 그린다 (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/FeedbackAiSource.kt)
- [x] T035 [P] [US1] `AiFeedbackDetailSection` 구현: `Ready`면 문장만 표시, 재열람으로 요청하지 않음 (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/AiFeedbackDetailSection.kt)
- [x] T036 [US1] 009 결과 화면에 `FeedbackAiSource`를 끼운다: 009 `ResultScreenModule`의 `AiFeedbackSource.Hidden` 기본값을 빼고(009 주석이 010 구현으로 바꾸라고 정함) `feature/feedback` Hilt 모듈이 binding을 내며 app이 `:feature:feedback`을 의존한다. 011 기록 상세도 `RecordsReadRepositoryImpl`에서 `FeedbackRepository.observe`를 받아 자체 `FeedbackContent`로 표시한다 (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/di/FeedbackModule.kt)

**Checkpoint**: 동의 사용자의 정상 응답 경로가 서버·앱 양쪽에서 동작한다

---

## Phase 4: User Story 2 - 늦거나 실패하면 조용히 넘어간다 (Priority: P1) (S15P31E104-212)

**Goal**: 시간 초과·오류·검사 탈락·offline에서도 결과 화면은 그대로 동작하고 AI 자리만 비운다. 상태와 사유는 저장한다.

**Independent Test**: fake provider를 `SLOW(12000)`, `ERROR` 두 번, `SLOW(25000)` 두 번, 61자·질환 원인·빈 응답·영어 응답으로 두고 결과 화면 다른 항목이 정상이며 상태·사유가 기대대로 저장되면 통과(quickstart 8~13).

### Tests for User Story 2 ⚠️

- [x] T037 [P] [US2] worker 재시도·시간 초과 테스트: 5xx 두 번→`FAILED`·`attempts=2`, 5xx 후 OK→`GENERATED`, 네트워크 오류 후 OK→`GENERATED`, 25초 지연 두 번→`TIMED_OUT`, 12초 지연→`GENERATED`·보조 지표 `displayOnResult=false`, 429 `Retry-After`, 4xx 재시도 없음, 검사 탈락 재시도 없음, 3번째 호출 없음 (server/src/test/java/com/learnrun/feedback/application/FeedbackWorkerRetryTest.java)
- [x] T038 [P] [US2] lease 복구 통합 테스트: `REQUESTING` 행의 lease가 지나면 실패 1회로 세고 재시도 규칙 적용, 두 번째 시도였으면 `FAILED`·`LEASE_EXPIRED`, lease가 남은 행은 같은 계정 다음 요청을 막음. 다른 feedback 통합 테스트처럼 embedded PostgreSQL로 돌린다(Docker 없이) (server/src/test/java/com/learnrun/feedback/application/FeedbackWorkerLeaseIntegrationTest.java)
- [x] T039 [P] [US2] 길이·언어·코치 규칙·통증 원인 검사 표본 테스트: 61자 `TOO_LONG`, "무릎 염증 때문에" `COACH_RULE` 또는 `PAIN_CAUSE`, 빈 응답 `EMPTY`, "Great job!" `NOT_KOREAN`, `km`·`bpm`·`GAP` 허용 (server/src/test/java/com/learnrun/feedback/validation/RuleValidatorTest.java)
- [x] T040 [P] [US2] `FeedbackPoller` 테스트: run 미반영이면 polling하지 않고 sync ack 뒤 시작, `resultOpenedAt+8초`에 종료, 진입 8초 뒤 도착한 `GENERATED`는 결과 화면에 그리지 않음(서버 반영이 늦은 경우 포함) (android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/FeedbackPollerTest.kt)
- [x] T041 [P] [US2] AI 자리 접힘 상태 테스트: `FAILED`·`TIMED_OUT`·`REJECTED`·`PAUSED`·`HIDDEN`과 진입 8초 경과 시 문장 없는 `EXPIRED`로 접힘(009 `AiFeedbackSlotSection`은 이 상태에서 아무것도 그리지 않아 오류 문구가 없다), 처음부터 실패 상태면 polling하지 않음. 009가 AI 자리를 그리므로 고정 높이 로딩 표시·아래 항목 y 좌표 유지는 009 화면 테스트 몫이다(다른 spec 연동) (android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/AiFeedbackSlotEmptyStateTest.kt)

### Implementation for User Story 2

- [x] T042 [US2] `FeedbackWorker`에 재시도·deadline 추가: 시도별 hard timeout 20초, 재시도 대상은 spec FR-015대로 timeout·네트워크·5xx·429뿐(4xx·검사 탈락 제외), `nextAttemptAt`, lease 만료 복구, 최종 `TIMED_OUT`/`FAILED`와 `failureReason`, `latencyMs`로 보조 지표 `displayOnResult` 결정 (server/src/main/java/com/learnrun/feedback/application/FeedbackWorker.java)
- [x] T043 [US2] 길이(NFC·code point 60자)·언어(한글 비율 0.6)·코치 규칙(001 `CoachPhraseRuleChecker`, `shared/coach/coach-rules.json`)·통증 원인 lexicon 검사를 validator 파이프라인에 추가. 검사 탈락은 재시도하지 않는다 (server/src/main/java/com/learnrun/feedback/validation/)
- [x] T044 [US2] 로그 redaction 적용: worker·provider 로그는 `requestId`·attempt·outcome·latency·HTTP status만 남기고 입력·응답 본문은 `rawResponse` 컬럼에만 저장 (server/src/main/java/com/learnrun/feedback/application/FeedbackLogging.java)
- [x] T045 [US2] 앱 자리 처리: `Empty` 상태와 진입 8초 경과는 오류 메시지 없이 자리 접힘, run 미반영 시 polling 대신 `SyncCoordinator` ack 대기 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepository.kt)

**Checkpoint**: 외부 서비스가 느리거나 실패해도 결과 화면은 정상이다

---

## Phase 5: User Story 3 - 동의를 철회하면 아무것도 보내지 않는다 (Priority: P2) (S15P31E104-213)

**Goal**: 철회·문구 버전 변경 후 재동의 전 사용자의 run은 요청을 만들지 않고, 결과 화면에 동의 안내 한 줄을 보여 준다. 재동의 뒤 시작한 run부터 다시 만든다.

**Independent Test**: `CONSENT_WITHDRAWN`·`CONSENT_VERSION_CHANGED`·`RECONSENTED` 계정과 대기 중 철회 상황에서 fake 호출 수와 화면 표시가 상태대로이고, 철회한 계정의 운영 기록이 정리되면 통과(quickstart 18~21, 31).

### Tests for User Story 3 ⚠️

- [x] T046 [P] [US3] 동의 시나리오 통합 테스트(embedded PostgreSQL): 철회 뒤 run `NO_CONSENT`·호출 0·철회 전 문장 유지, 문구 버전 변경 후 재동의 전 `NO_CONSENT`, 재동의 뒤 시작한 run만 생성·소급 0. 요청 생성 후 철회하면 호출 직전 재확인에서 `NO_CONSENT`, 호출 중 철회되면 응답이 와도 본문 없이 `NO_CONSENT` (server/src/test/java/com/learnrun/feedback/application/FeedbackConsentIntegrationTest.java)
- [x] T047 [P] [US3] `DefaultFeedbackRepository` 동의 테스트: snapshot `aiConsentId` null 또는 로컬 동의가 `GRANTED`가 아니면 서버 응답 전에도 `ConsentOff` (android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/FeedbackConsentViewTest.kt)
- [x] T048 [P] [US3] `AiFeedbackConsentNotice` Compose UI test: 문장 대신 "설정에서 AI 피드백을 켤 수 있어요" 한 줄과 설정 링크, 링크를 누르면 동의 설정 이동 콜백. AI 자리 높이 유지는 009가 그리므로 009 몫(다른 spec 연동) (android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/AiFeedbackSlotConsentTest.kt)

### Implementation for User Story 3

- [x] T049 [US3] `observe`에 로컬 동의 상태와 run 시작 snapshot `aiConsentId`를 합쳐 `ConsentOff`를 내보내도록 구현 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepository.kt)
- [x] T050 [US3] 동의 안내 컴포넌트 `AiFeedbackConsentNotice`(안내 한 줄과 설정 > 개인정보·동의 이동 링크) 추가. AI 자리는 009 `AiFeedbackSlotSection`이 그리므로 009가 `ConsentOff`일 때 이 컴포넌트를 쓰도록 연결한다(다른 spec 연동) (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/AiFeedbackConsentNotice.kt)
- [x] T051 [US3] `FakeFeedbackApi`에 `CONSENT_WITHDRAWN`·`CONSENT_VERSION_CHANGED`·`RECONSENTED` 시나리오별 `NO_CONSENT` 응답 추가 (android/core/data/src/fake/kotlin/com/learnrun/core/data/feedback/FakeFeedbackApi.kt, T017과 같은 위치)
- [x] T071 [P] [US3] 철회 정리 통합 테스트(embedded PostgreSQL): `AI_FEEDBACK` 철회 뒤 철회한 동의 행(`consentId`)에 묶인 요청의 `inputSummary`·`rawResponse`·`validation`·표본 링크와 표본 항목 `inputSummary`가 null/삭제되고 `purgeReason=CONSENT_WITHDRAWN`, `feedback_results` 문장·상태 유지, 다른 계정 행 그대로, 재동의해도 되살리지 않음, 재동의 뒤 새 동의 행으로 만든 요청은 지우지 않음, 이미 `RETENTION`으로 정리된 행의 사유는 그대로, 철회 순간 호출 중이던 요청은 응답이 와도 본문을 저장하지 않고 `NO_CONSENT`(T046에서 확인), 이벤트 없이도 매시 job이 같은 결과(spec US3-5, SC-008) (server/src/test/java/com/learnrun/feedback/retention/FeedbackConsentPurgeIntegrationTest.java)
- [x] T072 [US3] `FeedbackPurgeService` 철회 정리 구현: 001 `ConsentWithdrawn` 이벤트(커밋 뒤)를 받아 그 `consentId`에 묶인 요청 중 민감 컬럼이 남은 행을 정리하고, 이벤트를 놓친 경우를 위해 매시 `FeedbackRetentionJob`이 같은 조건으로 다시 훑는다. `purgedAt`·`purgeReason`은 처음 값 유지. worker는 응답 저장 직전 `ConsentGate`를 다시 확인한다. 미정리 철회 요청 수·가장 오래된 철회 시각 지표를 남긴다(서버에 Micrometer가 없어 `FeedbackPurgeService.withdrawnBacklog()`와 매시 job 로그 한 줄로 둔다). T071 통과 (server/src/main/java/com/learnrun/feedback/retention/)

**Checkpoint**: 동의 상태별 요청 차단과 화면 안내가 동작한다

---

## Phase 6: User Story 4 - 운영자가 문장 품질을 점검할 수 있다 (Priority: P3) (S15P31E104-214)

**Goal**: 운영자가 계정 식별자 없이 표본을 뽑아 판정하고, 문제 문장을 감추고, 장애 때 생성을 멈출 수 있다. 피드백마다 판정 기준 버전을 남기고, 90일이 지나면 운영 기록을 지운다.

**Independent Test**: 피드백 10건 생성 후 표본 추출 응답에 userId·runId·날짜가 없고, 판정·감춤이 앱에 반영되며, 일시 중지 중 run은 `PAUSED`, 91일 지난 행의 입력 요약이 지워지면 통과(quickstart 23~27, 29).

### Tests for User Story 4 ⚠️

- [x] T052 [P] [US4] 운영자 API 통합 테스트: 운영자 세션이 없거나 앱 토큰이면 016 계약에 따라 401 `OPERATOR_UNAUTHENTICATED`, 표본 응답에 `reviewItemId`만 있고 userId·runId·날짜 없음, `UNSUITABLE`+hide 시 결과 `HIDDEN`·`hiddenAt`. 판정·감춤 이력 저장과 실패 시 롤백, 잠긴 요청의 추출 제외 검증 (server/src/test/java/com/learnrun/feedback/admin/FeedbackAdminIntegrationTest.java)
- [x] T053 [P] [US4] 일시 중지 테스트: `generationEnabled=false`면 trigger·worker 모두 `PAUSED`·호출 0, 재개 뒤에도 그 행은 `PAUSED`, 기동 시 동의 문구 버전과 `input-items-v1.json` 버전이 다르면 `INPUT_ITEMS_VERSION_MISMATCH`로 중지 (server/src/test/java/com/learnrun/feedback/admin/FeedbackPauseIntegrationTest.java)
- [x] T054 [P] [US4] `FeedbackRetentionJob` 테스트: 91일 지난 행의 `inputSummary`·`rawResponse`·`validation`·표본 링크가 null/삭제되고 `purgeReason=RETENTION`, `feedback_results.sentences`는 유지. 잠긴 요청의 건너뛰기·재시도와 배치별 commit·부분 실패 경계 검증 (server/src/test/java/com/learnrun/feedback/retention/FeedbackRetentionJobTest.java, FeedbackPurgeBatchTest.java)
- [x] T055 [P] [US4] FR-021 저장 필드 embedded PostgreSQL 테스트: `GENERATED`·`FAILED`·`REJECTED`·`TIMED_OUT` 요청에 `inputSummary`·`latencyMs`·`status`와 판정 기준 버전 `promptVersion`·`inputItemsVersion`·`validatorVersion`·`coachRulesVersion`을 남긴다. 성공은 문장이 있고 `failureReason=null`, 나머지는 문장이 비고 실패 사유가 있다. 새 템플릿으로 처리하는 이전 배포의 대기 요청도 실제 사용한 버전을 담는다 (server/src/test/java/com/learnrun/feedback/application/FeedbackStoredVersionsIntegrationTest.java)
- [x] T056 [P] [US4] 앱 `HIDDEN` 처리 테스트: `FakeFeedbackApi` 감춤 시나리오에서 `HIDDEN` 수신 시 Room `sentences`가 비고 `Empty(HIDDEN)`을 내보내며, 결과 화면·011 상세 모두 빈 자리 (android/core/data/src/testFake/kotlin/com/learnrun/core/data/feedback/FeedbackHiddenTest.kt, android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/AiFeedbackSlotEmptyStateTest.kt, 009 ResultSectionsTest, 011 RecordsListDetailTest)

### Implementation for User Story 4

- [x] T057 [US4] 운영자 인증: 016 운영자 JWT(tailnet 신원, 016 research R2)·`learnrun.operator.logins`(016 T054)·`ROLE_OPERATOR`를 재사용해 `/api/v1/admin/feedback/**` 보호. 010 전용 인증 설정은 두지 않는다. 앱 access token은 401로 거부한다 (server/src/main/java/com/learnrun/admin/auth/AdminSecurityConfig.java, OperatorAuthorityIntegrationTest.java)
- [x] T058 [US4] `GET`·`PUT /admin/feedback/settings`와 `feedback_settings_history` 기록, trigger·worker의 `PAUSED` 처리 구현 (server/src/main/java/com/learnrun/feedback/admin/FeedbackSettingsController.java)
- [x] T059 [US4] 기동 시 `input-items-v1.json`의 동의 문구 버전과 현재 effective 동의 문서 버전을 비교해 다르면 생성 중지·경고. 공통 `InputItemsVersionPolicy`를 사용하고, 재개는 `FeedbackSettingsService`에서 설정 행을 잠근 뒤 검사한다. 서비스 직접 호출과 worker 호출 직전에도 버전 불일치를 우회하지 못하게 한다 (server/src/main/java/com/learnrun/feedback/application/InputItemsVersionGuard.java, FeedbackSettingsService.java)
- [x] T060 [US4] `POST /admin/feedback/samples`(기간 내 무작위 추출, 추출 시점 값 복사, `reviewerSubjectHash`)와 `PUT /admin/feedback/review-items/{id}`(판정·감춤) 구현. V35로 표본 메타데이터와 판정·감춤 수행자 해시 이력을 보존하고 잠긴 요청은 추출에서 제외한다 (server/src/main/java/com/learnrun/feedback/admin/FeedbackReviewController.java)
- [x] T061 [US4] `FeedbackRetentionJob`에 90일 정리 추가(T072의 매시 실행·`FeedbackPurgeService` 재사용): 90일 지난 요청의 입력 요약·응답 원문·검사 상세·표본 링크 정리, `purgedAt`·`purgeReason=RETENTION` 기록. 최대 200건씩 별도 트랜잭션으로 커밋하고 잠긴 행은 다음 실행에 재시도한다. 호출 중 정리가 겹쳐도 worker가 민감 컬럼을 다시 채우지 않는다 (server/src/main/java/com/learnrun/feedback/retention/FeedbackRetentionJob.java)
- [x] T062 [US4] 앱 `HIDDEN` 처리 구현: 증분 조회·polling에서 `HIDDEN`을 받으면 Room `sentences`를 지우고 `Empty(HIDDEN)`으로 변환해 결과 화면·011 상세 모두 빈 자리로 바꾼다. 조회·보강 요청·증분 동기화의 응답이 뒤집혀도 서버 revision 비교와 저장을 한 트랜잭션에서 처리해 과거 응답과 감춤 해제를 막는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepository.kt, FeedbackDao.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/FeedbackResultOrderingTest.kt)

**Checkpoint**: 운영 점검·감춤·일시 중지·버전 기록·보관 정리가 동작한다

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-215)

**Purpose**: SC-001·SC-007 측정, GMS adapter(플래그 뒤), 탈퇴 연동, 전체 검증

- [x] T063 [P] 반응 서버 통합 테스트: 필드별 첫 non-null 유지, `resultOpenedAt`은 상태와 관계없이 저장, 요청 행이 없으면 409 `FEEDBACK_NOT_READY`, `GENERATED`가 아닌데 `shownOnResultAt`·`helpfulAt`이면 422 `NOT_GENERATED`, `shownOnResultAt` 없이 `helpfulAt`만 오면 422 `NOT_SHOWN_ON_RESULT` (server/src/test/java/com/learnrun/feedback/api/FeedbackReactionIntegrationTest.java)
- [x] T064 [P] 앱 반응 테스트: 결과 화면 진입 때 `markResultOpened` 1회(`ConsentOff`·`NOT_APPLICABLE`이면 0회), 문장 첫 노출 때 `markShownOnResult` 1회, 버튼 두 번 눌러도 `helpfulAt` 하나, 각 mutation이 outbox에 쌓임, 011 상세에서는 반응을 만들지 않음 (android/feature/feedback/src/test/kotlin/com/learnrun/feature/feedback/FeedbackReactionTest.kt)
- [x] T065 "도움이 됐어요" 반응 서버 구현: `PUT /me/runs/{runId}/feedback/reaction` 필드별 첫 non-null 유지와 T063의 409·422 규칙 (server/src/main/java/com/learnrun/feedback/api/FeedbackReactionController.java)
- [x] T066 앱 반응 구현: AI 자리 진입 때 `markResultOpened`, 결과 화면 첫 노출 때 `markShownOnResult`, 버튼 누르면 `markHelpful`, 001 outbox로 전송, 두 번 눌러도 값 하나. 기존 009 `ResultViewModel`·AI 카드와 010 `FeedbackAiSource`·`FeedbackReactionMutation`을 연결한다 (android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt, android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/FeedbackAiSource.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackReactionMutation.kt)
- [x] T067 `GmsFeedbackProvider` 구현: chat completion 형태(system·user 메시지, temperature 0.3, 최대 출력 200 토큰 초안), 동시 실행 2·초당 1회 limiter, credential은 환경 변수에서만 읽음. `feedback.provider=gms`와 설정이 모두 채워졌을 때만 켜지며 모델·endpoint·rate limit·보관 정책 확인 전까지 운영 설정에서 끈 상태로 둔다. T008 계약 테스트를 MockWebServer로 통과 (server/src/main/java/com/learnrun/feedback/adapter/gms/GmsFeedbackProvider.java)
- [x] T068 [P] 001 탈퇴 절차에 `feedback_*` 테이블과 Room `feedback_results`·`feedback_reactions` 삭제 포함. 서버는 `AccountPurgeJob`·FK cascade, 앱은 `UserDatabaseProvider.delete`로 기존 계정별 DB 삭제를 사용한다. 별도 handler는 중복 추가하지 않는다 (server/src/test/java/com/learnrun/feedback/FeedbackAccountDeletionIntegrationTest.java, android/core/data/src/test/kotlin/com/learnrun/core/data/feedback/FeedbackAccountStorageTest.kt)
- [x] T069 [P] 지표 조회 SQL 작성: SC-001 결과 화면 진입부터 문장 표시까지(`shownOnResultAt - resultOpenedAt ≤ 8초`) 비율과 보조 지표(서버 기준 `displayOnResult` 비율, 서버 반영 지연), SC-004 `UNSUITABLE` 비율, SC-007 `helpfulAt`/`shownOnResultAt` (server/src/main/resources/feedback/metrics.sql)
- [x] T070 quickstart 1~29 시나리오를 fake provider로 실행하고 시나리오별 결과·확인 일시·실패 원인을 결과 기록 파일로 남긴다 (specs/010-ai-feedback/verification.md)
- [x] T075 T070에서 실제 러닝·기기 상태가 필요해 남긴 quickstart 12번(비행기 모드로 종료 뒤 복구), 22번(무효 측정에서 요청 행·AI 자리 없음), 28번(결과 화면 "도움이 됐어요" 버튼으로 보낸 `helpfulAt` 왕복·두 번 눌러도 값 하나)을 기기와 로컬 서버로 확인해 결과 기록 파일에 남긴다. 종료 뒤 sync 요청 누락 수정 뒤 진행 (specs/010-ai-feedback/verification.md) (S15P31E104-356)
- [x] T076 spec Clarifications 2026-10-30 결정(측정 run은 결과 화면 8초·반응·polling 없이 011 상세에서만, 무효 측정은 기기 측정 결과로 `NOT_APPLICABLE`, 반응 409 행 단위 대기·폐기, polling 시작 조건, GMS Responses API)을 spec·plan·research R7·R9·R10·R13·data-model·contracts에 반영 (T067·T034 변경) (specs/010-ai-feedback/) (S15P31E104-356)
- [x] T077 `GmsFeedbackProvider`를 OpenAI Responses API 형식으로 바꾼다: `POST {base-url}`에 `model`·`instructions`(system)·`input`(user)·`max_output_tokens`, 응답 `output[].content[]`의 `output_text`를 이어 붙여 파싱. 계약·HTTP 테스트를 Responses 응답으로 바꿔 통과 (T067 변경) (server/src/main/java/com/learnrun/feedback/adapter/gms/GmsFeedbackProvider.java, server/src/test/java/com/learnrun/feedback/adapter/gms/) (S15P31E104-356)
- [x] T078 GMS endpoint 기본값을 전체 주소 `https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses`로 바꾸고, `infra/dev-server/server.env.example`에 `LEARNRUN_FEEDBACK_PROVIDER=gms`·`LEARNRUN_FEEDBACK_GMS_MODEL=gpt-6-luna`·`LEARNRUN_FEEDBACK_GMS_API_KEY=` 안내 주석을 둔다 (T067 변경) (server/src/main/resources/application.yml, server/src/main/java/com/learnrun/feedback/FeedbackProperties.java, infra/dev-server/server.env.example) (S15P31E104-356)
- [x] T079 001 outbox에 등록 종류의 행 단위 대기를 더한다: `RegisteredMutation.deferredErrorCodes`에 든 오류 코드는 그 행만 `PENDING`·행 `nextAttemptAt`로 늦추고 계정 전체 backoff·전송 중단을 만들지 않으며 `maxDeferredAttempts`를 넘으면 행을 지운다. `isObsolete`가 true인 행은 보내지 않고 지운다. 반응은 `FEEDBACK_NOT_READY`를 등록하고 409 → RETRY 특례를 뺀다. 001 data-model 16절에 규칙을 적는다(다른 spec 연동) (T066 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/RegisteredMutation.kt, SyncCoordinatorImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/FeedbackReactionMutation.kt, specs/001-foundation/data-model.md) (S15P31E104-356)
- [x] T080 run ack의 `SYNCED` 판정에서 run 영역이 아닌 outbox 행(010 반응)을 빼고, 그 때문에 `PENDING`에 묶인 run을 전송 시작 때 `SYNCED`로 되돌려 결과 화면 polling(`FeedbackPoller`)과 반응 `isReady`가 시작되게 한다 (T033·T045 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/RunDao.kt) (S15P31E104-356)
- [x] T081 측정 run 처리: `FeedbackRepository.opensOnResultScreen`을 더해 측정 run은 `FeedbackAiSource`가 진입·노출 반응과 polling 없이 `HIDDEN`을 내고, 기기 측정 결과가 무효면 `observe`가 `Empty(NOT_APPLICABLE)`을 내며, 무효 측정 run의 남은 반응 행은 `isObsolete`로 지운다 (T034·T049 변경) (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/FeedbackAiSource.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/) (S15P31E104-356)
- [x] T082 `RunDao.markSyncedWithoutRunOutbox` 경계 DAO 테스트: 등록 종류 행만 남은 PENDING run 복구, run 영역 행이 남은 run·outbox 행이 없는 run·전송 보류(`run_upload_holds`)로 영역 행을 남긴 run·PENDING이 아닌 run은 그대로. 조건을 하나씩 뺀 쿼리를 테스트가 잡는지 확인 (T080 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/db/RunSyncRepairDaoTest.kt) (S15P31E104-356)
- [x] T083 spec Clarifications 2026-10-30(결과 화면 표시 한도 8초 → 15초, 늦게 생성된 피드백을 011 상세 진입·동기화 때 다시 받기)을 spec·plan·research R7·R9·R14·data-model·contracts·quickstart, 009 screen-slots, docs/architecture에 반영 (T034·T032 변경) (specs/010-ai-feedback/) (S15P31E104-356)
- [x] T084 결과 화면 표시 한도를 15초로 바꾼다: `FeedbackAiSource.RESULT_DISPLAY_LIMIT`, 앱 테스트, 서버 보조 지표 `feedback.display-deadline`(15s)과 SC-001 지표 SQL·테스트 (T034·T069 변경) (android/feature/feedback/src/main/kotlin/com/learnrun/feature/feedback/FeedbackAiSource.kt, server/src/main/resources/feedback/metrics.sql, server/src/main/resources/application.yml) (S15P31E104-356)
- [x] T085 늦게 생성된 피드백 다시 받기: `FeedbackRepository.refreshPending`을 더해 011 상세를 열 때 결과가 없거나 진행 중인 run을 한 번 조회하고, `syncChanges` 뒤 끝난 지 24시간 안의 최근 3개 run을 같은 규칙(같은 run 30초 안 재조회 없음)으로 받는다 (T032 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/feedback/DefaultFeedbackRepository.kt, FeedbackDao.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt) (S15P31E104-356)
- [x] T123 "도움이 됐어요" 버튼 삭제(2026-11-17)를 010·009·018 문서에 반영하고 010 SC-007을 폐기한다. 반응 저장소·서버 API는 그대로 둔다 (T066 변경) (specs/010-ai-feedback/, specs/009-run-result-report/, specs/018-ai-report/) (S15P31E104-660)
- [ ] T124 결과 화면·기록 상세 코치 한마디의 "도움이 됐어요" 버튼과 높이 예약용 버튼, 버튼 전용 콜백·저장 실패 안내·문자열, 공용 AI 패널 미리보기의 버튼을 지우고 관련 테스트를 맞춘다 (T066 변경) (android/feature/report/src/main/kotlin/com/learnrun/feature/report/, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunAiReportPanel.kt) (S15P31E104-660)

---

## Dependencies & Execution Order

### Phase Dependencies

- **001 Setup·Foundational**: 010 Setup 전에 끝나야 한다. 001 동의 이력·run sync·`CoachPhraseRuleChecker`·`SampleRunGenerator`·outbox와 `FeedbackProvider` port 선언을 쓴다.
- **Setup(Phase 1)** → **Foundational(Phase 2)** → User Story phase들
- **US1(Phase 3)**: Foundational 뒤. MVP
- **US2(Phase 4)**: US1의 worker·validator·`AiFeedbackSlot`을 확장하므로 US1 뒤
- **US3(Phase 5)**: Foundational의 `ConsentGate`만 있으면 서버 테스트는 독립. 앱 표시는 US1의 `AiFeedbackSlot` 뒤
- **US4(Phase 6)**: Foundational 뒤 서버 쪽은 독립. T056·T062는 US1의 `DefaultFeedbackRepository`(T032) 뒤
- **Polish(Phase 7)**: 원하는 User Story가 끝난 뒤. T063·T064 테스트를 T065·T066 구현보다 먼저 쓴다. T067은 GMS 확인 항목과 무관하게 코드는 만들 수 있으나 켜는 것은 확인 뒤

### 다른 spec 의존

- 009 결과 화면, 011 기록 상세, 008 피로 판정 요약: 화면 연결과 값 읽기는 fake·`SampleRunGenerator`로 먼저 검증하고 실제 연동은 T036에서 한다.
- **001 계약 1.1.0 사용 항목**
  - `FeedbackProvider` port 선언(시그니처는 contracts/feedback-provider.md, 구현·fake·`ConsentGate`·`feedback.provider`는 010): T008~T010, T013, T067
  - `Report.improvement`(009가 씀), `Tracking.fatigueEvaluation`(008이 씀), `CheckIn.painAreas`(005가 씀): T018, T024
  - 운영자 인증(`ROLE_OPERATOR`)은 016의 독립 운영자 세션과 허용 목록(016 research R2, tailnet 신원)을 재사용한다. 010 전용 인증 체인은 두지 않는다: T057
  - `Tracking.intervalSummary`(007이 씀): T006, T018, T024. clarify(2026-10-22)로 인터벌 run 입력에 넣는다.

### 다른 spec 연동(통합 때 확인할 것)

010만 고치고 다른 spec 파일은 건드리지 않았다. 아래는 통합할 때 해당 spec 담당과 맞춰야 하는 항목이다.

- **001 동의 문구 버전(인터벌 항목)**: clarify(2026-10-22)로 인터벌 결과(빠른 구간 평균 달성률·통과·계획/끝낸 구간 수·완료)를 입력에 넣는다. 001 `AI_FEEDBACK` 동의 문구(V5 seed `1.0.0`)에는 이 항목 설명이 없으므로 001이 문구를 고치고 버전을 올려야 한다(spec FR-008, research R4). 그 전까지 `input-items-v1.json`의 `consentTextVersion`은 `1.0.0`으로 두되 항목 파일에 `pendingConsentUpdate`로 표시하고, 운영 환경에서는 001 문구 반영 전에 생성을 켜지 않는다. **반영 완료(S15P31E104-279)**: 001이 V36으로 `AI_FEEDBACK` 1.1.0을 더해 실제 입력 항목을 모두 적었고, 항목 파일을 `1.1.0`으로 올리고 `pendingConsentUpdate`를 지웠다(research R4). 남은 운영 조건은 GMS 보관·국외 처리 확인(research R10)이다.
- **001 Flyway 번호**: 010 tasks 초안의 `V010_1__feedback.sql`은 Flyway가 10.1로 읽어 dev에 이미 있는 V22·V23보다 앞선다. 기존 DB에서는 out-of-order로 검증에 실패하므로 정수 다음 번호(V24)를 쓴다. 여러 spec이 동시에 migration을 추가하면 같은 번호가 겹칠 수 있으니, 번호 배정 규칙(예: spec별 대역)을 001과 정해야 한다.
- **001 동의 철회 이벤트(철회 정리)**: `FeedbackPurgeService`(T072)가 001이 이미 발행하는 `ConsentWithdrawn(userId, consentId, kind, withdrawnAt)`(001 T071·T122)을 받아 그 동의 행에 묶인 요청만 정리하고, 매시 job은 001 `consent_records`의 `withdrawn_at`을 읽어 놓친 것을 다시 훑는다. 001 표를 쓰지는 않는다. 이벤트 발행 시점(커밋 뒤)이 바뀌면 001 담당과 맞춘다.
- **001 탈퇴**: 001 `AccountPurgeJob`은 `users` 행을 지우고 사용자 소유 표를 FK cascade로 지운다. V24의 사용자 소유 표(`feedback_requests`·`feedback_results`·`feedback_reactions`)는 `runs (id, user_id)` 복합 FK cascade로 함께 지워지고, `feedback_review_links`도 요청 삭제로 따라 지워진다(T004 테스트). 계정 식별자가 없는 `feedback_review_items`는 V24 트리거(`feedback_requests_delete_review_items`)가 요청 삭제 직전 함께 지운다(!106 리뷰 반영). 보관·철회 정리는 링크와 항목 입력 요약만 지워 판정 기록은 남긴다.
- **004 migration 테스트**: `StageMigrationEmbeddedPostgresTest`가 V21 뒤 적용 목록을 정확히 `[22, 23]`으로 검사해 V24를 더하자 실패했다. 뒤 spec의 migration이 붙어도 깨지지 않게 앞 두 개만 비교하도록 그 assertion 한 줄만 고쳤다(T004). 004 담당에게 알린다.
- **012 등 다른 spec의 change_log**: 001 `change_log.entity_type` CHECK는 PROFILE·CONSENT·RUN·FOUNDATION만 허용한다. 010은 001 표를 고치지 않고 `feedback_results.change_seq`로 자체 증분 순번을 둔다. 001 cursor 체계에 합치려면 001 CHECK 확장이 필요하다(US1 `listFeedbackChanges` 구현 때 다시 본다).
- **Room DB version**: 010은 처음 Room을 6→7로 올렸지만, dev에 009 U1이 먼저 7(`run_upload_holds`)을 넣어 병합 때 겹쳤다. 009의 7을 그대로 두고 010을 7→8(AutoMigration, `feedback_results`·`feedback_reactions`)로 다시 올렸다. 다른 spec이 같은 시기에 8을 쓰면 나중에 합치는 쪽이 다음 번호로 올린다. `LearnRunDatabaseMigrationTest`(androidTest)는 에뮬레이터가 없어 컴파일만 확인했고, JVM 테스트 `StageMigrationsTest`(004)에 7→8 케이스를 더해 앱 builder로 실제 migration을 확인했다. 이 테스트와 `RunSessionsSchemaTest`(006)는 최종 DB version을 숫자로 검사해 version을 올릴 때마다 함께 고쳐야 한다(009가 6·7로 올릴 때와 같은 방식, T015).
- **007 인터벌 요약 값**: 010은 `tracking.intervalSummary`의 `fastAverageRatio`·`passed`·`finishedWorkSegments`·`plannedWorkSegments`·`completed`를 그대로 읽는다. 007이 종료 시 이 값을 채우지 않으면 인터벌 run 입력이 null로 나간다.
- **009 AI 자리 모델**: 009 U1이 `core/domain/report/slot`에 `AiFeedbackSource`(`observe(runId): Flow<AiFeedbackSlot>`)와 `AiFeedbackSlot`·`AiFeedbackState`를 두고 기본값 `Hidden`을 쓴다. 010 US1(T032·T034)은 `FeedbackRepository`를 이 자리 모델로 바꾸는 구현을 009 결과 화면에 넣는 방식으로 연결한다. 로딩 표시·8초 뒤 접힘 상태가 009 `AiFeedbackState`에 있는지 009 담당과 맞춘다.
- **009 AI 자리 렌더링(S15P31E104-277)**: 009 `AiFeedbackSlotSection`은 `WAITING`·`READY`를 같은 카드로 그린다. 최대 2문장·각 60자와 반응 버튼을 현재 폭·글꼴 배율로 미리 측정해 고정 높이를 확보하며, 문장이 도착해도 아래 항목이 밀리지 않는다(FR-016). 8초 경과·실패 상태에서는 접는다. 미동의 안내 연결은 별도 이슈 S15P31E104-276을 따른다.
- **009 결과 화면 AI 자리**: AI 자리는 기다리는 동안 고정 높이 로딩 표시를 두고, 8초가 지나거나 실패하면 오류 문구 없이 접힌다(spec FR-016). 접힐 때 아래 항목이 한 번 위로 올라오므로 009 화면 배치와 스크린샷 테스트 기준을 맞춘다.
- **001 코치 규칙 검사기(서버)**: research R6 5단계는 001 `CoachPhraseRuleChecker`를 쓰라고 했지만 서버에는 001 규칙 파일 로더(`CoachRules`)만 있고 검사기는 앱(`DefaultCoachPhraseRuleChecker`)에만 있다. 010은 001 코드를 고치지 않고 앱 검사기의 텍스트 규칙(표시명·해요체·금지 표현)을 `feedback/validation/CoachRuleCheck`로 옮겼다(T043). 001이 규칙을 바꾸면 두 구현을 함께 고쳐야 한다. S15P31E104-280에서 서버 공용 검사기를 001이 따로 두지 않고, 두 구현이 공용 사례 `shared/coach/coach-phrase-cases.json`을 함께 통과하는 방식으로 정했다(research R6 결정). 규칙·검사 로직을 바꿀 때는 이 사례를 먼저 늘린다.
- **009 동의 안내 자리(S15P31E104-276)**: `FeedbackView.ConsentOff`는 `FeedbackAiSource`에서 별도 `CONSENT_OFF`로 변환한다. app이 `ResultScreenSlots.aiFeedbackConsentNotice`에 기존 010 `AiFeedbackConsentNotice`와 개인정보·동의 설정 이동을 연결한다(FR-016·FR-018). 미동의 안내는 로딩·완료 카드가 아닌 안내 한 줄과 링크이며, 진입·노출 반응과 polling은 만들지 않는다. 안내는 지금 AI 동의가 꺼져 있을 때만 보이고, 동의를 켜고 돌아오면 자리를 감춘다. 기다리는 중 미동의가 되면 polling을 멈춘다. 무효 측정·운영자 감춤에는 이 안내를 표시하지 않는다.
- **005 통증 부위**: 통증 원인 검사(`pain-cause-lexicon-v1.json`, T043)의 부위 단어는 005 `PainArea`(무릎·발목·발바닥·정강이·종아리·허벅지·허리)를 포함한다. 005가 부위를 늘리면 lexicon도 같이 늘린다.
- **011 기록 상세**: `RecordsReadRepositoryImpl`이 `FeedbackRepository.observe(runId)`를 모아 넘기고, `RecordDetailScreen`의 `FeedbackContent`가 Ready·Waiting·ConsentOff·Empty를 표시한다. `Empty(HIDDEN)`이면 제목과 문장을 그리지 않는다. 별도 컴포넌트를 추가로 끼울 필요는 없으며, 상세는 요청·polling·반응 기록을 하지 않는다. 실제 화면의 Ready→HIDDEN 전환은 `RecordsListDetailTest`로 확인한다.

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 서버 저장·port → 서비스 → API → 앱 repository → Compose 순서다.

---

## Parallel Example: User Story 1

```text
# 테스트 먼저 병렬로
T018 FeedbackInputAssemblerTest
T019 FeedbackInputContractTest
T020 FactAndActionValidatorTest
T021 FeedbackFlowIntegrationTest
T022 DefaultFeedbackRepositoryTest
T023 AiFeedbackSlotTest

# 서로 다른 파일의 리소스·컴포넌트
T025 prompts/feedback-v1
T027 action-lexicon-v1.json
T035 AiFeedbackDetailSection
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다(fake provider·`ConsentGate` 포함).
2. Phase 3 US1을 끝내고 quickstart 1~7, 14~17을 fake provider로 확인한다.
3. US1만으로도 동의 사용자에게 문장이 보이므로 여기서 데모할 수 있다. 실제 GMS 호출은 여전히 꺼져 있다.

### Incremental Delivery

1. US1 → US2(장애 대응)까지가 운영 가능한 최소 범위다.
2. US3로 동의 철회 안내를 더하고, US4로 운영 점검을 더한다.
3. GMS 모델·한도·보관 정책이 확인되면 T067 설정을 채우고 운영 환경에서 켠다.
