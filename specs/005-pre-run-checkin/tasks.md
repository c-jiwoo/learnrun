Epic: S15P31E104-139

# Tasks: 러닝 전 준비 — 체크인·GPS·날씨

**Input**: `specs/005-pre-run-checkin/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 FOUNDATION의 Setup·Foundational phase(모노레포, version catalog, Room DB, 001 계약 1.1.0의 `UserProfile`·`CheckIn`·`RunRecord`·`PermissionState`, `ProfileRepository`·`PermissionStateProvider`·`RunRepository`, `shared/coach/coach-rules.json`·`CoachPhraseRuleChecker`, `LearnRunNavHost`·설정 화면 뼈대, debug 메뉴, 서버 공통 패키지)

**Tests**: plan·quickstart에 정한 순수 규칙 단위 테스트(`GpsReadinessEvaluator`, `WeatherFreshnessPolicy`, `PreRunValidator`, `RunModePolicy`, `PreRunStartRequestFactory`), FakeLocationSource 기반 GPS 상태 전이 테스트, Compose UI test(접힘·펼침·잠금·권한 카드), 서버 WireMock·계약 테스트를 넣는다. SC-002(GPS 잡힘 전 출발 0건)·SC-005(안내 한 번)·SC-007(날씨 실패로 시작이 막힌 사례 0건)은 자동 테스트로 확인한다. 각 phase에서 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶어 스토리마다 따로 구현·검증할 수 있게 했다. 003·004·006·007·013이 없어도 `core/fixtures`의 fake와 004 샘플 시나리오로 검증하고, 실제 연동은 Polish에서 확인한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task만 `[US1]`~`[US5]`를 붙인다
- 경로는 plan.md의 Project Structure를 따른다. 자주 쓰는 루트는 아래와 같다.
  - domain: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/`
  - data: `android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/`, `android/core/data/src/main/kotlin/com/learnrun/core/data/weather/`
  - feature: `android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/`
  - app: `android/app/src/main/kotlin/com/learnrun/app/`
  - server: `server/src/main/java/com/learnrun/weather/`

---

## Phase 1: Setup (S15P31E104-141)

**Purpose**: 005 기능 모듈과 서버 패키지 자리를 만든다. 저장소 전체 초기화는 001이 끝냈다는 전제다.

- [x] T001 `android/feature/prerun` 모듈을 만들고 `android/settings.gradle.kts`에 등록한다. `core:domain`·`core:data`·`core:designsystem` 의존성을 001 convention plugin으로 붙이고 다른 feature 모듈에는 의존하지 않는다(004·003·007 화면 조각은 app 모듈이 slot으로 넣는다) (android/feature/prerun/build.gradle.kts, android/settings.gradle.kts)
- [x] T002 [P] 서버 `weather` 패키지 뼈대와 `learnrun.weather.kma.*` 설정 키(서비스 키는 환경 변수)를 만든다 (server/src/main/java/com/learnrun/weather/, server/src/main/resources/application.yaml)

---

## Phase 2: Foundational (S15P31E104-143)

**Purpose**: 모든 User Story가 기다리는 초안 값, 모델, 준비 상태 저장소, 화면 뼈대와 slot, 다른 spec의 fake

**⚠️ CRITICAL**: T010·T012·T013이 필요한 화면·외부 계약 연동 작업은 이 phase가 끝난 뒤 시작한다. 외부 계약 없이 독립 검증할 수 있는 순수 규칙과 서버 작업은 병렬로 진행할 수 있다.

- [x] T003 초안 값을 `PreRunConfig`에 모은다(GPS 20m·fix 나이 5초·이탈 유예 10초, 60초, 체크인 30분, 날씨 1시간·3시간·10km, 타임아웃 5초) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunConfig.kt)
- [x] T004 [P] `PainArea` 8개 코드와 표시 순서를 만든다. 001 계약 1.1.0 `CheckIn.painAreas: List<String>`에 이 순서로 넣는다(FR-010, research §9) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PainArea.kt)
- [x] T005 [P] 다른 spec 타입 없이 정의할 수 있는 모델 `PreRunDraft`, `GpsStatus`, `RunModeLock`, `WindForecast`를 data-model §1·§3·§4대로 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/model/)
- [x] T006 [P] `PreRunDraftRepository` 테스트를 먼저 쓴다: 사용자당 한 행, 체크인 완료 29분 뒤 유지·31분 뒤 읽을 때 삭제, 체크인 전 draft와 측정 draft는 화면을 떠나면 삭제, 출발·워치 전달 성공 뒤 삭제(FR-009, US1-6) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/PreRunDraftRepositoryTest.kt)
- [x] T007 [P] Room 엔티티·DAO `PreRunDraftEntity`, `WeatherCacheEntity`를 만든다(로컬 전용, 서버 미동기화) (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/room/)
- [x] T008 005 표 Room migration을 작성하고 001 Room database에 엔티티·migration을 등록한다. 계정 잠금은 001 로그아웃 규칙을 따른다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/room/PreRunMigrations.kt)
- [x] T009 `PreRunDraftRepositoryImpl`을 구현한다(Clock 주입, 30분 만료) (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/PreRunDraftRepositoryImpl.kt)
- [x] T010 [P] 다른 spec의 fake를 만든다: 004 `TodayRunPlanReader`(004 샘플 시나리오 사용), 006 `RunSessionController`(받은 요청 기록·결과 지정), 006 `LocationUpdates` 자리에 넣을 `FakeLocationUpdates`(fix 정확도·나이 조작, `availability()` 켜짐·꺼짐). 004 `prepareStart`는 기존 `InMemoryStageRepository`, 013은 기존 `FakeWatchStatusProvider`·`FakeWatchPrepSender`(core/fixtures `watch`)를 쓰고, 003 `AssessmentPlanFactory`·007 `IntervalPlanner`는 순수 object라 fake 없이 실제 구현을 쓴다(prerun-handoff 1.2.0 §2) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/prerun/)
- [x] T011 [P] 005 코치 문구(통증 안내, 강풍 안내, 첫 구간 튐 안내, GPS 찾는 중·잡힘·하늘이 보이는 곳, 방식 잠금 4종, 케이던스 안내, 워치에서 시작, 날씨 실패)를 `PreRunPhrases` 키로 등록하고 `CoachPhraseSources`에 연결한 뒤 `CoachPhraseRuleChecker`를 통과시킨다. `shared/coach/coach-rules.json`은 검사 규칙 원본으로만 사용한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunPhrases.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/CoachPhraseSources.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/PreRunPhrasesTest.kt)
- [x] T012 data-model §2의 `PreRunState`를 004 `TodayRunPlan`·`ResolvedRunTarget`·`RunSelection`(core/domain `stage/model`)으로 정의하고, `PreRunRoute.stage()`·`PreRunRoute.assessment(type)`와 `PreRunScreen`·`PreRunViewModel` 뼈대(섹션 자리, `ObservePreRunState` 골격)를 만든다. 화면은 `selectionPanel`·`intervalSection`·`assessmentGuide` slot을 받는다(prerun-handoff §6) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/model/PreRunState.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunRoute.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)
- [x] T013 app 모듈 `LearnRunNavHost`의 `run-start/stage`·`run-start/assessment/first`·`run-start/assessment/reassessment` 자리 화면을 `PreRunRoute`로 바꾸고 세 slot에 자리 표시 composable을 넣는다. route 문자열과 `LearnRunRoutes.assessmentStart(type)`는 그대로 둔다. 실제 004·007·003 화면 조각은 각 User Story에서 연결한다(prerun-handoff 1.2.0 §1). 실제 진행: 기존 자리 화면이 004 선택 패널로 동작하고 app 테스트가 그 동작을 확인하고 있어, 자리 표시 대신 004 `RunSelectionPanel`·007 `IntervalPlanSection`·003 `FirstAssessmentGuideCard`를 slot에 바로 연결했다. `StageStartPlaceholder`의 선택 복구 규칙은 `ObservePreRunState`·`PreRunViewModel`로 옮겼다(T022 앞당김). READY가 아닌 계획의 잠금 화면 분기는 T020 전까지 app에 남긴다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)

