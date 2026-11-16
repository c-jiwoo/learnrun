Epic: S15P31E104-111

# Tasks: 온보딩 — 목표·러닝 경험·주간 빈도

**Input**: `specs/002-onboarding-goals/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Foundational(1.1.0 포함)과 US1 완료(모노레포, Room·outbox·`SyncCoordinator`, `ProfileRepository`·`GoalChangeReservation`, `Goal` 하위 필드 선택화, `LearnRunNavHost.kt`·`SettingsScreen.kt` 뼈대, 가입 흐름, 서버 `PATCH /me/profile`·`POST /me/foundation:sync`)

**Tests**: plan·quickstart가 정한 검증을 넣는다. 범위·단위 검사와 추천·예약 분기는 `core/domain` JUnit5 표 기반 테스트, 이어 가기·트랜잭션은 Room in-memory, 화면은 Compose UI test, 서버는 Testcontainers. 클라이언트 `GoalInputValidator`와 서버 `GoalInputPolicy`는 같은 표 fixture(`OnboardingFixtures.goalInputCases`)로 검증한다(SC-004). 테스트 task는 같은 phase의 구현 task보다 먼저 하고, 실패하는 것을 확인한 뒤 구현한다.

**Organization**: User Story별로 묶었다. 011 `WeightRecordRepository`, 012 `RunReminderPrompt`(알림 단계 slot), 013 `HealthWeightReader`는 `core/fixtures`의 fake로 대신해 각 Story를 따로 검증한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 고치고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[USk]**: spec.md의 User Story k
- 경로 약어는 쓰지 않고 저장소 루트 기준 전체 경로를 쓴다

---

## Phase 1: Setup (S15P31E104-112)

**Purpose**: 002 기능 모듈과 서버 패키지 생성. 저장소 전체 초기화는 001 Setup이 끝낸 상태다.

- [x] T001 `feature/onboarding` Android library 모듈을 만들고 `core:domain`·`core:designsystem` 의존성과 Hilt·Compose 플러그인을 설정한다 (android/feature/onboarding/build.gradle.kts)
- [x] T002 `:feature:onboarding`을 settings에 등록하고 `app` 모듈 의존성에 추가한다 (android/settings.gradle.kts, android/app/build.gradle.kts)
- [x] T003 [P] 서버 `com.learnrun.onboarding` 패키지와 테스트 패키지를 만든다 (server/src/main/java/com/learnrun/onboarding/, server/src/test/java/com/learnrun/onboarding/)

---

## Phase 2: Foundational (S15P31E104-113)

**Purpose**: 모든 User Story가 기다리는 진행 상태 모델·저장·동기화·서버 API, 초안 값 상수, 외부 계약의 fake

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 [P] `OnboardingStep` enum과 `OnboardingProgress` 모델(필드·`reminderOutcome`·`RunAnswerChoice` 포함)을 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingStep.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingProgress.kt)
- [x] T005 [P] research R13의 초안 값을 `OnboardingRules` 상수로 모은다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingRules.kt)
- [x] T006 [P] `OnboardingRepository` port(`observe`, `observeCompleted`, `saveStep`, `complete`)를 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingRepository.kt)
- [x] T007 [P] 013 소유 `HealthWeightReader`의 사용 계약을 contracts/android-interfaces.md대로 정의한다. 011 `WeightRecordRepository`는 011이 선언한 port를 그대로 쓰고 002에 따로 두지 않는다. 013이 다른 signature를 정했으면 그쪽을 따른다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/port/HealthWeightReader.kt)
- [x] T008 [P] `FakeHealthWeightReader`(주입 값, 호출 수 기록)를 만든다. `FakeWeightRecordRepository`는 T091, `FakeReminderPrompt`는 T090으로 나눴다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/FakeHealthWeightReader.kt)
- [x] T090 [P] 알림 단계 slot 대역 `FakeReminderPrompt`(`onDone`·`onSkip` 버튼만 있음)를 만든다. Compose 컴포넌트라 순수 JVM인 `core/fixtures` 대신 화면 테스트 소스에 둔다 (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/FakeReminderPrompt.kt)
- [x] T091 [P] `FakeWeightRecordRepository`(`addManual` 호출·`entryPoint` 기록, 실패 주입)를 만든다. 011 T005가 `core/domain/records/WeightRecordRepository.kt` port를 정의한 뒤 한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/FakeWeightRecordRepository.kt)
- [x] T009 [P] 단계별 중단 상태와 축별 입력 표본을 담은 `OnboardingFixtures` 뼈대를 만든다. `goalInputCases`는 각 Story에서 채운다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt)
- [x] T010 [P] 진행 상태 전이 규칙(`lastSavedStep` 감소 금지, 재진입 = 다음 단계, `COMPLETED` 이후 불변) 단위 테스트를 쓴다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/OnboardingProgressTransitionTest.kt)
- [x] T011 진행 상태 전이 함수(`advance`, `resumeStep`)를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingProgress.kt)
- [x] T012 [P] Room `onboarding_progress` entity·DAO와 001 동기화 메타데이터 컬럼을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingProgressEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingProgressDao.kt)
- [x] T013 001 Room database에 `OnboardingProgressEntity`를 등록하고 Room migration을 추가한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt)
- [x] T014 [P] `OnboardingApi` Retrofit 인터페이스(`GET/PUT /me/onboarding`)와 DTO, fake API를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/remote/OnboardingApi.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/onboarding/remote/FakeOnboardingApi.kt). fake API는 001 FakeFoundationApi처럼 fake flavor에 둔다
- [x] T015 [P] Room in-memory 테스트를 쓴다: 단계 저장(프로필 patch·profile outbox·진행 상태)이 한 트랜잭션인지, 맞춤 질문 답이 경험과 맞지 않으면 아무것도 저장하지 않는지, 앱 재시작 후 `resumeStep`이 맞는지(SC-006), 로컬에 없으면 `GET /me/onboarding`으로 복원하는지. 온보딩 outbox 순서는 T092에서 본다 (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImplTest.kt)
- [x] T016 `OnboardingRepositoryImpl`을 구현한다. 단계 저장 시 프로필 patch(001 `OutboxWriter.profile`로 `PATCH /me/profile` outbox 포함)와 진행 상태를 `core/data` 안의 한 Room 트랜잭션에 쓴다. 001 코드는 고치지 않는다. 온보딩 진행 상태 전송은 001 T152 등록 지점이 생긴 뒤 T092에서 붙인다. 재설치 시 `GET /me/onboarding`으로 복원한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImpl.kt)
- [x] T017 `OnboardingRepository`·API·DAO Hilt 바인딩을 `fakeDebug`·`serverDebug`별로 추가한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingDataModule.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/onboarding/di/OnboardingApiModule.kt, android/core/data/src/server/kotlin/com/learnrun/core/data/onboarding/di/OnboardingApiModule.kt)
- [x] T092 001 T152(다른 spec mutation 등록 지점)가 들어오면 단계 저장 트랜잭션에서 온보딩 진행 상태 mutation(`PUT /me/onboarding`)을 outbox에 넣고 profile 바로 뒤에 보내게 등록한다. ack로 revision·updatedAt·changeSeq를 반영하고, 복원 GET에 실패한 채 로컬에서 시작한 진행 상태가 서버 값과 다르면 서버 값을 우선해 합치는 규칙을 정한다(첫 PUT의 409 REVISION_CONFLICT 처리 포함). Room 테스트로 `PATCH /me/profile` → `PUT /me/onboarding` 순서를 확인한다. 앞선 프로필 PATCH가 서버에서 거절돼 `COMPLETED` PUT이 422 `ONBOARDING_INCOMPLETE`·`GOAL_AXIS_UNAVAILABLE`을 받으면 로컬 완료를 되돌리고 `details.field`의 단계로 보낸다(T051 `ReminderStepViewModel.stepFor`와 같은 매핑). 이 경우도 테스트로 고정한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImpl.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImplTest.kt)
- [x] T018 [P] 서버 Flyway migration으로 `onboarding_progress` 표를 만든다 (server/src/main/resources/db/migration/V21__onboarding_progress.sql). 번호는 dev 마지막 migration(V20) 뒤로 둔다
- [x] T019 [P] `GET/PUT /me/onboarding` 계약 테스트를 쓴다: 미시작 기본값, `baseRevision` 409, 같은 `mutationId` 재사용, 단계 감소·완료 후 변경 409 (server/src/test/java/com/learnrun/onboarding/OnboardingControllerContractTest.java)
- [x] T020 서버 `OnboardingProgressEntity`·`Repository`를 만든다 (server/src/main/java/com/learnrun/onboarding/OnboardingProgressEntity.java, server/src/main/java/com/learnrun/onboarding/OnboardingProgressRepository.java, OnboardingStep·RunAnswerChoice·ReminderOutcome enum)
- [x] T021 `OnboardingProgressService`와 `OnboardingController`(`GET/PUT /me/onboarding`, revision·멱등·단계 감소 금지)를 구현한다. 완료 조건 검사는 US3에서 더한다 (server/src/main/java/com/learnrun/onboarding/OnboardingProgressService.java, server/src/main/java/com/learnrun/onboarding/OnboardingController.java)
- [x] T022 `OnboardingNavGraph`(`onboardingGraph`)에 `onboarding` graph와 `onboarding/resume` 진입, 단계별 destination 자리, `lastSavedStep` 다음 단계로 보내는 라우팅(`OnboardingResumeViewModel`), 알림 단계 composable slot(`reminderContent`)·완료 콜백(`onCompleted`) 파라미터를 만든다. 001 `LearnRunNavHost.kt`에 graph를 등록하는 일은 001 T154로 넘긴다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/OnboardingNavGraph.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/OnboardingResumeViewModel.kt)

**Checkpoint**: 진행 상태 저장·복원·동기화가 동작하고 각 단계 화면을 붙일 수 있다

---

## Phase 3: User Story 1 - 달려 본 경험을 말하고 맞춤 질문에 답한다 (Priority: P1) 🎯 MVP (S15P31E104-114)

**Goal**: 러닝 경험과 맞춤 질문 답을 받아 001 프로필과 진행 상태에 저장한다

**Independent Test**: 세 경험 중 하나와 맞춤 질문 답을 고르면 프로필 `experience`·`continuousRunAnswerMinutes`가 저장되고 목표 화면으로 넘어간다(quickstart US1 1-1~1-5)

### Tests for User Story 1

- [x] T023 [P] [US1] `RunAnswerChoice` → 분 변환(구간 하한, `UNKNOWN`=0)과 `UNKNOWN`은 NEW에서만 허용하는 규칙 테스트를 쓴다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/RunAnswerChoiceTest.kt)
- [x] T024 [P] [US1] 경험·맞춤 질문 화면 Compose UI test를 쓴다: 단일 선택, NEW에서만 "잘 모르겠어요" 표시, 답 없이 다음 누르면 안내 (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/experience/ExperienceFlowTest.kt, 화면 테스트용 android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/FakeOnboardingRepository.kt)
- [x] T025 [P] [US1] 서버 `PUT /me/onboarding`에서 NEW가 아닌데 `runAnswerChoice=UNKNOWN`이면 422 `RUN_ANSWER_INVALID`인지 통합 테스트를 쓴다. Docker 없이 도는 001 embedded PostgreSQL 기반이다 (server/src/test/java/com/learnrun/onboarding/RunAnswerValidationTest.java)

### Implementation for User Story 1

- [x] T026 [US1] `RunAnswerChoice`의 분 변환과 허용 검사를 구현한다(research R2) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/RunAnswerChoice.kt)
- [x] T027 [US1] `ExperienceViewModel`을 만들어 `EXPERIENCE`·`RUN_ANSWER` 단계를 `saveStep`으로 저장한다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/experience/ExperienceViewModel.kt)
- [x] T028 [P] [US1] "달려 본 적 있어요?" 경험 선택 화면을 만든다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/experience/ExperienceScreen.kt, 공통 OnboardingOption·OnboardingDimens·strings.xml)
- [x] T029 [P] [US1] "쉬지 않고 얼마나 달릴 수 있어요?" 맞춤 질문 화면과 미선택 안내를 만든다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/experience/RunAnswerScreen.kt)
- [x] T030 [US1] 두 화면을 `OnboardingNavGraph`에 연결하고 저장 후 목표 화면으로 넘긴다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/OnboardingNavGraph.kt)
- [x] T031 [US1] 서버 `OnboardingProgressService`에 `RUN_ANSWER_INVALID` 검사를 더한다 (server/src/main/java/com/learnrun/onboarding/OnboardingProgressService.java)

**Checkpoint**: 경험·맞춤 질문 답이 프로필에 저장되고 다음 단계로 이어진다

---

## Phase 4: User Story 2 - 어떤 목표로 달릴지 고른다 (Priority: P1) (S15P31E104-115)

**Goal**: 경험별 추천 축을 미리 고른 목표 화면에서 축과 목표 값을 받아 범위·단위를 검사하고 프로필에 저장한다. 설정 "목표·주간 빈도"에서 저장한 값을 볼 수 있다

**Independent Test**: DURATION·DISTANCE·RECORD 각각으로 값을 넣거나 비워 저장하면 프로필 `axis`·`targetDistanceMeters`·`goal`이 research R4 표대로 저장되고(RECORD 목표 기록을 비우면 `targetTimeMs=null`), 범위 밖 값은 클라이언트·서버 모두 거절되며, 설정 화면에서 같은 값이 보인다(quickstart US2 2-1~2-7)

### Tests for User Story 2

- [x] T032 [P] [US2] `goalInputCases`에 DURATION·DISTANCE·RECORD 표본(정상, 범위 밖, 단위 불일치, 프리셋 하프·풀, 5.3km, 목표 거리 누락, RECORD 목표 기록 비움 정상, 1km당 2~15분 밖)과 기대 `GoalValidationCode`를 채운다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt)
- [x] T033 [P] [US2] `DefaultRecommender` 축 추천(NEW·PAST → DURATION, CURRENT → DISTANCE) 테스트를 쓴다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/DefaultRecommenderTest.kt)
- [x] T034 [P] [US2] `goalInputCases`를 읽는 `GoalInputValidator` 표 기반 테스트를 쓴다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalInputValidatorTest.kt)
- [x] T035 [P] [US2] `GoalProfileMapper` 테스트를 쓴다: research R4 표의 DURATION·DISTANCE·RECORD, RECORD 목표 기록을 비우면 `goal={RECORD, distanceMeters, targetTimeMs=null}`이고 위반 없음(FR-005, 001 계약 1.1.0), DURATION·DISTANCE 값을 비우면 `goal=null`, 축을 바꾸면 이전 축 전용 값 제거 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalProfileMapperTest.kt)
- [x] T036 [P] [US2] 공용 표(`shared/onboarding/goal-input-cases.json`)를 읽는 서버 `GoalInputPolicy` 테스트와, 앱 `goalInputCases`와 공용 표가 같은지 보는 테스트를 쓴다. `PATCH /me/profile` 422 통합 테스트는 001 연결 뒤 T093에서 한다 (server/src/test/java/com/learnrun/onboarding/GoalInputPolicyTest.java, android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalInputCasesParityTest.kt, shared/onboarding/goal-input-cases.json)
- [x] T037 [P] [US2] 목표 화면 Compose UI test를 쓴다(러닝 축 세 개, 체중 미노출): 경험별 미리 선택, 프리셋 선택, 오류 안내 후 저장 안 됨, 비운 값 저장, RECORD 목표 기록 비워 저장, 설정 "목표·주간 빈도"에서 같은 축·값 표시(AS6) (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/goal/GoalScreenTest.kt)

### Implementation for User Story 2

- [x] T038 [P] [US2] `DefaultRecommender`의 축 추천을 구현한다(research R3) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/DefaultRecommender.kt)
- [x] T039 [P] [US2] `GoalInput`·`GoalViolation` 모델과 `GoalInputValidator`의 DURATION·DISTANCE·RECORD 규칙을 구현한다. RECORD 목표 기록은 선택이다(FR-005~008, research R8·R9) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalInputValidator.kt)
- [x] T040 [US2] `GoalInput` → `ProfilePatch` 변환을 구현한다. research R4 표대로 축별 필드를 채우고, 축을 바꾸면 이전 축 전용 값을 지운다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalProfileMapper.kt)
- [x] T041 [US2] `GoalViewModel`을 만든다. 추천 축 미리 선택(아직 저장 안 한 경우만), 검사, `GOAL` 단계 저장, `recommendedAxis`·`axisKeptDefault` 기록 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalViewModel.kt)
- [x] T042 [US2] "어떤 목표로 달릴까요?" 화면을 만든다. 러닝 축 세 개, 분 입력(5분 단위), 거리 프리셋·직접 입력, 목표 기록 분:초 입력(비워 둘 수 있음), 오류 안내. 체중 목표는 후속 설계 전까지 노출하지 않는다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt)
- [x] T043 [US2] 서버 `GoalInputPolicy`를 앱 `GoalInputValidator`와 같은 규칙으로 구현한다. 001 `PATCH /me/profile`에 연결하는 일은 T093에서 한다 (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java)
- [x] T044 [US2] 설정 "목표·주간 빈도"의 읽기 전용 화면을 만들어 저장한 축·값을 보여 준다(AS6). 편집은 스토리 5에서 더한다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreen.kt)
- [x] T045 [US2] 001 `LearnRunNavHost.kt`의 설정 항목 분기에 `SettingsItem.GOAL`(001이 만든 "목표·주간 빈도", route `settings/goal`) → `GoalSettingsRoute`를 연결한다. 001 `SettingsScreen.kt`에는 이미 항목이 있어 고치지 않는다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T093 [US2] 001 T156(`PATCH /me/profile` 저장 전 목표 범위 검사 연결)가 들어오면 `GoalInputPolicy` 연결을 확인하고, 위반 시 422와 `details.code`·`details.field`를 주는지 통합 테스트를 쓴다 (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java, server/src/test/java/com/learnrun/onboarding/GoalInputPolicyIntegrationTest.java)
- [x] T094 [US2] 001 `FoundationSyncHook`으로 `POST /me/foundation:sync`에 새로 들어오는 목표 변경 예약(`GOAL` 필드, PENDING)의 새 목표 값을 `GoalInputPolicy`로 검사하고 위반이면 422(`details.code`·`details.field`)로 거절한다. 001 코드는 고치지 않는다(research R8, 003 `MeasurementValidationPolicy`와 같은 방식) (server/src/main/java/com/learnrun/onboarding/GoalChangeRangePolicy.java, server/src/test/java/com/learnrun/onboarding/GoalChangeRangeValidationTest.java)
- [x] T158 [US2] 목표 화면을 한 줄 세 칸 아이콘 카드(체중 제외, 고른 카드는 면 색·테두리로만 구분)로 바꾸고 "기본 추천" 태그·안내 문장을 빼고 고른 축 아래 설명 한 줄을 둔다 (T042 변경) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt) (S15P31E104-363)
- [x] T159 [US2] 목표 입력을 줄인다. 거리 프리셋은 5km·10km·하프·풀만 입력 칸 바로 아래에 두고, 기록 줄이기 목표 기록은 "목표 시간(분)" 한 칸으로 받으며(분을 고치면 저장돼 있던 초를 지운다), 입력 칸마다 예시 placeholder를 넣는다(FR-007·FR-008 변경) (T042 변경) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/WeightGoalSection.kt, android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/goal/GoalScreenTest.kt, specs/002-onboarding-goals/spec.md) (S15P31E104-363)
- [x] T161 [US2] 체중 줄이기를 목표 종류에서 뺀다. 온보딩·설정 선택지와 체중 입력·Health Connect 기본값 읽기를 화면에서 지우고, 예전에 저장한 WEIGHT는 목표 값 없는 시간으로 보여 준다. 도메인·서버의 WEIGHT 처리는 예전 데이터 때문에 남긴다 (T068·T079 변경) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/) (S15P31E104-363)
- [x] T165 [P] [US2] `goalInputCases`와 공용 표에서 RECORD 목표 기록의 1km당 2분 하한 표본을 세계 기록 기준 표본으로 바꾼다. 5km 12분(1km당 2분 24초라 이전 규칙에서는 통과)은 `TARGET_TIME_OUT_OF_RANGE`(AS7), 5km 30분은 정상, 1km당 15분 초과는 그대로 거절하고, 하프·풀 프리셋과 표준 거리 사이 거리(예: 7.5km)의 세계 기록 경계 표본을 더한다. 001 1.6.0 선택 필드(DURATION `goal.distanceMeters`, DISTANCE `goal.targetTimeMs`)가 세계 기록 기준을 넘는 표본도 넣는다(FR-008·FR-029) (T032·T036 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt, shared/onboarding/goal-input-cases.json) (S15P31E104-466)
- [ ] T166 [P] [US2] `ProfileStageTargetTest`를 data-model §1.1 표대로 다시 쓴다: DURATION 45분 → 시간 고정 45분, DURATION 값 없음 → 시간 고정 30분, DISTANCE 10km → 거리 고정 10km, 값 없음 → 거리 고정 5km, RECORD 10km 60분 → 거리 고정 10km + 목표 기록 60분, RECORD 목표 기록 없음 → 거리 고정 10km + 목표 기록 null, WEIGHT → 시간 고정 30분. 결과 축은 늘 DURATION·DISTANCE이고 프로필 값은 바뀌지 않는다(FR-027·FR-028, US2 AS8) (003 T075 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ProfileStageTargetTest.kt) (S15P31E104-466)
- [x] T167 [P] [US2] 목표·설정 화면 테스트에 세계 기록 경우를 더한다: 5km 12분을 넣으면 세계 기록 안내가 보이고 저장되지 않음(AS7), 1km당 15분보다 느리면 기존 상한 안내, 목표 기록 힌트에 "1km당 2~15분"이 없음 (T037·T073 변경) (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/goal/GoalScreenTest.kt, android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreenTest.kt) (S15P31E104-466)
- [x] T168 [US2] `GoalInputValidator`의 RECORD 목표 기록 하한을 1km당 2분에서 세계 기록 기준으로 바꾼다. 표준 거리는 세계 기록표, 그 사이 거리는 세계 기록을 VDOT로 환산한 값이고, 표와 VDOT 식은 004 `StageRuleConfig.worldRecords`·VDOT 구현(`core/domain/stage`)을 읽어 002에 수치를 복제하지 않는다. 상한 1km당 15분은 그대로 두고 `OnboardingRules.TARGET_TIME_SEC_PER_KM`은 상한만 남긴다. 1.6.0 선택 필드(DURATION `goal.distanceMeters`, DISTANCE `goal.targetTimeMs`)가 들어오면 같은 기준으로 검사한다(FR-008·FR-029) (T039 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalInputValidator.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingRules.kt) (S15P31E104-466)
- [x] T169 [US2] 서버 `GoalInputPolicy`에 T168과 같은 세계 기록 기준을 넣는다. 세계 기록표·VDOT는 004 서버 여정 규칙(`server/src/main/java/com/learnrun/stage/rule/`)을 쓰고, 아직 없으면 004에 요청한다. 범위 밖은 하한·상한 모두 `TARGET_TIME_OUT_OF_RANGE`다(contracts/onboarding-api.yaml `GoalValidationCode`) (T043 변경) (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java) (S15P31E104-466)
- [ ] T170 [US2] `ProfileStageTarget`을 FR-027·FR-028 표로 바꾼다. 축은 DURATION(시간 고정)·DISTANCE(거리 고정)만 내고, 고정값(`durationMs` 또는 `distanceMeters`, 비면 30분·5km), 목표 기록(RECORD `goal.targetTimeMs`, 1.6.0 DISTANCE `goal.targetTimeMs`), 시간 고정 최종 목표 거리(1.6.0 DURATION `goal.distanceMeters`)를 함께 준다. WEIGHT는 시간 고정 30분이다. 30분·5km 초안 값은 `OnboardingRules`에 둔다. 이 타입을 읽는 003·004 호출부 수정은 003 T090·T101과 004 몫이다. 001 Phase 2가 `[1.6.0-보류]`로 뺀 004 동기화 테스트 중 RECORD 축 전제 17건(`StageSyncContractTest` 12건·`StageSyncFaultTest` 5건)은 이 Task와 004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 살린다 (003 T075 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ProfileStageTarget.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingRules.kt) (S15P31E104-466)
- [x] T171 [US2] 목표 기록 힌트와 오류 문구에서 "1km당 2~15분"을 지운다. 세계 기록보다 빠르면 "세계 기록보다 빠른 기록은 받을 수 없어요", 1km당 15분보다 느리면 상한 안내를 보여 주고, 화면은 입력값이 상한을 넘었는지로 둘 중 하나를 고른다(FR-008, AS7) (T159 변경) (android/feature/onboarding/src/main/res/values/strings.xml, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreen.kt) (S15P31E104-466)
- [x] T173 [P] [US2] T165 표본에 2026-11-06 세계 기록 기준의 경계를 더한다: 세계 기록은 남자 기록 하나(성별 구분 없음), 표준 거리는 트랙 1500·3000·5000·10000m와 도로 하프·마라톤이다. 표준 거리 사이(예: 7.5km, 15km)는 양쪽 기록의 VDOT를 log(거리)에 대해 선형 보간한 VDOT로 환산한 기록의 바로 앞뒤, 1500m보다 짧은 거리(1km)는 1500m 기록의 VDOT로 환산한 기록의 바로 앞뒤를 넣는다. 기대 수치는 004 VDOT golden과 같은 식으로 뽑고 손으로 적지 않는다(FR-008) (T032·T036 변경) (shared/onboarding/goal-input-cases.json, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt) (S15P31E104-466)
- [x] T174 [US2] 서버 `GoalInputPolicyTest`·`GoalInputParityTest`가 T165·T173 표본으로 앱 `GoalInputValidator`와 같은 결과를 내는지 고친다. 1km당 2분 하한 단언은 지우고, 세계 기록 경계 앞뒤와 1.6.0 선택 필드 표본의 `TARGET_TIME_OUT_OF_RANGE`를 본다. VDOT·세계 기록표는 004 서버 `StageRules`와 같은 코드를 쓰므로 T169와 004 서버 규칙 변경 뒤에 한다(FR-008·FR-029) (T043 변경) (server/src/test/java/com/learnrun/onboarding/GoalInputPolicyTest.java, server/src/test/java/com/learnrun/onboarding/GoalInputParityTest.java) (S15P31E104-466)
- [x] T175 [US2] 2026-11-09 목표 화면 개편 spec을 반영한다: 목표 종류를 시간 고정·거리 고정 두 개로 줄이고(기록 줄이기 삭제), 고정값 + 선택 최종 목표, 목표 기록 분 단위 통일, 첫 여정 목표는 측정 결과 화면에서 늘 정하고 그 값을 프로필 최종 목표로 저장(목표 하나로 합치기), 중간 목표 후보 하나 + 범위 안 직접 입력, 다음 목표 정하기의 "목표를 이뤘어요"(002 FR-004·005·008·018·027~029, 003 FR-024, 004 FR-010·039·042) (T042 변경) (specs/002-onboarding-goals/spec.md, specs/003-first-assessment/spec.md, specs/004-stage-progression/spec.md, docs/design/screens.md) (S15P31E104-511)
- [x] T176 [US2] 004 `DefaultJourneyRules`·`JourneyPreview`를 바꾼다. 늘리기·줄이기 여정은 30단계로 닿아도 여정 목표 선택값을 늘 계산한다: 후보는 하나(최종 목표가 닿으면 그 값, 못 닿거나 비었으면 닿을 수 있는 가장 어려운 값을 기록은 1분 올림·거리는 0.1km 내림), 직접 입력 범위는 1단계보다 어려운 값부터 가장 어려운 값까지(기록 1분·거리 0.1km 단위). `selectJourneyGoal`은 범위 안이고 단위에 맞는 값을 모두 받는다. 버티기는 이정표 후보를 유지하고 같은 방식의 직접 입력 범위(시간 1분·거리 0.1km)를 더한다. `FakeJourneyRules`도 맞춘다(004 FR-010) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultJourneyRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JourneyRules.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/FakeJourneyRules.kt) (S15P31E104-511)
- [x] T177 [P] [US2] T176 테스트: 줄이기 최종 목표가 닿을 때·못 닿을 때·비었을 때의 후보 하나와 범위, 분 올림 경계, 범위 밖·단위 밖 직접 입력 거절, 늘리기 0.1km 내림, 버티기 이정표 유지(android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/) (S15P31E104-511)
- [x] T178 [US2] 공용 `JourneyGoalPicker`에 후보 아래 범위를 적은 직접 입력 칸(기록 분, 거리 0.1km, 시간 분)과 범위 밖 오류를 더하고 상태별 `@Preview`를 붙인다(DESIGN.md 공용 UI 우선) (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/JourneyGoalPicker.kt) (S15P31E104-511)
- [x] T179 [US2] 003 측정 결과 화면: 늘리기·줄이기면 `JourneyGoalPicker`를 늘 보여 주고, 넣은 목표가 못 닿으면 "넣은 목표는 이번 여정에서 닿기 어려워요"를 보여 준다. 직접 넣은 값도 범위 검사로 받고(`journeyGoal !in intermediateOptions` 검사 대체), "시작" 때 확정한 여정 목표를 프로필 최종 목표로 저장한다. 버티기 중간 목표는 프로필에 쓰지 않는다(003 FR-024) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt) (S15P31E104-511)
- [x] T180 [US2] 004 다음 목표 정하기: 늘리기·줄이기 여정을 끝냈으면 최종 목표 칸을 비우고 "목표를 이뤘어요! 새 목표를 정해요"를 보여 주며, 후보 하나 + 직접 입력으로 정한 여정 목표를 프로필 최종 목표로 저장한다(004 FR-039) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/nextgoal/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/NextJourney.kt) (S15P31E104-511)
- [x] T181 [US2] 온보딩 목표 화면을 시간 고정·거리 고정 두 카드로 바꾼다. 카드 아래 동작 설명 한 줄, 고정값 칸(비우면 "비우면 30분으로 시작해요"/"비우면 5km로 시작해요")과 선택 최종 목표 칸(시간 고정 목표 거리 0.1km, 거리 고정 목표 기록 분), 최종 목표만 넣으면 고정값을 정하라는 오류, 예전 RECORD 프로필은 거리 고정 + 목표 기록으로 보여 주고 DISTANCE로 저장한다(FR-004·005·028·029) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalProfileMapper.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalInputValidator.kt, android/feature/onboarding/src/main/res/values/strings.xml) (S15P31E104-511)
- [x] T182 [US2] 설정 목표 화면을 T181과 같은 두 카드·입력으로 바꾸고 목표 기록을 분 단위로 받는다(예전 초 값은 그대로 보여 줌). 첫 유효 측정 뒤 30단계로 닿지 않는 최종 목표면 저장 전에 `JourneyGoalPicker`로 닿는 목표를 정하게 하고, 여정 도중이면 저장 전에 "지금 여정이 끝나고 새 여정을 만들어요" 확인을 받는다(FR-008·018·029) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/) (S15P31E104-511)
- [x] T183 [P] [US2] 서버 `GoalInputPolicy`가 DURATION `goal.distanceMeters`(0.1km 단위)와 DISTANCE `goal.targetTimeMs`(분 단위) 최종 목표를 받고, 예전 RECORD 저장 요청도 계속 받는지 확인하고 모자라면 고친다(FR-008·029) (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java, server/src/test/java/com/learnrun/onboarding/GoalInputPolicyTest.java) (S15P31E104-511)
- [x] T184 [US2] T178~T182 화면·ViewModel 테스트를 새 동작에 맞춘다(GoalScreenTest·GoalViewModelTest·GoalSettings·LadderRecommend·NextGoal) (android/feature/onboarding/src/test/, android/feature/onboarding/src/androidTest/, android/feature/assessment/src/test/, android/feature/stage/src/test/) (S15P31E104-511)
- [x] T185 [US2] 디버그 실제 화면(RealScreen)에 검증 시나리오를 더한다: 온보딩 두 카드, 줄이기 목표가 닿음/못 닿음/비움인 측정 결과, 다음 목표 정하기 "목표를 이뤘어요", 설정 닿지 않는 목표 (android/app/src/debug/kotlin/com/learnrun/app/debug/) (S15P31E104-511)
- [x] T186 [US2] 설정 첫 화면 운동 목표 요약을 시간 고정·거리 고정 이름과 고정값·최종 목표로 보여 준다(예: "시간 고정 · 30분 · 5.9km", "거리 고정 · 5km · 28분". 고정값이 비면 기본값 30분·5km, 예전 RECORD는 거리 고정, WEIGHT는 시간 고정 30분)(FR-028·029) (android/app/src/main/kotlin/com/learnrun/app/settings/, android/app/src/main/res/values/strings.xml) (S15P31E104-511)
- [x] T187 [US2] 진행 중인 늘리기·줄이기 여정이 있는데 프로필 최종 목표가 비어 있으면(2026-11-09 이전 규칙으로 만든 여정) 앱이 열릴 때 프로필 최종 목표를 여정 목표로 한 번 맞춘다. 이 맞춤은 목표 변경(004 FR-042)으로 보지 않아 여정을 새로 만들지 않는다(FR-029) (S15P31E104-511)
- [x] T188 [US2] 설정 닿는 목표 고르기 창의 직접 입력을 입력하는 순간 검사(측정 결과·다음 목표 정하기와 같게)하고 범위 밖이면 저장 버튼을 끈다. 여정 종료 확인이나 고르기 창을 취소하면 최종 목표 칸을 사용자가 넣었던 원래 값으로 되돌린다(FR-018·029) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/) (S15P31E104-511)
- [x] T189 [US2] 실기기 검증 의견을 반영한다: 다음 목표 정하기에서 위쪽 최종 목표 칸을 없애고 고정값과 `JourneyGoalPicker`(후보 하나 + 직접 넣기)로만 목표를 정한다. 늘리기·줄이기를 끝냈으면 "목표를 이뤘어요! 새 목표를 정해요"를 화면 첫 안내 자리에 두고 picker 제목은 "내 목표"로 바꾼다. "넣은 목표는 이번 여정에서 닿기 어려워요" 경고에 넣은 값을 함께 보여 준다(예: "넣은 목표 40분은 …", "넣은 목표 8km는 …"; 측정 결과·설정 고르기 창·버티기 뒤 다음 목표 정하기)(004 FR-039, 003 FR-024) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/nextgoal/, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/, android/app/src/debug/kotlin/com/learnrun/app/debug/) (S15P31E104-511)
- [x] T190 [US2] 설정에서 목표를 바꿔 여정 종료를 확인하고 저장에 성공하면 홈으로 이동한다. 여정이 바뀌지 않는 저장은 설정 화면에 남는다. 화면 모양과 문구는 바꾸지 않는다(FR-018) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-511)
- [x] T191 [US2] 새 여정 사다리의 적용 프로필 목표(`appliedProfileGoal`)를 고른 여정 목표로 합친 값으로 남겨 서버 `profileMatches`가 거절하지 않게 한다. 첫 측정 여정은 고른 값으로 합친 목표를 남기고, 설정에서 최종 목표를 비우거나 1단계보다 쉬운 값으로 바꾸면 기본 여정 목표를 최종 목표로 채워 프로필에도 저장한다(화면은 그대로, 취소하면 되돌림). 바뀐 규칙에 맞춰 저장소 테스트와 golden 파일을 고친다(FR-029) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/, android/core/data/src/test/, shared/assessment/golden-foundation-sync.json) (S15P31E104-511)
- [x] T192 [US2] 늘리기·줄이기 여정 목표 고르기를 후보 하나 + 직접 입력 대신 +/− 조절기로 바꾼다. designsystem에 조절기 컴포넌트(상태별 @Preview)를 두고 측정 결과·다음 목표 정하기·설정 고르기 창이 같이 쓴다. 거리 0.5km·기록 1분 단위, 시작 값은 지금 기본 선택, 거리의 어려운 쪽 끝은 0.5km 내림, 넣은 목표가 닿으면 그보다 쉬운 값으로 내리지 않는다. 끝 값과 "내 목표"·"가장 먼 거리"·"가장 빠른 기록" 표시는 조절기 아래 한 줄에 둔다. 버티기 이정표 선택과 004 계산·검사 규칙은 그대로 둔다(FR-018·029, 003 FR-024, 004 FR-010) (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/nextgoal/, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/) (S15P31E104-512)
- [x] T193 [US2] T192 화면·ViewModel 테스트와 디버그 실제 화면을 조절기에 맞춘다(끝 값에서 버튼 꺼짐, 0.5km 내림, 넣은 목표 아래로 못 내림, 고른 값 저장) (android/feature/assessment/src/test/, android/feature/stage/src/test/, android/feature/stage/src/androidTest/, android/feature/onboarding/src/test/, android/app/src/debug/kotlin/com/learnrun/app/debug/) (S15P31E104-512)
- [x] T194 [US2] MR !507 리뷰 반영: `AssessmentRepositoryImpl`의 프로필 저장소를 필수 인자로 바꾸고 첫 측정·재측정 "시작" 뒤 프로필 최종 목표 저장과 프로필 저장 실패 시 여정 생성 되돌림을 data 테스트로 확인한다. `JourneyGoalProfileReconciler` Room 통합 테스트(한 번만 씀, 여정 그대로)와 줄이기 프로필 맞춤 분기, 설정에서 1단계보다 쉬운 최종 목표를 기본 여정 목표로 채우는 분기 테스트를 더한다. 화면과 계산 규칙은 바꾸지 않는다(FR-029) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/, android/core/data/src/test/, android/core/domain/src/test/, android/feature/onboarding/src/test/) (S15P31E104-512)
- [x] T195 [US2] 거리 고정의 고정 거리 직접 입력 단위를 0.5km에서 0.1km로 바꾼다. 범위 1~42.195km와 프리셋은 그대로이고 하프·풀은 프리셋으로만 받아 직접 입력 최대는 42.1km다. 앱 `OnboardingRules.DISTANCE_STEP_METERS`·초점이 빠질 때 맞춤·안내/오류 문구, 서버 `GoalInputPolicy`, 공용 표의 단위 불일치 표본(5.3km → 5.25km)과 앱·서버 테스트를 같이 고친다. 사다리·완료 판정과 004 조절기(0.5km)는 그대로 둔다. 서버를 앱보다 먼저 배포한다(FR-007) (T039·T043·T032 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt, android/feature/onboarding/src/main/, android/feature/onboarding/src/test/, server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java, server/src/test/java/com/learnrun/onboarding/, shared/onboarding/goal-input-cases.json) (S15P31E104-643)

**Checkpoint**: 세 가지 축의 목표가 범위 검사를 거쳐 저장되고 설정에서 같은 값이 보인다

---

## Phase 5: User Story 3 - 일주일에 몇 번 달릴지 정한다 (Priority: P1) (S15P31E104-116)

**Goal**: 주간 빈도를 −/+로 받고, 012 러닝 알림 안내를 넣은 선택 단계를 거쳐 온보딩을 완료한다. 완료 뒤 001 권한 설명 → 배터리 안내 → 005 측정 모드 시작 화면으로 보내고, 미완료 사용자는 러닝 진입을 막는다

**Independent Test**: 경험별 기본값 2/3, 1~7 범위 끝 버튼 비활성(2026-11-03, 2~5에서 넓힘), 저장 값이 프로필과 같고, 알림 단계 slot에서 건너뛰거나 켜도 온보딩이 완료된다(quickstart US3 3-1~3-7, 6-2, 6-5)

### Tests for User Story 3

- [x] T046 [P] [US3] `DefaultRecommender` 주간 빈도(NEW·PAST 2, CURRENT 3) 테스트를 `DefaultRecommenderTest`에 더한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/DefaultRecommenderTest.kt)
- [x] T047 [P] [US3] `complete()` 완료 조건(필수 프로필 값, RECORD 목표 거리, WEIGHT 축은 후속 설계 전까지 `GOAL_AXIS_UNAVAILABLE`) Room 테스트와 서버 422 테스트를 쓴다 (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/OnboardingCompleteTest.kt, server/src/test/java/com/learnrun/onboarding/OnboardingCompletionTest.java)
- [x] T048 [P] [US3] 주간 빈도·알림 단계 Compose UI test를 쓴다: 기본값, 범위 끝 버튼 비활성, 알림 요일 자동 지정 없음, `FakeReminderPrompt`의 `onSkip`이면 `reminderOutcome=SKIPPED`·완료, `onDone`이면 `ENABLED`·완료, 002가 알림 설정을 직접 저장하지 않음 (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/frequency/FrequencyAndReminderTest.kt)

### Implementation for User Story 3

- [x] T049 [US3] `DefaultRecommender`에 주간 빈도 추천을 더한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/DefaultRecommender.kt)
- [x] T050 [US3] `FrequencyViewModel`과 −/+ 주간 빈도 화면을 만든다. `WEEKLY_FREQUENCY` 단계 저장, `recommendedWeeklyFrequency`·`weeklyFrequencyKeptDefault` 기록, 알림 요일 자동 지정 없음 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/frequency/FrequencyViewModel.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/frequency/FrequencyScreen.kt)
- [x] T051 [US3] 알림 단계 destination과 `ReminderStepViewModel`을 만든다. `reminderContent` slot을 그리고 `onDone`이면 `ENABLED`, `onSkip`이면 `SKIPPED`로 `REMINDER` 단계를 저장한 뒤 `complete()`를 부른다. 알림 시간·요일·켜짐과 OS 알림 권한은 다루지 않는다(research R11) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/reminder/ReminderStepViewModel.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/OnboardingNavGraph.kt)
- [x] T052 [US3] 온보딩 graph의 `reminderContent`에 012 `RunReminderPrompt(onDone, onSkip)`을 넘긴다. 012 구현 전에는 건너뛰기만 있는 자리 표시 composable을 넘긴다. 001 `LearnRunNavHost.kt`에 graph를 등록하면서 같이 할 일이라 001 T154로 넘긴다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T053 [US3] `OnboardingRepositoryImpl.complete()`에 완료 조건 검사와 `COMPLETED`·`completedAt`·`reminderOutcome` 저장을 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImpl.kt)
- [x] T054 [US3] 서버 `OnboardingProgressService`에 `COMPLETED` 저장 시 프로필 필수 값 검사(422 `ONBOARDING_INCOMPLETE`)를 더한다 (server/src/main/java/com/learnrun/onboarding/OnboardingProgressService.java)
- [x] T055 [US3] 완료 뒤 `OnboardingCompleted` 이벤트를 한 번 내보내고, `LearnRunNavHost.kt`가 001 권한 설명 → 001 배터리 안내 → 005 측정 모드 시작 화면 순서로 보낸다. 002는 `ReminderStepViewModel.completed`를 한 번 내보내 graph의 `onCompleted`를 부르는 데까지 하고(T051), `onCompleted`의 이동 순서는 001 T154로 넘긴다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/OnboardingNavGraph.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T056 [US3] `app` 모듈에서 `observeCompleted()`가 false면 stage 홈·측정 시작·러닝 시작 진입을 `onboarding/{resume}`으로 돌리고 "온보딩을 마쳐요"를 보여 준다(FR-024). 001 `app` 내비게이션 소유라 001 T157로 넘기고, 002는 `OnboardingRepository.observeCompleted()`를 제공한다(T053) (android/app/src/main/kotlin/com/learnrun/app/navigation/OnboardingGate.kt)
- [x] T160 [US3] 주간 빈도 화면에서 2·3·4·5 눈금 줄과 "이번 주에 깃발 n개를 모아요" 카드를 빼고 −/+ 키와 범위 안내만 남긴다. 범위 2~5회는 그대로다 (T050 변경) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/frequency/FrequencyScreen.kt) (S15P31E104-364)
- [x] T162 [US3] 주간 빈도 범위를 2~5회에서 1~7회로 넓히고 001 openapi 1.4.0·004·012 계약과 data-model을 맞춘다(FR-014 변경) (T050 변경) (specs/002-onboarding-goals/spec.md, specs/001-foundation/contracts/openapi.yaml) (S15P31E104-422)
- [x] T163 [US3] 앱 `UserProfile.WEEKLY_FREQUENCY`를 1..7로 바꾸고, 이 범위를 쓰는 온보딩·설정 화면 문구와 주간 배치·연속 기록 검사 테스트를 1·7 경계로 맞춘다 (T049·T050 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/UserProfile.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/frequency/) (S15P31E104-422)
- [x] T164 [US3] 서버 주간 빈도 검사(profile·onboarding·foundation 예약·stage 주간 안내)를 1~7로 바꾸고, Flyway V41로 `user_profiles`·`onboarding_progress`·`weekly_run_guides`·`streak_weeks`의 CHECK를 1~7로 넓힌다. 기존 값은 그대로 남는다 (T054 변경) (server/src/main/java/com/learnrun/profile/ProfileService.java, server/src/main/java/com/learnrun/stage/rule/StageRules.java, server/src/main/resources/db/migration/V41__weekly_frequency_1_7.sql) (S15P31E104-422)

**Checkpoint**: 경험부터 알림 단계까지 온보딩 전체를 마칠 수 있고 미완료 사용자는 러닝을 시작하지 못한다(앱 graph 등록·완료 뒤 이동은 001 T154, 미완료 사용자 진입 차단은 001 T157이 끝나야 앱에서 확인된다)

---

## Phase 6: User Story 4 - 체중 줄이기를 목표로 고르고 체중을 넣는다 (Priority: P2) (S15P31E104-117)

**진입 조건**: 2026-10-29 결정으로 충족했다. 체중 줄이기는 프로필에 그대로 저장하고 003·004가 프로필 → 스테이지 경계에서 목표 없는 이어 달리는 시간 사다리로 해석한다(003 T075·T076, 004 T093~T096). 이제 목표 화면(T068)과 완료 조건(T100·T101)에 WEIGHT를 연결한다.

**Goal**: 체중 줄이기 축에서 현재 체중·목표 체중·기간을 받고, Health Connect 최근 체중을 기본값으로 보여 주며, 체중은 011 `WeightRecordRepository.addManual(input, ONBOARDING)`로 저장한다(프로필 현재 체중은 011이 함께 갱신)

**Independent Test**: fake로 현재 체중만 저장, 목표 체중이나 기간 하나만 넣고 저장, 목표 체중이 더 큰 경우 거절, 주당 1kg 초과 경고 후 저장, Health Connect 기본값 표시를 확인한다(quickstart US4 4-1~4-8)

### Tests for User Story 4

- [x] T057 [P] [US4] `goalInputCases`에 WEIGHT 표본(현재 체중 누락, 29.9kg, 70.05kg, 목표 ≥ 현재, 기간 3·25주, 목표 체중만 입력 정상, 기간만 입력 정상)과 기대 코드를 더한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/onboarding/OnboardingFixtures.kt)
- [x] T058 [P] [US4] `GoalInputValidator` WEIGHT 규칙과 `weightLossWarning`(주당 1kg 초과, 목표 체중·기간이 모두 있을 때만) 테스트를 쓴다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/WeightGoalValidatorTest.kt)
- [x] T059 [P] [US4] `GoalProfileMapperTest`에 WEIGHT 표본(목표 체중만, 기간만, 둘 다 → `goal`의 해당 필드만 채움, 둘 다 비움 → `goal=null`, `currentWeightKg`는 patch에 넣지 않음)을 더한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalProfileMapperTest.kt)
- [x] T060 [P] [US4] 서버 `GoalInputPolicy`의 WEIGHT 규칙과 프로필 `currentWeightKg` 범위 검사 테스트를 쓴다 (server/src/test/java/com/learnrun/onboarding/WeightGoalPolicyTest.java)
- [x] T061 [P] [US4] Room in-memory 테스트를 쓴다: `saveStep(GOAL, WEIGHT)`가 fake `WeightRecordRepository.addManual(input, ONBOARDING)`을 한 번 부르고 `goal`·진행 상태와 같은 트랜잭션에서 쓰는지, 002가 `currentWeightKg`를 직접 patch하지 않는지, `addManual` 실패 시 목표·진행 상태도 저장되지 않는지 (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/WeightGoalSaveTest.kt)
- [x] T062 [P] [US4] 체중 입력 화면 Compose UI test를 쓴다: fake `HealthWeightReader` 69.8kg 기본값·날짜 표시, 25kg이면 기본값 없음, 경고 한 번 후 저장, 목표 체중만 넣고 저장 (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/goal/WeightGoalScreenTest.kt)

### Implementation for User Story 4

- [x] T063 [US4] `GoalInputValidator`에 WEIGHT 규칙과 `weightLossWarning`을 구현한다. 목표 체중과 기간은 각각 선택이다(FR-010, research R4) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalInputValidator.kt)
- [x] T064 [US4] `GoalProfileMapper`에 WEIGHT 변환을 더한다. 목표 체중·기간 중 있는 값만 `goal`에 넣고 현재 체중은 patch에 넣지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalProfileMapper.kt)
- [x] T065 [US4] 서버 `GoalInputPolicy`에 같은 WEIGHT 규칙과 `currentWeightKg` 30~200kg·0.1kg 검사를 더한다 (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java)
- [x] T066 [US4] `OnboardingRepositoryImpl.saveStep(GOAL)`에서 WEIGHT 입력이면 같은 Room 트랜잭션 안에서 011 `WeightRecordRepository.addManual(input, ONBOARDING)`을 호출한다(research R10) (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImpl.kt)
- [x] T067 [US4] 체중 입력 화면을 만든다. 현재 체중(0.1kg)·목표 체중·기간(주), `HealthWeightReader.latest()` 기본값과 날짜, 30~200kg 밖이면 기본값 미사용, "무리한 목표일 수 있어요" 한 번 경고. 식단·칼로리 질문과 의료·영양 진단 문구를 넣지 않는다(FR-013). 목표 화면·설정에는 붙이지 않고, `HealthWeightReader`가 Hilt에 아직 없어 `WeightGoalViewModel`은 T068에서 주입을 연결한다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/WeightGoalSection.kt)
- [x] T068 [US4] `GoalViewModel`·`GoalScreen`에서 WEIGHT 선택 시 체중 입력을 붙이고 체중 입력을 `saveStep(GOAL, ...)`에 함께 넘긴다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalViewModel.kt, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt)
- [x] T100 [US4] 완료 테스트를 2026-10-29 결정에 맞춘다: 앱 `OnboardingCompleteTest`는 WEIGHT + 현재 체중이면 완료, 현재 체중이 없으면 `ONBOARDING_INCOMPLETE(currentWeightKg)`, 서버 `OnboardingCompletionTest`는 WEIGHT 프로필 `COMPLETED`가 200(T047 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/OnboardingCompleteTest.kt, server/src/test/java/com/learnrun/onboarding/OnboardingCompletionTest.java)
- [x] T101 [US4] 완료 조건에서 WEIGHT 거절(`GOAL_AXIS_UNAVAILABLE`)을 없애고 앱은 WEIGHT면 현재 체중을 필수로 본다. 서버는 422 분기만 없애고 체중 검사는 더하지 않는다. 상수·enum은 이전 호환용으로 남긴다(T053·T054 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingRepositoryImpl.kt, server/src/main/java/com/learnrun/onboarding/OnboardingProgressService.java)
- [x] T102 [US4] `GoalScreenTest`에 WEIGHT 선택 시 체중 입력이 보이고 현재 체중과 함께 저장되는 경우를 더한다. 체중 카드를 눌러도 선택되지 않던 기존 단언을 바꾼다(T037·T062 변경) (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/goal/GoalScreenTest.kt)

**Checkpoint**: 체중 줄이기 목표를 워치 없이 저장·검증할 수 있다

---

## Phase 7: User Story 5 - 나중에 목표와 주간 빈도를 바꾼다 (Priority: P2) (S15P31E104-118)

**진입 조건**: WEIGHT 변경 경로(T070·T073·T075·T079)는 US4와 2026-10-29 결정(체중 줄이기 → 목표 없는 이어 달리는 시간 사다리) 뒤 구현한다. 설정에서 WEIGHT를 고를 수 있게 하고 요약은 "체중 줄이기 · 목표 OOkg"로 보인다(T079·T103).

**Goal**: 설정에서 축·목표 값·주간 빈도를 바꾸면 스테이지 전에는 즉시, 스테이지가 있으면 다음 주 월요일 적용 예약으로 저장하고, 대기 중 예약을 보여 주고 취소할 수 있게 한다. 이미 예약된 재측정 교체의 취소 판단은 004, 재선택 안내 화면은 003 스토리 3이 맡는다(FR-022)

**Independent Test**: 고정 clock 2026-10-21(수)에서 축을 바꾸면 `effectiveOn=2026-10-26` 예약이 생기고 stage 축은 유지되며, stage 없는 계정은 즉시 바뀐다(quickstart US5 5-1~5-10)

### Tests for User Story 5

- [x] T069 [P] [US5] `GoalChangePlanner` 테스트를 쓴다: `StageState` 없으면 `ImmediatePatch`, 있으면 축은 `AXIS`+`GOAL` 같은 `effectiveOn`, 목표 값만이면 `GOAL`, RECORD 목표 기록을 비우면 목표 거리만 담은 `GOAL` 예약, 주간 빈도는 `WEEKLY_FREQUENCY`, 대기 예약 재변경 시 이전 취소, 현재 값으로 되돌리면 취소만, 월요일 변경은 다음 월요일, 시간대 경계 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalChangePlannerTest.kt)
- [x] T070 [P] [US5] Room in-memory 테스트를 쓴다: `GoalSettingsRepositoryImpl.apply`가 `patch`·`reserveChange`·`cancelChange`와 체중 입력이 있을 때의 `addManual(input, GOAL_CHANGE)`를 한 트랜잭션으로 처리하는지, 끝낸 러닝·XP 데이터를 건드리지 않는지. 체중 입력 경로는 진입 조건대로 T079에서 더하고, 스테이지 전 즉시 적용 테스트는 001 T153 전까지 `@Ignore`로 둔다 (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/GoalSettingsRepositoryImplTest.kt)
- [x] T071 [P] [US5] `RecordGoalSuggestion` 테스트를 쓴다: 마지막 유효 측정의 `estimatedTargetTimeMs`가 있고 측정 목표 거리가 입력 목표 거리와 같을 때만 추천, 측정 없음·거리 다름·값 null이면 추천 없음(spec Edge Case, research R9) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/RecordGoalSuggestionTest.kt)
- [x] T072 [P] [US5] 서버 테스트를 쓴다: stage 있는 계정의 `PATCH /me/profile {axis}`는 422 `RESERVATION_REQUIRED`, `POST /me/foundation:sync`의 범위 밖 목표 변경 예약은 422 `GoalValidationCode`. 예약 범위 검사는 T094 `GoalChangeRangeValidationTest`가 이미 보므로 여기서는 스테이지 있는 계정의 직접 PATCH 거절만 쓴다 (server/src/test/java/com/learnrun/onboarding/GoalChangeReservationPolicyTest.java)
- [x] T073 [P] [US5] 설정 화면 Compose UI test를 쓴다: 현재 값과 "목표를 바꾸면 다음 주 월요일부터 적용돼요" 안내, 대기 예약·적용일 표시, 예약 취소, stage 없을 때 즉시 반영, WEIGHT로 바꿀 때 체중 입력 먼저, RECORD 목표 기록을 비우면 예상 기록 추천 표시 (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreenTest.kt)

### Implementation for User Story 5

- [x] T074 [US5] `GoalEdit`·`GoalChangePlan` 모델과 `GoalChangePlanner`를 구현한다. `Clock`·`ZoneId`를 주입받아 다음 주 월요일을 계산한다(research R5~R7). 스테이지가 있을 때 목표 값을 비운 축 변경·목표 비우기는 `Rejected`로 막고, 축 예약과 새 축 GOAL 예약은 함께 취소한다(research R6 제약) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalChangePlanner.kt)
- [x] T075 [US5] `GoalSettingsRepository` port와 `core/data` 구현·Hilt 바인딩을 만든다. 계획을 001 `ProfileRepository`에 적용하고 체중 입력이 있으면 011 `addManual(input, GOAL_CHANGE)`를 같은 Room 트랜잭션에서 호출한다. 예약 취소는 `cancelChange`로 한다. 설정 화면이 볼 현재 프로필·`StageState`·대기 예약·마지막 유효 측정을 `observe()`로 함께 준다. 체중 입력 인자는 T079에서 더한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalSettingsRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/GoalSettingsRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingDataModule.kt)
- [x] T076 [P] [US5] `RecordGoalSuggestion`을 구현한다. 입력은 마지막 유효 `MeasurementResult`와 목표 거리이고, 001 계약 1.1.0 `estimatedTargetTimeMs`를 그대로 쓰며 예상 기록을 다시 계산하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/RecordGoalSuggestion.kt)
- [x] T077 [US5] `GoalSettingsViewModel`을 만든다. 현재 프로필·`StageState`·대기 예약·마지막 유효 측정을 관찰하고, `GoalInputValidator` 검사 후 `GoalSettingsRepository.apply`, 예약 취소를 처리한다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsViewModel.kt)
- [x] T078 [US5] `GoalSettingsScreen`에 편집(축·목표 값·주간 빈도), 월요일 적용 안내, 대기 예약과 적용일, 취소 버튼을 더한다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreen.kt)
- [x] T079 [US5] 설정에서 WEIGHT로 바꿀 때 현재 체중이 없으면 스토리 4의 `WeightGoalSection`으로 체중을 먼저 받고 `GoalSettingsRepository.apply`에 함께 넘긴다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreen.kt)
- [x] T080 [US5] 설정에서 RECORD 목표 기록을 비우면 `RecordGoalSuggestion` 결과를 목표 기록 자리에 추천값으로 보여 주고, 사용자가 고를 때만 입력에 넣는다. 스테이지 전 즉시 적용과 예약 경로 모두 같다. `GoalSettingsUiState.recordSuggestionMs`(T077)와 `GoalEditor`의 추천 칩(T078)으로 구현했다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreen.kt)
- [x] T081 [US5] 서버 `GoalInputPolicy`를 001 `foundation:sync`의 목표 변경 예약 저장 전에 호출한다. T094 `GoalChangeRangePolicy`(`FoundationSyncHook`)가 이미 하므로 새 코드는 없다 (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java)
- [x] T095 [P] [US5] `GoalChangePlannerTest`를 FR-018 개정(2026-10-21)에 맞춘다: 스테이지가 있어도 축·목표 값·목표 거리는 즉시 patch, 주간 빈도만 `WEEKLY_FREQUENCY` 예약, 대기 `AXIS`·`GOAL` 예약은 함께 취소, 한 번 저장에 patch와 주간 빈도 예약이 같이 담김, 목표 값 비우기는 patch(`goal=null`)로 허용 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/onboarding/GoalChangePlannerTest.kt)
- [x] T096 [US5] `GoalChangePlan`·`GoalChangePlanner`를 고친다: patch·취소·주간 빈도 예약을 한 계획에 담고, `Rejected`와 `cancelGroup`(축·목표 예약 묶음)은 개정 전 대기 예약 정리용으로만 남기거나 지운다(research R5·R6) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/GoalChangePlanner.kt)
- [x] T097 [US5] `GoalSettingsRepositoryImpl.apply`가 patch·취소·예약을 한 Room 트랜잭션으로 적용하게 고치고 Room 테스트를 맞춘다. 001 T153 전에는 스테이지 있는 계정의 축·목표 patch가 로컬 422라 해당 테스트는 `@Ignore`로 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/GoalSettingsRepositoryImpl.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/GoalSettingsRepositoryImplTest.kt)
- [x] T098 [US5] 설정 화면·ViewModel을 고친다: 축·목표 예약 표시와 묶음 취소를 빼고 주간 빈도 예약만 보여 주며, 스테이지가 있으면 "주간 빈도는 다음 주 월요일부터 적용돼요"(AS1)를 보여 준다. 저장 결과 안내도 바로 적용·주간 빈도 예약을 나눠 보여 준다. UI 테스트를 맞춘다 (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/, android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreenTest.kt)
- [x] T099 [US5] 서버 `GoalChangeReservationPolicyTest`를 001 T153·T156 반영 뒤 기준으로 고친다: 스테이지 있는 계정의 `PATCH /me/profile {axis, goal}`은 범위 안이면 200·범위 밖이면 422 `GoalValidationCode`, `{weeklyFrequency}`는 422 `RESERVATION_REQUIRED` (server/src/test/java/com/learnrun/onboarding/GoalChangeReservationPolicyTest.java)
- [x] T103 [US5] 설정 UI·Room 테스트에 WEIGHT 변경을 더한다: 설정에서 체중 줄이기를 고를 수 있고 현재 체중이 없으면 체중 입력을 먼저 받으며, `GoalSettingsRepositoryImpl.apply`가 체중 입력이 있으면 `addManual(input, GOAL_CHANGE)`를 같은 트랜잭션에서 부른다. 설정 요약은 "체중 줄이기 · 목표 OOkg"(T070·T073 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/GoalSettingsRepositoryImplTest.kt, android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreenTest.kt)
- [x] T196 [P] [US5] 서버 고정 시간 상한을 120분에서 240분으로 올린다: `GoalInputPolicy.DURATION_MAX_MINUTES`, `JourneyLadder.MAX_DURATION_MS`, `StageRules` 두 곳의 7200000, `StageRuleValidator` 검사, `stage_ladders` CHECK 제약을 14400000으로 넓히는 V57 마이그레이션(데이터 변경 없음), 공유 golden case(`shared/onboarding/goal-input-cases.json`, `shared/stage/stage-rule-cases.json`)의 상한 케이스와 서버 테스트를 맞춘다(002 FR-006, 004 FR-010) (server/src/main/java/com/learnrun/onboarding/GoalInputPolicy.java, server/src/main/java/com/learnrun/stage/rule/, server/src/main/resources/db/migration/V57__duration_cap_240.sql, shared/) (S15P31E104-646)
- [x] T197 [P] [US5] 앱 고정 시간 상한을 240분으로 올린다: `OnboardingRules.DURATION_MINUTES = 10..240`, `StageRuleConfig.maxDurationMs = 14_400_000`, 상한 fixture와 도메인 테스트(온보딩 검증·사다리 상한)를 맞춘다. 입력 칸은 세 자리 그대로다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/onboarding/OnboardingRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleConfig.kt, android/core/fixtures/) (S15P31E104-646)
- [x] T198 [P] [US5] designsystem을 시안에 맞춘다: `SettingsObject`에 거리 고정용 결승 깃발(천 고정, 깃대가 km ÷ 42.195만큼 아래부터 참, 88% 크기·위 여백·받침대 아래 그림자, 숫자는 소수 첫째 자리·28sp, 단위 15sp)을 더하고, 스톱워치는 분 ÷ 240으로 채우며, 값이 비면 숫자 자리에 "–"와 단위를 보인다. 축이나 소품이 바뀌어 새로 그릴 때는 채움 애니메이션 없이 그 값으로, 같은 축에서 값이 바뀔 때만 깃대·스톱워치 모두 `motion.enter`로 차오른다. `LearnRunTextField`에 값 바로 옆 단위(숫자 `numberMedium`·단위 `label`, 바닥선 맞춤)와 작은 안내 글자(빈 칸일 때 단위 숨김) 모양을 더하고 상태별 `@Preview`를 붙인다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/diorama/SettingsObject.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunTextField.kt) (S15P31E104-646)
- [x] T199 [US5] 운동 목표 설정 화면을 시안에 맞춘다: 카드 제목 "목표 설정", 축 아래 설명은 `LearnRunInsetTile` 모양 칸에 "매일 **10분** 달리기"/"매일 **5km** 달리기"(값만 굵은 주요 글자색, 비면 "–"), 고정값 카드와 목표 카드를 따로 두고 카드 제목은 모두 `title`, 고정 칸의 빈 칸 안내 글자는 범위("10 ~ 240분, 5분 단위로 입력해 주세요", "1 ~ 42.2km, 0.1km 단위로 입력해 주세요"), 거리 프리셋 칩 4칸 같은 폭, 고정 시간·고정 거리는 늘 "필수", 목표 거리·목표 기록은 유효 측정이 있을 때만 "필수"(첫 측정 전과 온보딩은 선택)이고, 빈 목표 칸의 회색 안내 글자는 측정 VDOT로 지금 고정값에 맞춰 환산한 예상 기록(분 올림)·예상 거리(0.1km 내림)이며 빈 칸 오류는 사용자가 값을 지운 뒤에만 보이며 비어 있으면 저장 잠금, 화면을 바꿔도 값을 채우지 않음, 실력 측정 카드는 제목 "실력 재측정"만 (T078 변경) (android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/settings/, android/feature/onboarding/src/main/kotlin/com/learnrun/feature/onboarding/goal/GoalScreen.kt, android/feature/onboarding/src/main/res/values/strings.xml) (S15P31E104-646)
- [x] T200 [US5] 설정 화면 UI 테스트를 T199에 맞춘다: 카드 제목·설명 문장, 네 칸 필수 알약, 값을 지웠을 때만 오류와 저장 잠금, 실력 재측정 제목, 거리 고정 깃발 소품 (T073 변경) (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/settings/GoalSettingsScreenTest.kt) (S15P31E104-646)
- [x] T201 [P] [US5] 고정 시간 상한 240분과 설정 화면 필수 규칙을 문서에 반영한다: 002 spec FR-006·FR-028·Clarifications와 research R13·data-model·계약, 001 data-model 상한 설명, 003 spec·research 1단계 상한, 004 spec FR-010·data-model·research·quickstart·`contracts/stage-api.yaml` `fixedDurationMs` maximum, `docs/design/screens.md`의 운동 목표 화면 시안 차이 (specs/, docs/design/screens.md) (S15P31E104-646)

**Checkpoint**: 축·목표 값은 바로 바뀌고, 주간 빈도는 스테이지가 있으면 다음 주 월요일 예약으로 저장되며 예약을 취소할 수 있다(T095~T099는 001 T153·T156 뒤 완료)

---

## Phase 8: Polish & Cross-Cutting Concerns (S15P31E104-119)

**Purpose**: Story를 가로지르는 이어 가기·offline·복원 검증, 실제 011·012·013 연동, 지표 확인

- [x] T082 [P] 온보딩 도중 강제 종료 후 재실행 시 마지막 저장 단계의 다음 화면에서 이어 가는 Compose UI test를 쓴다(SC-006, quickstart 6-1) (android/feature/onboarding/src/androidTest/kotlin/com/learnrun/feature/onboarding/OnboardingResumeTest.kt)
- [x] T083 [P] 비행기 모드로 전체 온보딩 후 네트워크 복구 시 `GET /me/profile`·`GET /me/onboarding` 값이 Room과 같은지, 재설치 후 온보딩이 다시 뜨지 않는지 검증한다(quickstart 6-3·6-4) (android/core/data/src/testFake/kotlin/com/learnrun/core/data/onboarding/OnboardingOfflineSyncTest.kt)
- [x] T084 [P] 클라이언트·서버 `goalInputCases` 결과가 같은지 한 번에 확인하는 Gradle 검증을 묶는다(SC-004). 공용 표에 `codes`를 두고 앱·서버 상수·계약 enum과 같은지, 표본에서 모두 쓰이는지 보며, 한 번에 돌리는 명령은 quickstart 1절에 적는다 (server/src/test/java/com/learnrun/onboarding/GoalInputParityTest.java)
- [x] T085 011·013 구현이 들어오면 fake 대신 실제 `WeightRecordRepository`·`HealthWeightReader`를 Hilt에 연결하고, 012 구현이 들어오면 `LearnRunNavHost.kt`의 자리 표시를 실제 `RunReminderPrompt`로 바꾼다 (android/core/data/src/main/kotlin/com/learnrun/core/data/onboarding/OnboardingDataModule.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T086 실제 011·012 구현으로 통합 테스트를 쓴다: 온보딩 체중 저장 뒤 프로필 `currentWeightKg`가 011 repository로 바뀜, 알림 단계에서 "매일 19:00" 켜기는 `NotificationSettingsRepository.save` 한 번, 건너뛰기는 저장 없음(quickstart 3-4·3-5·4-1) (android/app/src/test/kotlin/com/learnrun/app/onboarding/OnboardingExternalIntegrationTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/WeightGoalSaveTest.kt)
- [x] T087 [P] SC-001·SC-003 집계 SQL을 서버 테스트 데이터로 실행해 확인한다. SC-001 분모를 완료한 사용자에서 온보딩에 들어온 사용자 전체로 고친다(quickstart 3절) (server/src/test/java/com/learnrun/onboarding/OnboardingMetricsQueryTest.java)
- [x] T088 체중·경고 화면 문구를 검토해 식단·칼로리 질문과 의료·영양 진단 표현이 없는지 확인하고 문자열 리소스를 정리한다(FR-013) (android/feature/onboarding/src/main/res/values/strings.xml)
- [ ] T089 quickstart.md의 자동 테스트와 시나리오 표를 `fakeDebug`·`serverDebug`에서 돌리고 결과(통과·실패·보류 사유)를 기록한다 (specs/002-onboarding-goals/verification.md)
- [x] T172 quickstart 시나리오를 2026-11-06 spec에 맞춘다. 2-5의 "1km당 2~15분"을 세계 기록 기준으로 바꾸고, 4-7·5-6의 "목표 없는 시간 사다리"를 시간 고정 30분으로 고치고, US2 AS7(5km 12분 거절)·AS8(빈 목표 → 30분·5km, 프로필 값은 빈 채)을 더한다. T089는 이 뒤에 돌린다 (specs/002-onboarding-goals/quickstart.md)

---

## Dependencies & Execution Order

### Phase Dependencies

- **선행 조건**: 001 Foundational(1.1.0 포함)과 001 US1이 끝나야 한다(모노레포·version catalog, Room database·outbox·`SyncCoordinator`, `ProfileRepository`·`GoalChangeReservation`, `Goal` 하위 필드 선택화, `LearnRunNavHost.kt`·`SettingsScreen.kt`, 가입 흐름, 서버 profile·foundation:sync, Flyway).
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase들. Foundational이 모든 Story를 막는다.
- **US1·US2·US3 (P1)**: Foundational 뒤 시작. 화면 흐름은 US1 → US2 → US3 순서로 이어지지만 각 Story는 `OnboardingFixtures`의 중단 상태로 따로 검증할 수 있다.
- **US4 (P2)**: US2의 `GoalInputValidator`·`GoalProfileMapper`·`GoalScreen`·`GoalInputPolicy` 위에 WEIGHT 규칙을 더한다.
- **US5 (P2)**: US2의 검사·설정 화면, US4의 `WeightGoalSection`(T067)을 쓴다. stage 유무 분기는 001 `SampleRunGenerator`의 `FIRST_VALID`·`INVALID_ASSESSMENT`로 검증한다. 예약의 월요일 적용은 004 책임이라 004 fake rule engine으로 확인한다.
- **Polish (Phase 8)**: 원하는 Story가 끝난 뒤. T085·T086은 011·012·013 구현 뒤.

### 다른 spec 의존

- **001 계약 1.1.0**: `Goal`의 RECORD `targetTimeMs`, WEIGHT `targetWeightKg`·`periodWeeks`가 선택 필드이고 `MeasurementResult.estimatedTargetTimeMs`가 있어야 한다. 002는 이 개정을 전제로 FR-005·FR-010을 spec대로 구현하며 임시 동작을 두지 않는다.
- **001 `SyncCoordinator`**: T016의 온보딩 mutation 전송 순서(프로필 뒤)를 001 종류 순서 규칙에 등록한다.
- **011**: `WeightRecordRepository.addManual(input, ONBOARDING|GOAL_CHANGE)`. 011 T005 port가 들어오면 T091 fake를 만들고, 실제 구현(011 T018)이 들어오기 전까지 그 fake로 검증한다. 그 전에는 체중 저장 경로(T016의 WEIGHT 분기, US4 체중 저장)를 연결하지 않는다.
- **012**: `RunReminderPrompt`·`NotificationSettingsRepository`. 012 구현 전까지 T052의 자리 표시와 T090 `FakeReminderPrompt`로 검증한다.
- **013**: `HealthWeightReader`. 그 전까지 T008 fake로 검증한다.
- **001 T152**: 001 `SyncCoordinator`에 다른 spec mutation을 등록할 지점이 없어 001 tasks에 T152(T053 변경)로 요청했다. 그 전까지 002는 001 코드를 고치지 않고, 온보딩 진행 상태는 Room에만 저장한다(T092에서 전송을 붙인다).
- **001 T156 (출시 조건)**: 001 `ProfileService`에 002 `GoalInputPolicy`를 연결하는 일은 001 소유 파일이라 001 tasks에 T156(T092 변경, S15P31E104-164)으로 요청했다. 그 전에는 서버가 `PATCH /me/profile`의 목표 범위를 검사하지 않아, 주간 빈도를 저장하기 전 온보딩 구간에서 앱을 거치지 않은 범위 밖 값(예: `goal.durationMs=1`)이 저장된다(앱은 `GoalInputValidator`로 검사한다). 온보딩 뒤 목표를 바꾸는 목표 변경 예약(`POST /me/foundation:sync`)은 T094가 001 `FoundationSyncHook`으로 막는다. FR-007의 서버 거절 요구를 채우려면 001 T156과 002 T093이 끝나기 전에는 002 온보딩을 출시하지 않는다.
- **001 T153 (출시 조건)**: 001은 프로필에 `weeklyFrequency`가 있으면 축·목표·목표 거리·주간 빈도 직접 PATCH를 422 `RESERVATION_REQUIRED`로 막는다. 002 순서상 주간 빈도가 목표보다 먼저 저장되므로, 주간 빈도 저장 뒤 목표로 돌아가 다시 저장하면 로컬은 새 목표, 서버는 이전 목표로 어긋나고 거절된 outbox 행이 CONFLICT로 남는다(재현 확인). 잠금 기준을 `stage_states` 존재로 바꾸는 001 T153이 머지되기 전에는 002 온보딩을 출시하지 않는다. 같은 이유로 설정에서 첫 측정 전 목표·주간 빈도를 바로 바꾸는 경로(US5 AS5, `GoalChangePlan.ImmediatePatch`)도 지금은 로컬에서 422 `RESERVATION_REQUIRED`로 막히며, T070의 해당 테스트는 T153 전까지 `@Ignore`다.
- **001 T154·T157 (출시 조건)**: 온보딩 graph 등록·알림 slot·완료 뒤 이동(T052·T055)은 001 T154, 미완료 사용자의 stage 홈·측정·러닝 진입 차단(T056, FR-024)은 001 T157로 넘겼다(S15P31E104-133). 002 쪽 `onboardingGraph`·`observeCompleted()`는 끝났지만, 둘이 머지되기 전에는 앱에서 온보딩에 들어갈 수 없고 FR-024도 채워지지 않으므로 002 온보딩을 출시하지 않는다.
- **FR-018 개정(2026-10-21)**: 축·목표 값을 사다리 유무와 관계없이 바로 적용하도록 바꿨다. 001은 T153(직접 PATCH 잠금을 주간 빈도로 좁힘)·T156(PATCH 목표 범위 검사), 004는 T092(주 중간 축·목표 변경 때 사다리·이번 주 배치 처리 결정과 반영)로 요청했다. 003은 선택 전 변경을 이미 프로필 변경으로 감지하고(003 T040) 재측정 교체 예약 취소 판단은 004 `LadderReplacementRule`이 하므로 따로 요청하지 않았다. 002 T095~T099는 001 T153 뒤에 완료한다.
- **003**: T076·T080의 예상 기록 추천은 003이 저장한 `estimatedTargetTimeMs`가 필요하다. 없으면 추천하지 않는다. 재측정 교체 예약이 목표 변경으로 취소된 뒤의 재선택 안내(FR-022)는 003 스토리 3이 맡는다.
- **004·005·001 권한 흐름**: T052·T055의 앱 연결은 001 T154, T056의 진입 차단은 001 T157이 한다. 대상 destination이 없으면 자리 표시 route로 연결하고, 해당 spec 구현 때 실제 화면으로 바꾼다.

### Within Each User Story

- 테스트 → 도메인 규칙 → 저장(`core/data` repository) → ViewModel → 화면 → 서버 순서
- 같은 파일을 고치는 task(`OnboardingFixtures`, `GoalInputValidator`, `GoalProfileMapper`, `GoalInputPolicy`, `OnboardingProgressService`, `OnboardingRepositoryImpl`, `LearnRunNavHost.kt`, `GoalSettingsScreen`)는 Story 순서대로 한다

### Parallel Opportunities

- Foundational의 domain 모델(T004~T007), fixture(T008·T009·T090·T091), Room(T012), API(T014), 서버 migration·계약 테스트(T018·T019)는 병렬로 진행할 수 있다.
- 각 Story의 테스트 task는 서로 다른 파일이라 병렬로 쓸 수 있다.
- Foundational 뒤 Android 화면 작업과 서버 정책 작업은 사람을 나눠 병렬로 진행할 수 있다.

---

## Parallel Example: User Story 2

```bash
# 테스트를 함께 쓴다
Task: "T033 DefaultRecommenderTest (android/core/domain/src/test/.../DefaultRecommenderTest.kt)"
Task: "T034 GoalInputValidatorTest (android/core/domain/src/test/.../GoalInputValidatorTest.kt)"
Task: "T035 GoalProfileMapperTest (android/core/domain/src/test/.../GoalProfileMapperTest.kt)"
Task: "T036 GoalInputPolicyTest (server/src/test/java/com/learnrun/onboarding/GoalInputPolicyTest.java)"
Task: "T037 GoalScreenTest (android/feature/onboarding/src/androidTest/.../goal/GoalScreenTest.kt)"

# 규칙 구현을 함께 한다
Task: "T038 DefaultRecommender"
Task: "T039 GoalInputValidator"
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다
2. Phase 3 US1을 끝내고 경험·맞춤 질문 저장과 이어 가기를 따로 검증한다
3. 이어서 US2·US3까지 끝내면 온보딩 전체(P1)가 완성된다

### Incremental Delivery

1. Setup + Foundational → 진행 상태 저장·복원
2. US1 → US2 → US3 → 온보딩 완료와 미완료 차단(P1 완료)
3. US4 → 체중 줄이기 목표
4. US5 → 설정에서 목표·주간 빈도 변경과 예약
5. Polish → offline·복원·지표·실제 011·012·013 연동