**Checkpoint**: 빈 시작 화면을 열 수 있고 draft가 Room에 저장·만료된다

---

## Phase 3: User Story 1 - 오늘의 러닝을 확인하고 체크인한다 (Priority: P1) 🎯 MVP (S15P31E104-145)

**Goal**: 시작 화면에서 오늘의 러닝 종류·목표·페이스·이번 주 몇 번째인지 보여 주고, 종류·스테이지를 고르고(인터벌이면 007 구역을 펼치고), 통증·피로도 체크인을 받아 006 시작 요청에 넣는다. 측정 모드는 체크인 없이 003 안내 카드를 위에 둔다.

**Independent Test**: 001 스테이지 상태 샘플(004 `STAGE_WEEK_3X_FRESH`)로 시작 화면을 열어 오늘의 러닝과 목표가 보이고, 체크인 두 문항을 답하면 001 체크인으로 `RunStartRequest`에 들어가는지 확인. 004·006 없이 fake만으로 검증한다

### Tests for User Story 1

- [x] T014 [P] [US1] `PreRunValidator` 테스트: 통증·피로도 중 하나라도 없으면 진행 불가, 통증 있음·부위 없음·피로도 3이면 진행 가능, 통증 없음으로 바꾸면 부위 비움, 측정 모드는 필수 조건 미적용(FR-005, FR-006, Edge Cases) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/PreRunValidatorTest.kt)
- [x] T015 [P] [US1] `PreRunStartRequestFactory` 테스트: 스테이지 요청에 checkIn(`CheckInInput`, `painAreas`를 정해진 순서의 목록으로)·selection·`preparedPlanVersion`이 들어가고 `policy`가 STAGE, 인터벌이면 `policy = INTERVAL`·`policyInput = IntervalPlan`, 측정 요청은 003 `AssessmentStartMapper` 결과(`goalSnapshot`)를 쓰고 `selection = null`·`checkIn = null`·`policy = ASSESSMENT`·`policyInput = NoPolicyInput`, 현재 스테이지 6에서 스테이지 5 유지 선택 시 `Lower(5)`로 넘어가 fake `prepareStart` 결과가 selected=5·current=6, 같은 draftId로 두 번 시작하지 않음(US1-8, FR-032, prerun-handoff 1.2.0 §3) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactoryTest.kt) 검증: 요청 필드·측정/인터벌 매핑·PHONE 위치/GPS 차단과 StartRun 중복 방지를 확인했다. 기존 InMemoryStageRepository는 그대로 두고 테스트 경계의 prepareStart만 실제 ResolveRunSelection으로 보완해 selected=5·current=6 snapshot을 검증한다. 실제 Room·006 연동은 Polish에서 확인한다.
- [x] T016 [P] [US1] Compose UI test: 종류·목표·페이스·"이번 주 n번째"가 첫 화면에 보임, 통증 있음이면 부위 목록이 펼쳐지고 복수 선택, 통증 안내는 이 준비에서 한 번만, 피로도 없이 다음을 누르면 안내 후 막힘, 측정 모드는 맨 위 `assessmentGuide` slot·체크인과 종류 선택 없음(US1-1~5·7, SC-005) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/CheckInFlowTest.kt) 기기 없이 Robolectric Compose 테스트로 검증한다. 측정 화면 숨김은 PreRunScreenSkeletonTest, 실제 안내 카드 상단 배치는 app의 PreRunAssessmentNavigationTest에서 함께 확인한다.
- [x] T017 [P] [US1] `ObservePreRunState` 화면 분기 테스트: `NEEDS_ONBOARDING` → `REDIRECT_ONBOARDING`(002), 스테이지 진입인데 `NEEDS_FIRST_ASSESSMENT` → 측정 모드(FIRST), `NEEDS_LADDER_SELECTION` → `REDIRECT_LADDER_SELECTION`(003 결과 화면 선택), 스테이지 상태가 없어도 측정 진입은 측정 모드로 열림(FR-004) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunStateTest.kt)
- [x] T018 [P] [US1] 측정 모드 인터벌 차단 테스트: 측정 모드에서는 종류 선택과 `intervalSection`이 없고, `PreRunStartRequestFactory`가 ASSESSMENT에 INTERVAL 정책을 붙이지 않으며 인터벌 구성을 만들지 않는다(FR-003) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/PreRunScreenSkeletonTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactoryTest.kt)

### Implementation for User Story 1

- [x] T019 [US1] `PreRunValidator`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunValidator.kt)
- [x] T020 [US1] `ObservePreRunState`에 화면 분기(FR-004), `todayPlan`, `resolvedTarget`, `weekOrdinal = completedRuns + 1`, 측정 모드의 `assessmentPlan`(003 `AssessmentPlanFactory.create(profile, stage)`, 실패면 오류 표시)을 채운다. 004 계획은 `TodayRunPlanReader`로 받는다. T013 이후 측정 진입(`run-start/assessment/first`·`reassessment`)은 `assessmentPlan`이 비어 있어 003 안내 카드 없이 열리고, 이전 자리 화면의 "첫 측정 준비"·"재측정 준비" 제목도 없다. 이 task에서 plan을 채우면 카드가 화면 맨 위에 나온다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunState.kt) 진행: 순수 상태 조립과 T017 테스트는 완료했다. 앱의 profile·stage flow 주입과 FIRST·REASSESSMENT 안내 카드 연결도 완료했다(T024). 온보딩·FIRST·사다리 선택 redirect와 오류 표시도 연결했다. 사다리 선택은 저장된 PendingAssessment가 있을 때만 결과 경로로 이동하고, 없으면 오류를 표시한다.
- [x] T021 [US1] `TodayRunCard`에 종류·목표(시간·거리·목표 기록)·목표 페이스 범위·이번 주 러닝과 재측정 교체 미리보기(`pendingReplacement`)를 보여 주고, `selectionPanel` slot에서 받은 종류·단계를 draft(`selectionKind`, `selectionLowerStage`)에 저장한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/TodayRunCard.kt)
- [x] T022 [US1] app 모듈 `LearnRunNavHost`의 `selectionPanel` slot에 004 `RunSelectionPanel(plan, selection, onSelectionChange, onReassess)`을 넣고 `onReassess`는 003 재측정 route로 잇는다. 지금 `StageStartPlaceholder`가 하던 기본 선택 복원 처리는 005 ViewModel로 옮긴다. T013에서 slot 연결·`onReassess` 연결·선택 복원(무효 선택 비우기 포함)까지 끝났다. 고른 선택을 draft(`selectionKind`·`selectionLowerStage`)에서 복원하는 연결과 실제 앱의 재진입 테스트까지 완료했다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T023 [US1] `CheckInSection`(통증 있음·없음, 부위 복수 선택, 피로도 1~5, 통증 안내 한 번)과 `SaveCheckIn` use case를 만든다. `checkInCompletedAt`과 `painNoticeShownAt`을 draft에 남긴다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/CheckInSection.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SaveCheckIn.kt)
- [x] T024 [US1] 측정 모드: 화면 맨 위 `assessmentGuide` slot에 003 `FirstAssessmentGuideCard(plan)`을 붙이고(app 모듈 slot 연결은 T013에서 끝남, 카드 내용 확인은 003이 한다) 체크인·종류 선택을 숨기며, 스테이지 순서와 목표 페이스 범위를 보여 주지 않는다(US1-7, FR-001, FR-002, FR-003). 화면 테스트에서는 측정 진입(FIRST·REASSESSMENT) 모두 안내 카드가 실제로 맨 위에 보이는지 확인한다(profile·stage port를 앱에서 주입해 두 진입 모두 검증함) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T025 [US1] 인터벌 구역: 선택 종류가 INTERVAL이면 ViewModel이 007 `IntervalPlanner.build(IntervalPlanInput)`로 `IntervalPlan`을 만들어 `intervalSection` slot(007 `IntervalPlanSection(plan)`, app 모듈 slot 연결은 T013에서 끝남)에 넘기고, CHALLENGE로 바꾸면 plan을 버린다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) 완료: ViewModel이 관찰하는 ObservePreRunState에서 실제 IntervalPlanner를 호출한다. 선택 해석만 fake로 대체해 기본/사용자 선택 출처, 낮은 스테이지 페이스, 도전 전환 시 구성 제거, 워치 단독·심박 기준 누락 차단과 화면 slot을 검증했다. 실제 004 선택 UI·최종 출발 연동은 Phase 7 이후 Polish에서 확인한다.
- [x] T026 [US1] `PreRunStartRequestFactory`로 draft·004 선택·003 `AssessmentPlan`·007 `IntervalPlan`을 006 `RunStartRequest(start, policyInput)`로 묶는다(`start`의 kind·checkIn·selection·preparedPlanVersion·autoPause·weather, 측정은 003 `AssessmentStartMapper`). draftId는 요청에 넣지 않고 중복 시작 방지에만 쓴다(prerun-handoff 1.2.0 §3) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactory.kt)
- [x] T027 [US1] `StartRun` use case: 006 `RunSessionController.start(request)` 성공이면 draft 삭제, `SELECTION_STALE`·`CHALLENGE_UNAVAILABLE`·`STAGE_NOT_READY`면 최신 `TodayRunPlan`을 다시 보여 주고 draft 유지, `NOT_ALLOWED`(runSession·policy)·`FOREGROUND_START_FAILED`면 실패를 보여 주고 draft 유지(prerun-handoff 1.2.0 §4). 측정 시작은 ASSESSMENT `RunPolicy` 어댑터(003 `AssessmentEndPolicy`를 006 `RunPolicy`로 감싼 것)가 등록돼야 실제로 동작하므로 그 전에는 fake로 검증한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/StartRun.kt) 완료: ViewModel·시작 버튼·요청 팩토리·StartRun·006 port를 연결했다. 초안 명령과 시작을 직렬화하고, 계획 오류 시 재관찰, 시작 실패 시 보존·재시도, 진행 중 run 이동, 성공 후 삭제와 화면 이동, 삭제 실패의 성공 분리, 중복 클릭 차단을 검증했다. 006이 먼저 화면을 전환하는 경우도 앱 테스트로 확인했다. 실제 GPS 감시는 US3에서 연결하며 그 전에는 SEARCHING으로 시작을 막는다.

**Checkpoint**: 시작 화면에서 오늘의 러닝 확인·선택·체크인을 끝내고 006 시작 요청을 만들 수 있다. MVP 시연 가능

**검증 범위(2026-10-22)**: US1 14개 task는 문서의 Independent Test대로 외부 선택 해석·GPS 준비·006 소비 측을 fake로 대체해 검증했다. 실제 앱의 출발 시연은 US2 위치 선택·US3 GPS 연결 이후 가능하며, 실제 인터벌 선택·시작과 측정 정책 등록은 아래 외부 선행 및 Polish T061·T062에서 확인한다. 005 구현 완료와 외부 통합 완료를 구분한다.

---

## Phase 4: User Story 2 - 워치를 찰지, 휴대폰을 어디에 둘지 고른다 (Priority: P1) (S15P31E104-147)

**Goal**: 워치 상태에 따라 러닝 방식을 고르고, 휴대폰만이면 휴대폰 위치를 받는다. 지난 값은 접힌 한 줄로 보여 주고, 인터벌·측정·워치 상태 때문에 기본값을 못 쓰거나 기본값이 없으면 펼친다. 워치만이면 GPS 대기 없이 004 교체가 반영된 목표를 워치로 넘긴다.

**Independent Test**: `defaultPhonePosition == null`인 PHONE 사용자는 위치를 고르기 전까지 시작 버튼이 비활성화되고, 주머니·암밴드·손 중 하나를 고르면 다른 시작 조건을 만족했을 때 활성화되는지 확인한다. 선택 후 출발하면 시작 요청에 같은 위치가 있고 다음 시작 화면에도 기본값으로 복원되면 통과. 워치 연결 fake로 "휴대폰+워치"를 고르면 휴대폰 위치 단계가 사라지고 요청 방식이 `PHONE_WATCH`면 통과

### Tests for User Story 2

- [x] T028 [P] [US2] 휴대폰 위치 규칙 단위 테스트: `RunModePolicy`는 워치 미연결이면 PHONE 고정, `NO_PERMISSION`·`DISCONNECTED`면 워치 방식 두 개 잠금, 인터벌·측정이면 WATCH 잠금, 기본값 WATCH가 잠기거나 유효 방식이 PHONE인데 profile 기본값과 draft의 `phonePosition`이 모두 null이면 펼치고 임의 위치를 선택하지 않는다. `PreRunStartRequestFactory`는 PHONE + null 요청을 거부하고 POCKET·ARMBAND·HAND 중 선택한 값은 그대로 요청에 넣는다(FR-011, FR-012, FR-015, SC-003, research §7) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/RunModePolicyTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactoryTest.kt)
- [x] T029 [P] [US2] Compose UI test: `defaultPhonePosition == null`인 처음 사용자는 주머니·암밴드·손이 기본 선택 없이 펼쳐지고 케이던스 안내와 비활성화된 시작 버튼이 보이며, 위치 하나를 고르면 draft에 연결되고 다른 시작 조건을 만족했을 때 버튼이 활성화된다. 지난 값은 "휴대폰만 · 암밴드 · 자동 일시정지 켜짐" 한 줄, 휴대폰+워치면 위치를 묻지 않고 "케이던스와 심박은 워치로 재요", 잠긴 방식은 이유와 설정 이동을 확인한다(US2-1·2·4·5·7·8·9, FR-012) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/RunModeSectionTest.kt)
- [x] T030 [P] [US2] 시작·워치 전달 결과 테스트: PHONE 출발 성공 뒤에만 선택한 `phonePosition`을 `ProfileRepository.patch`로 기본값에 저장하고 요청 실패·취소 때는 저장하지 않는다. 워치만이면 runId를 한 번 발급해 요청에 넣고 004 `prepareStart`(mode = WATCH)를 불러 같은 runId·RESERVED 재측정 교체가 적용된 snapshot의 단계·목표를 `WatchPrepSender`로 보내며, `prepareStart` 오류면 보내지 않고 draft를 유지하고 휴대폰 GPS·위치 권한으로 막지 않으며 전달 성공 때만 프로필 기본값을 갱신한다(US2-3·6, FR-013, FR-016) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/StartRunPhonePositionDefaultTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/SendToWatchTest.kt)

### Implementation for User Story 2

- [x] T031 [US2] `RunModePolicy`로 선택지·잠금 이유·접힘/펼침을 계산한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/RunModePolicy.kt)
- [x] T032 [US2] `RunModeSummary` 섹션(접힌 한 줄, 펼친 방식 선택, 휴대폰 위치 3개, 케이던스 안내, 잠금 이유)을 만들고 013 `WatchStatusProvider` 상태를 연결한다. 유효 방식이 PHONE이고 저장된 기본값이 null이면 위치를 미선택 상태로 보여 주며, POCKET·ARMBAND·HAND 선택을 draft의 `phonePosition` 변경으로 연결한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/RunModeSummary.kt)
- [x] T033 [US2] 시작 요청에 `mode`·`phonePosition`(PHONE일 때만)을 넣고 PHONE + null이면 `PreRunStartRequestFactory`에서 요청 생성을 거부한다. `RunSessionController.start`가 성공한 뒤에만 `ProfileRepository.patch`로 `defaultRunMode`·선택한 `defaultPhonePosition`을 저장하고, 요청 실패·취소한 준비는 기본값을 바꾸지 않는다. 워치만은 전달 성공 뒤 기본값을 저장한다(US2-3, FR-012~014, SC-003, research §6) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactory.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/StartRun.kt)
- [x] T034 [US2] `SendToWatch` use case: 워치만이면 시작 버튼 대신 "워치로 보내기"를 두고, `IdGenerator`로 runId를 발급해 `PreRunStartRequestFactory`로 만든 요청의 `start.runId`에 넣고, 004 `StageRepository.prepareStart(request.start)`(mode = WATCH)로 교체가 적용된 같은 runId의 snapshot을 받은 뒤 요청·snapshot을 013 `WatchPrepSender.send(request, snapshot)`로 넘기고 "워치에서 시작해 주세요"를 보여 준다(US2-6, FR-016, research §8) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SendToWatch.kt)
- [x] T035 [US2] 시작 화면에서 인터벌로 바꿨는데 방식이 워치만이면 방식 섹션을 펼치고 "휴대폰+워치"로 바꾸라고 안내한다(Edge Cases) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)

**Checkpoint**: 방식·휴대폰 위치가 기록과 프로필 기본값에 남고 워치만 전달이 동작한다

---

## Phase 5: User Story 3 - GPS가 잡힌 뒤에 출발한다 (Priority: P1) (S15P31E104-149)

**Goal**: 위치 정확도 20m 안의 최신 fix가 들어올 때까지 시작 버튼을 잠그고, 잡히면 자동으로 켠다. 권한이 없거나 위치 서비스가 꺼져 있으면 시작 버튼 자리에 권한 카드를 둔다. 화면을 벗어나면 GPS 요청을 멈춘다.

**Independent Test**: `FakeLocationUpdates`로 신호가 없을 때 시작 버튼이 잠기고, 정확도 15m fix를 넣으면 조작 없이 켜지면 통과. 권한 없음·위치 서비스 꺼짐이면 권한 카드가 보이고 시작만 막히며, 허용 후 돌아오면 GPS를 다시 찾는지 확인

### Tests for User Story 3

- [x] T036 [P] [US3] `GpsReadinessEvaluator` 테스트: 25m → 18m(나이 1초) SEARCHING → READY, 18m·나이 30초는 SEARCHING, READY 뒤 30m 8초 유지·12초 SEARCHING, 60초 못 잡으면 SLOW, 권한 NONE·위치 서비스 꺼짐 상태, 권한 획득·위치 서비스 켜짐 때 60초 타이머 재시작(FR-017, FR-018, FR-020, research §1) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/GpsReadinessEvaluatorTest.kt)
- [x] T037 [P] [US3] `GpsFixMonitor` 테스트: STARTED일 때만 구독, ON_STOP이면 `FakeLocationUpdates` 구독 0, 출발 때는 006 요청 등록 ack를 받은 뒤 해제, 워치만이면 구독하지 않음(FR-022) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/location/GpsFixMonitorTest.kt)
- [x] T038 [P] [US3] 시작 게이트 테스트: GPS가 READY가 아니면 PHONE·PHONE_WATCH 시작 요청을 만들 수 없고 `primaryAction.Start(enabled = false)`다. GPS가 READY여도 유효 방식이 PHONE이고 `phonePosition == null`이면 비활성화되며, 위치를 선택하고 나머지 조건을 만족해야 활성화된다(SC-002, SC-003, data-model §4) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/StartGateTest.kt)
- [x] T039 [P] [US3] Compose UI test: "GPS를 찾는 중이에요" → fix 주입 → "잡혔어요"·버튼 활성·첫 구간 튐 안내 한 번, 60초 뒤 "하늘이 보이는 곳으로 나가 보세요", 권한 NONE·위치 서비스 꺼짐이면 권한 카드(스테이지·측정 모드 모두)(US3-1~5, SC-005) (android/feature/prerun/src/androidTest/kotlin/com/learnrun/feature/prerun/GpsStartBarTest.kt)

### Implementation for User Story 3

- [x] T067 [US3] GPS 인계 선행 보완: 공용 `LocationUpdates`가 구독별 실제 요청 등록 완료를 알리고, 006 `start`는 등록 확인 뒤에만 엔진 시작·성공을 알린다. 등록 실패·시간 초과(5초 대기, 구독이 살아 있으면 한 번 더)·취소 시 시작 기록을 정리하고, 005는 실패 시 draft를 유지한다. 계약과 단위·앱 회귀 테스트를 보완한다. 실제 준비 화면 GPS 해제 연결은 T037·T042·T062에 남긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingInputs.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/location/FusedLocationSource.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunSessionControllerImpl.kt)
- [x] T040 [P] [US3] 위치 서비스 켜짐 여부를 006 `LocationUpdates.availability()`로 `ObservePreRunState`에 연결한다. 006 구현이 `PROVIDERS_CHANGED_ACTION`으로 이미 내므로 별도 provider는 만들지 않는다(research §2) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunState.kt)
- [x] T041 [US3] `GpsReadinessEvaluator`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/GpsReadinessEvaluator.kt)
- [x] T042 [US3] `GpsFixMonitor`를 006 `LocationUpdates.fixes()`(구현 `FusedLocationSource`, 1초 고정밀) 위에 `repeatOnLifecycle(STARTED)`로 구현하고 `ObservePreRunState.gps`와 `primaryAction` 규칙에 연결한다. `primaryAction.Start`는 GPS·체크인·방식 잠금 조건과 함께 PHONE의 `phonePosition` 필수 조건을 적용하며, 005 전용 위치 소스는 만들지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/location/GpsFixMonitor.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunState.kt)
- [x] T043 [US3] `GpsStartBar`(상태 문구, 시작 버튼, 첫 구간 튐 안내 한 번·`gpsJumpNoticeShownAt` 저장)를 만든다. READY fix(`lastFix`)는 006 `StartRequest`에 필드가 없으므로 요청에 넣지 않고 005 품질 로그에만 남긴다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt)
- [x] T044 [US3] `LocationPermissionCard`: 001 `PermissionStateProvider.requestNext()`/`openSettings()`, 위치 서비스 꺼짐이면 `Settings.ACTION_LOCATION_SOURCE_SETTINGS`, 돌아오면 GPS 재탐색. 화면 밖 다른 기능은 막지 않는다(FR-021) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/LocationPermissionCard.kt)

**Checkpoint**: GPS가 잡히기 전에는 출발할 수 없고 권한 문제는 시작만 막는다

---

## Phase 6: User Story 4 - 오늘 바람을 미리 안다 (Priority: P2) (S15P31E104-150)

**Goal**: 서버가 기상청 초단기예보를 대신 받아 지금부터 3시간 풍속·풍향을 보여 주고, 강풍이면 한 번 안내한다. 받은 값은 러닝 기록에 넘기고, 실패해도 시작은 막지 않는다.

**Independent Test**: 시간별 풍속·풍향이 보이고, 5m/s 이상이면 안내가 한 번만 뜨며, 시작 요청의 `weather`에 같은 값이 들어 있으면 통과. FakeWeatherApi 실패에서 시작이 막히지 않는지 확인

### Tests for User Story 4

- [x] T045 [P] [US4] 서버 격자 변환 테스트: 서울시청(37.57, 126.98) → (60, 127), 격자 범위 밖 좌표 → `OUT_OF_COVERAGE` (server/src/test/java/com/learnrun/weather/KmaGridConverterTest.java)
- [x] T046 [P] [US4] 서버 외부 호출 테스트(WireMock 대신 Spring `MockRestServiceServer`를 써서 테스트 의존성을 늘리지 않음): `WSD`·`VEC`가 정시 오름차순 3개 `hours`로 바뀜, 같은 격자 두 번째 요청은 외부 호출 없음, 외부 503·타임아웃 → 503, 범위 밖 → 422, 요청 로그에 lat·lon 원문 없음 (server/src/test/java/com/learnrun/weather/WeatherServiceTest.java)
- [x] T047 [P] [US4] 계약 테스트: `GET /weather/wind` 응답이 weather-api.yaml과 일치(`provider`, `issuedAt`, `servedAt`, `hours`, `attribution`, Cache-Control) (server/src/test/java/com/learnrun/weather/WeatherApiContractTest.java)
- [x] T048 [P] [US4] `WeatherFreshnessPolicy`·`WindRules` 테스트: fetchedAt 59분 재사용·61분 재요청, 질의 위치와 fix 9km 재사용·11km 재요청, 1시간 넘은 값은 재요청 실패 시 Unavailable, 풍속 [3.2, 5.0, 4.1] 강풍(FR-024, FR-027, FR-028) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/WeatherFreshnessPolicyTest.kt)
- [x] T049 [P] [US4] `WeatherRepository` 테스트: GPS READY 전에는 첫 fix(정확도 무관)로 요청, 좌표를 소수 둘째 자리로 줄여 보냄, 5초 타임아웃·실패 → Unavailable·캐시 미저장, 오프라인에서 1시간 안 캐시 표시(US4-4·5, SC-007) (android/core/data/src/test/kotlin/com/learnrun/core/data/weather/WeatherRepositoryTest.kt)
- [x] T050 [P] [US4] 강풍 안내 한 번 테스트: 같은 draft에서 화면 재진입·날씨 재요청·10km 이동 재요청 뒤에도 `windNoticeShownAt`이 있으면 다시 보이지 않고, 새 draft에서는 다시 보인다(SC-005, FR-024) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/WindNoticeOnceTest.kt)

### Implementation for User Story 4

- [x] T051 [US4] `KmaGridConverter`(위경도 → Lambert 격자)를 구현한다 (server/src/main/java/com/learnrun/weather/KmaGridConverter.java)
- [x] T052 [US4] `WeatherProvider` port와 `KmaUltraShortForecastClient`(`getUltraSrtFcst`, RestClient, 타임아웃 3초), FAKE provider를 구현한다 (server/src/main/java/com/learnrun/weather/WeatherProvider.java, server/src/main/java/com/learnrun/weather/kma/KmaUltraShortForecastClient.java)
- [x] T053 [US4] `WeatherService`(격자·발표 시각 키 Caffeine 캐시 최대 65분, 3시간 slice)와 `WeatherController`(`GET /weather/wind`, Cache-Control, 좌표 미저장·미로그)를 구현한다 (server/src/main/java/com/learnrun/weather/WeatherService.java, server/src/main/java/com/learnrun/weather/WeatherController.java)
- [x] T054 [P] [US4] `WindRules.STRONG_WIND_MPS = 5.0`과 `WeatherFreshnessPolicy`를 구현하고, 006 `TrackingRuleConfig.headwindMps` 기본값이 숫자 5.0 대신 이 상수를 쓰게 바꾼다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/weather/WindRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/WeatherFreshnessPolicy.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingRuleConfig.kt)
- [x] T055 [US4] `WeatherApi` Retrofit과 `FakeWeatherApi`(성공·실패·지연)를 만든다. core/fixtures는 core/data에 의존할 수 없어 `FakeWeatherApi`는 다른 `Fake*Api`처럼 fake flavor에 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/weather/remote/WeatherApi.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/weather/remote/FakeWeatherApi.kt)
- [x] T056 [US4] `WeatherRepositoryImpl`을 Room 캐시 우선, 1시간·10km 재요청, 실패 시 빈 값으로 구현한다. 006 `LocationUpdates`에는 마지막 위치 조회가 없으므로 GPS READY 전에는 첫 fix를 기다려 묻는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/weather/WeatherRepositoryImpl.kt)
- [x] T057 [US4] `WeatherSection`(시간별 풍속·풍향, 출처 표시, "날씨를 못 가져왔어요", 강풍 안내 한 번·`windNoticeShownAt` 저장)을 만들고 시작 요청 `weather`에 화면에 보인 값을 복사한다. 실패면 `[]`이고 시작 버튼 조건에 날씨를 넣지 않는다(FR-025, FR-026) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/WeatherSection.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactory.kt)

**Checkpoint**: 바람 예보가 보이고 기록에 넘어가며, 날씨 실패가 출발을 막지 않는다

---

## Phase 7: User Story 5 - 자동 일시정지를 켜고 끈다 (Priority: P3) (S15P31E104-151)

**Goal**: 설정 화면과 시작 화면에서 같은 001 프로필 값으로 자동 일시정지를 켜고 끄며, 시작 화면에서 바꾼 값을 이번 러닝 시작 조건(`autoPause`)과 프로필에 바로 반영한다.

**Independent Test**: 설정에서 끄면 시작 화면도 꺼짐, 시작 화면에서 켜면 설정도 켜짐, 시작 요청 `autoPause`가 같은 값이면 통과

### Tests for User Story 5

- [x] T058 [P] [US5] Compose UI test(Robolectric): 신규 설치는 켜짐, 설정에서 끄면 시작 화면 꺼짐, 시작 화면에서 켜면 설정 켜짐과 시작 요청 `autoPause = true`, 저장 실패 시 오류·기존 값 유지, 저장 중 토글·시작 차단과 재시도(US5-1~3, FR-029~031). 실기기·에뮬레이터 계측 실행은 별도 검증한다 (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/AutoPauseSyncTest.kt)

### Implementation for User Story 5

- [x] T059 [US5] `RunModeSummary`에 자동 일시정지 토글을 넣고 바꾸는 즉시 `ProfileRepository.patch`로 저장한다. 시작 요청에는 이번 값을 넣어 001 계약 1.1.0 `RunStart.autoPause`로 남긴다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/RunModeSummary.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactory.kt)
- [x] T060 [US5] 자동 일시정지 설정 항목 `AutoPauseSettingItem` composable을 feature/prerun에 만들고, app 모듈 `SettingsScreen`의 "목표·러닝" 그룹 자리에 넣는다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/settings/AutoPauseSettingItem.kt, android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt)

**Checkpoint**: 두 화면의 자동 일시정지 값이 항상 같다

- 2026-11-06 자동 일시정지 제거(S15P31E104-459): 이 phase의 토글·`AutoPauseSettingItem`·시작 요청 `autoPause`·`AutoPauseSyncTest`는 지웠다. 위 체크박스는 당시 완료 기록이다.

---

## Phase 8: Polish & Cross-Cutting Concerns (S15P31E104-152)

**Purpose**: 다른 spec 실제 연동 확인, 저장 결과 검증, quickstart 확인

**연동 현황**: 실제 `WatchStatusProvider`·`WatchPrepSender`(`PhoneWatchPrepSender`)는 앱 진입점에서 주입한다. 워치는 `WatchPrepReceiver`가 준비값을 파일에 보관한 뒤에만 ACK를 보낸다. ASSESSMENT `RunPolicy`는 `AssessmentPolicyModule`이 `AssessmentRunPolicy`로 등록한다. 자동 테스트 성공과 실제 GPS·워치 검증을 구분하고, 실행 결과는 `verification.md`에 기록한다.

**추가 구현 범위**: 사용자 요청으로 기기 없이 가능한 013 준비 전송·영구 보관·ACK와 003·006 측정 정책 어댑터도 이번 P8에서 연결한다. 013 워치 기록 엔진 전체는 포함하지 않는다. 준비 ACK 대기는 주입 가능한 10초 초안 값으로 두고 실패하면 같은 runId로 사용자가 재시도한다. 실제 전송·센서 성능은 기기 검증으로 남긴다.

- [x] T061 004 `TodayRunPlanReader`(구현 `ObserveTodayRunPlan`)·`ResolveRunSelection`(core/domain)·`prepareStart`와 `RunSelectionPanel`, 003 `AssessmentPlanFactory`·`FirstAssessmentGuideCard`, 007 `IntervalPlanner`·`IntervalPlanSection` 실제 구현을 fake·자리 표시 대신 연결하고 화면 시나리오를 확인한다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T062 006 `RunSessionController` 실제 구현으로 `StartRun`을 돌려 시작 조건 저장(인터벌이면 `IntervalPolicy` 시작 저장 포함)과 006 위치 요청 등록 ack 뒤 005 GPS 요청 해제를 확인하는 연동 테스트를 쓴다 (android/app/src/test/kotlin/com/learnrun/app/navigation/StartRunIntegrationTest.kt)
- [x] T063 013 `WatchStatusProvider`·`WatchPrepSender` 실제 구현을 연결하고 워치만 전달과 교체 반영 목표를 확인한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SendToWatch.kt)
- [x] T064 [P] Room 조회 테스트: 출발한 모든 fixture run에 checkIn(측정 제외, `painAreas` 목록)·mode·`autoPause`가 있고 PHONE이면 phonePosition이 있음(SC-003) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/RunStartFieldsTest.kt)
- [x] T065 [P] 첫 프레임을 Room 값만으로 그리고 날씨·GPS는 뒤에 채우는지 확인하고, 체크인·방식 선택 시간(SC-001)과 방식 변경 없이 진행한 비율(SC-006)을 남길 로그 이벤트를 추가한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)
- [ ] T066 quickstart.md 1~3절을 처음부터 끝까지 실행하고 절별 결과(통과·실패·메모)를 `verification.md`에 기록한다 (specs/005-pre-run-checkin/verification.md)
- [x] T070 홈 섬 시트에서 고른 지난 단계를 `run-start/stage?lower=N`로 시작 화면에 넘기고, 시작 화면의 스테이지 드롭다운을 없애 넘겨받은 스테이지를 읽기 전용으로 보여 준다(004 FR-028·FR-029, 005 FR-032, 2026-11-06) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeSheet.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunRoute.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/PreRunDraftSession.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T071 이번 러닝 패널의 목표 줄을 달리는 시간(거리·목표 기록)·목표 페이스·목표 페이스 범위로 환산한 예상 거리(시간)로 나눈다(FR-001, 2026-11-06) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt)
- [x] T072 몸 상태 카드의 "다음" 링크와 `confirmCheckIn`을 없애고 두 답을 고르면 바로 확인되게만 둔다(US1 AS2·AS4·AS5, 2026-11-06) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/CheckInSection.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)
- [x] T073 날씨 칩에서 시간별 풍향·풍속 줄을 빼고 지금 정시 값만 보여 준다(FR-023, 2026-11-06) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/WeatherSection.kt)
- [x] T075 고정 헤더 밑 여백을 늘리고 바탕색→투명 띠를 올리며, GPS 상태·시작 키를 하단 고정 대신 내용 끝에서 스크롤하게 한다(2026-11-06) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/PreRunHeader.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt)
- [x] T074 카드 제목을 "스테이지 정보"로 바꾸고 이번 주 회차·홈 안내·"이번 러닝" 줄을 빼며 러닝 시간·목표 페이스·예상 거리를 스테이지 줄 아래 한 영역에 모은다(FR-001·FR-032, 2026-11-06) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/TodayRunCard.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt)
- [x] T068 휴대폰+워치 시작 요청 중 시작 바에 "워치 연결을 확인하고 있어요"를 표시하고 시작 버튼을 비활성화한다(FR-033, 013 FR-012). 시작 성공·실패·취소 시 대기 상태를 해제하고 PHONE·WATCH에는 표시하지 않는다. 문구 코치 규칙, 지연된 006 controller 응답을 이용한 ViewModel 테스트, Compose 표시 테스트를 검증한다. 실제 최대 10초 대기·fallback과 전환 뒤 안내는 013·006에 맡긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunPhrases.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/model/PreRunState.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/PreRunStartFlowTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/GpsStartBarTest.kt)
- [x] T069 기존 003 측정 계획·종료 정책을 006 RunPolicy로 연결하고 ASSESSMENT 바인딩과 실제 시작·종료·복구를 기기 없이 검증한다. 005의 NoPolicyInput 요청 계약은 유지하고 006 내부에서 저장된 목표 snapshot으로 정책 입력을 구성한다. 목표·안전 상한·20초 멈춤·음성 중복 방지·측정 completed=null을 검증한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/, android/app/src/main/kotlin/com/learnrun/app/, 관련 테스트)

---

## 시작 키가 잠긴 이유 안내 (S15P31E104-586)

- [x] T076 휴대폰만으로 달리는데 휴대폰 위치를 아직 고르지 않아 시작 키가 잠긴 키를 누르면 키 위에 "휴대폰을 어디에 둘지 골라 주세요"를 3초 보이고 휴대폰 위치 선택으로 화면을 옮긴다. 누르기 전에는 보이지 않고, 휴대폰+워치·워치만에는 보이지 않는다(FR-012, QA F16) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunPhrases.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/GpsStartBarTest.kt) (S15P31E104-586)

## Dependencies & Execution Order


### Phase Dependencies

- **001 선행**: 001 Setup·Foundational(모노레포, Room DB, 001 계약 1.1.0 엔티티·repository, 코치 문구 파일과 checker, `LearnRunNavHost`·설정 화면 뼈대, debug 메뉴, 서버 공통 패키지)이 끝나야 Phase 1을 시작한다.
- **다른 spec 선행(부분)**: feature 모듈 의존은 없다. 004 `RunSelectionPanel`, 003 `FirstAssessmentGuideCard`, 007 `IntervalPlanSection`은 실제 구현을 app 모듈 slot으로 연결했다. 004 인터벌 선택·시작 확정과 013 PHONE_WATCH 시작 확인도 dev에 들어왔다. 외부 연결은 P8에서 다음과 같이 채웠다(위 "추가 구현 범위").
  - ASSESSMENT `RunPolicy` 어댑터: 003·006 어느 tasks에도 없어 P8 T069에서 `AssessmentRunPolicy`로 만들고 app `AssessmentPolicyModule`이 `@IntoMap`으로 등록했다. 006 `RunContext.policyInput`이 저장된 목표 snapshot으로 정책 입력을 구성하므로 005의 `NoPolicyInput` 계약은 그대로다.
  - 013 워치만 준비 전달: P8 T063에서 `PhoneWatchPrepSender`(전송 뒤 보관 ACK 대기)와 워치 `WatchPrepReceiver`·`StoredWatchPrepStore`를 연결했다. 013 US6 T038의 워치 시작 gate(오늘의 준비값과 WATCH GPS 확인)는 013에 남아 있다. PHONE_WATCH의 013 U2 측정 시작 확인과는 별개다.
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다.
- **US1 (Phase 3)**: Foundational 뒤. `PreRunStartRequestFactory`·`StartRun`을 만들어 이후 스토리가 붙인다.
- **US2 (Phase 4)**: US1의 `PreRunStartRequestFactory`·`StartRun` 뒤(T033이 같은 파일을 고친다).
- **US3 (Phase 5)**: Foundational 뒤 domain·data task(T036, T037, T040, T041)는 US1과 병렬 가능. 화면 연결(T042~T044)은 US1 뒤.
- **US4 (Phase 6)**: 서버 task(T045~T047, T051~T053)는 Foundational 뒤 Android 작업과 병렬로 할 수 있다. T057은 US1의 `PreRunStartRequestFactory` 뒤.
- **US5 (Phase 7)**: US2의 `RunModeSummary` 뒤.
- **Polish (Phase 8)**: 모든 User Story 뒤. T061~T063은 각각 004·003·007, 006, 013 구현이 들어온 뒤.

### 다른 spec과의 관계

- 003: 측정 모드 내용은 `AssessmentPlanFactory.create(profile, stage)`가 만든 `AssessmentPlan`과 `FirstAssessmentGuideCard(plan)`이다. 카드를 005 화면에 붙이는 일은 005(T024)가 하고 003은 확인만 한다. 측정 시작 요청은 `AssessmentStartMapper.toStartRequest`로 만들고 `policyInput`은 `NoPolicyInput`이다.
- 004: `TodayRunPlanReader`(core/domain port, 구현 `ObserveTodayRunPlan`), `ResolveRunSelection`(core/domain), `RunSelectionPanel`(slot), `prepareStart` 오류 코드. 워치만 전달 때는 005가 runId를 발급한 요청으로 `prepareStart`(mode = WATCH)를 직접 불러 재측정 교체가 적용된 목표를 보낸다(T034).
- 006: 시작 버튼 연결의 소유자는 005다. 005는 `PreRunStartRequestFactory`로 만든 `RunStartRequest(start, policyInput)`를 006 `RunSessionController.start`에 넘긴다. 위치는 006 `LocationUpdates` port(구현 `FusedLocationSource`)를 그대로 쓴다. `PreRunConfig.GPS_READY_ACCURACY_M`을 함께 쓰고, 강풍 기준은 T054에서 `WindRules`로 모아 006 `TrackingRuleConfig.headwindMps`와 공유한다. 006 쪽 연동 task는 확인 테스트로 둔다.
- 007: `IntervalPlanner.build(IntervalPlanInput)`로 만든 `IntervalPlan`을 `IntervalPlanSection` slot에 보여 주고 `policyInput = IntervalPlan`으로 넘긴다(`policy`는 `start.kind = INTERVAL`에서 정해진다). 007 쪽 연동 task는 확인 테스트로 둔다.
- 013: 워치 상태(`WatchStatusProvider`), 워치 전달(`WatchPrepSender`). Fake는 core/fixtures `watch`에 있다. 워치 GPS 대기는 013이 맡는다.

### 001 계약 1.1.0 사용 (research §11)

005 task에서 001을 직접 고치지 않는다. 아래 1.1.0 항목을 전제로 구현한다.

- `CheckIn.painAreas: List<String>`: 통증 부위를 목록으로 넣는다. 쉼표로 이은 임시 문자열은 쓰지 않는다(T004, T026).
- `RunStart.autoPause: Boolean`: 이번 러닝의 자동 일시정지 값을 시작 조건에 저장한다(T059). 2026-11-06 자동 일시정지 제거로 지웠다.
- `UserProfile.defaultPhonePosition` nullable: null이면 처음 사용자로 보고 기본 선택 없이 펼친다. 휴대폰 위치 이력 조회는 하지 않는다(T028, T031).

1.1.0에 들어가지 않아 남은 후보: 001 `PermissionState`에 위치 서비스 상태가 없다. 별도 provider 대신 006 `LocationUpdates.availability()`를 쓴다(T040).

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- domain 규칙 → data → use case → 화면 순서로 간다.
- 체크박스 하나를 끝내면 바로 커밋하고 `[x]`를 표시한다.

## Parallel Example: Phase 2 Foundational

```text
T004 PainArea                  (domain/prerun/PainArea.kt)
T005 모델                      (domain/prerun/model/)
T006 draft 저장소 테스트       (data/test/prerun/)
T007 Room 엔티티               (data/prerun/room/)
T010 다른 spec fake            (fixtures/prerun/)
T011 코치 문구                 (domain/prerun/PreRunPhrases.kt)
```

## Parallel Example: User Story 4

```text
서버 담당:   T045 → T046 → T047 → T051 → T052 → T053
Android 담당: T048 → T049 → T050 → T054 → T055 → T056 → T057
```

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1: 오늘의 러닝 카드·선택·인터벌 구역·체크인·시작 요청
3. 멈추고 확인: 004 샘플로 US1 Independent Test 통과

### Incremental Delivery

1. US1 → US2(방식·휴대폰 위치) → US3(GPS 대기, SC-002)까지가 P1 묶음이고, 이 셋이 끝나야 006에 실제로 출발을 넘길 수 있다
2. US4 날씨는 서버 담당이 Phase 2 뒤부터 병렬로 진행한다
3. US5 자동 일시정지
4. Polish에서 003·004·006·007·013 실제 연동과 quickstart 전체 확인
