Epic: S15P31E104-96

# Tasks: 첫 측정과 시작 스테이지

**Input**: `specs/003-first-assessment/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Foundational(1.1.0 포함) 완료. 003이 쓰는 001 항목은 `RunRepository`, `StageRepository.saveAssessment`·`selectLadder`·`observeReservations`, `MeasurementResult`(`estimatedTargetTimeMs`)·`LadderReservation`·`StageState` 표, nullable `GoalSnapshot.goal`과 선택 `Goal` 하위 필드, `Tracking.segments`(`APP_GAP`), `SampleRunGenerator`, `PhraseRegistry`·`CoachPhraseRuleChecker`·`checkCoachPhrases`, `LearnRunNavHost.kt`·`SettingsScreen.kt`, 서버 `POST /me/runs:sync`·`POST /me/foundation:sync`다. 002 온보딩 프로필 값은 fixture로 대신한다.

**Tests**: SC-002(같은 샘플 → 같은 측정값·같은 스테이지 1 목표)와 FR-010을 위해 측정 계획·종료 판정·측정값·추천·예약 전이는 모두 `core/domain` JUnit5 golden fixture 테스트로 먼저 쓴다. 저장·복구는 Room in-memory, 화면은 Compose UI test, 서버 구조 검증은 Testcontainers, 음성 문구는 `checkCoachPhrases`. 테스트 task는 같은 phase의 구현 task보다 먼저 하고 실패를 확인한 뒤 구현한다.

**Organization**: User Story별로 묶었다. 005·006 없이 001 `SampleRunGenerator`(`FIRST_VALID`, `INVALID_ASSESSMENT`, `PERMISSION_REVOKED`)와 `AssessmentFixtures` 표본 run으로 각 Story를 검증한다. 004의 `LadderRules` 구현과 `LadderReplacementRule`은 fake로 대신한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 고치고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[USk]**: spec.md의 User Story k
- 경로는 저장소 루트 기준 전체 경로를 쓴다

---

## Phase 1: Setup (S15P31E104-97)

**Purpose**: 003 기능 모듈과 서버 패키지 생성. 저장소 전체 초기화와 표 생성은 001이 끝낸 상태다(003 migration 없음).

- [x] T001 `feature/assessment` Android library 모듈을 만들고 `core:domain`·`core:designsystem` 의존성과 Hilt·Compose 플러그인을 설정한다 (android/feature/assessment/build.gradle.kts)
- [x] T002 `:feature:assessment`를 settings에 등록하고 `app` 모듈 의존성에 추가한다 (android/settings.gradle.kts, android/app/build.gradle.kts)
- [x] T003 [P] 서버 `com.learnrun.assessment` 패키지와 테스트 패키지를 만든다 (server/src/main/java/com/learnrun/assessment/, server/src/test/java/com/learnrun/assessment/)

---

## Phase 2: Foundational (S15P31E104-98)

**Purpose**: 모든 Story가 쓰는 초안 값 상수, 값 객체, 저장 port, 004와 나눠 쓰는 `LadderRules` interface, golden fixture 기반, 서버 검증 진입점

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 [P] research R16의 초안 값을 `AssessmentRules` 상수로 모으고 `rulesVersion`을 둔다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRules.kt)
- [x] T005 [P] data-model §5의 값 객체(`AssessmentPlan`·`Segment`, `AssessmentLiveState`, `EndDecision`, `AssessmentHudState`, `MeasurementComputation`, `LadderRecommendation`, `InvalidAdvice`)와 무효 사유 코드 enum을 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/)
- [x] T006 [P] `AssessmentRepository` port(`observePending`, `saveInvalid`, `saveValid`, `choose`, `repropose`, `observeHistory`)와 `PendingAssessment`를 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRepository.kt)
- [x] T007 [P] contracts/android-interfaces.md대로 `LadderRules` interface(`increment`, `clamp`, `nextStageGoal`, `ruleVersion`)와 `GoalStep`을 선언한다. 구현은 004가 한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderRules.kt)
- [x] T008 [P] `LadderRules`를 구현한 `FakeLadderRules`(004 FR-007·FR-010 초안 값: DURATION 2분, DISTANCE 0.3km, RECORD 1분, 시간 1~120분·거리 100m~42.195km·기록 1초 이상)와 `LadderReplacementRule.checkReservation` 대역을 만든다. WEIGHT 사다리 규칙은 2026-10-20 계약 변경으로 제거했다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/FakeLadderRules.kt)
- [x] T009 `AssessmentFixtures` 뼈대를 만든다. seed·clock 고정으로 001 `SampleRunGenerator` run을 조합해 경로 점·멈춤·`Tracking.segments`의 `APP_GAP`·정확도·`RunStart.autoPause`를 지정한 측정 run을 만드는 builder (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [x] T010 [P] 같은 seed·clock이면 `AssessmentFixtures`가 같은 run을 만드는지 테스트를 쓴다 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixturesDeterminismTest.kt)
- [x] T011 `AssessmentRepositoryImpl` 뼈대와 Hilt 바인딩을 만든다. 001 `StageRepository`·`RunRepository`를 주입받고 메서드는 각 Story에서 채운다 (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentDataModule.kt)
- [x] T012 [P] `AssessmentNavGraph`에 `assessment/result/{runId}`, `assessment/recommend/{reservationId}`, `assessment/reassess` destination 자리를 만들고 001 `LearnRunNavHost.kt`에 graph를 등록한다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T013 [P] 서버 `foundation:sync`에서 측정 결과 참조 run이 같은 사용자의 `kind=ASSESSMENT`가 아니면 422 `ASSESSMENT_RUN_REQUIRED`인지 Testcontainers 테스트를 쓴다 (server/src/test/java/com/learnrun/assessment/MeasurementValidationPolicyTest.java)
- [x] T014 서버 `MeasurementValidationPolicy`를 만들어 001 `foundation:sync` 처리에서 측정 결과·사다리 예약 저장 전에 호출하고 `ASSESSMENT_RUN_REQUIRED` 검사를 구현한다. 나머지 코드는 각 Story에서 더한다 (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java)

**Checkpoint**: 규칙 구현과 golden 테스트를 붙일 모델·fixture·저장 진입점이 준비됐다

---

## Phase 3: User Story 1 - 첫 러닝으로 내 실력을 잰다 (Priority: P1) 🎯 MVP (S15P31E104-99)

**Goal**: 경험에 맞는 측정 계획(구성·종료 목표·안전 상한·음성 일정)을 만들고, 진행 중 종료를 판정하고, 끝나면 버틴 시간·거리·편한 페이스·예상 기록과 유효성을 결정적으로 계산한다. 목표가 없는 측정 run도 서버가 받는지 확인하고, 첫 유효 측정 전 stage 화면 잠금과 측정 안내 카드·HUD를 제공한다

**Independent Test**: `AssessmentFixtures` 표본 run을 넣으면 종료 사유와 세 측정값이 기대값 표와 같고, 같은 run을 두 번 계산해도 같다. 목표 없는 측정 run이 sync에서 거절되지 않는다. 잠금 화면에 문구와 측정 시작 버튼이 보인다(quickstart US1 1-1~1-13)

### Tests for User Story 1

- [x] T015 [P] [US1] `AssessmentPlanFactory` 테스트를 쓴다: NEW → `WALK_RUN`·30분, 그 외 `COMFORTABLE`·90분, 세 러닝 축의 종료 목표와 `goalSnapshot.goal`(DURATION·DISTANCE 값 없음 → null, RECORD 목표 기록 없음 → `{RECORD, distanceMeters}`), 신규 WEIGHT 측정 시작 거절, 1분/1분 segment 목록, 음성 cue 일정, stage 유무로 `FIRST`/`REASSESSMENT`, `WATCH` 모드 거절 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactoryTest.kt)
- [x] T016 [P] [US1] `AssessmentEndPolicy` 테스트를 쓴다: USER, 20초 멈춤 시 멈춤 시작 시각으로 `STOP`, 시간 목표는 버틴 시간 기준·거리 목표는 누적 거리 기준 `GOAL`, 경과 시간 기준 `SAFETY_LIMIT`, 20초 미만 멈춤은 계속, `APP_GAP` 20초 이하 계속·초과 `APP_EXIT`, 권한 회수 `PERMISSION_REVOKED`, NEW 걷기 구간은 멈춤 아님 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentEndPolicyTest.kt)
- [x] T017 [P] [US1] 자동 일시정지 꺼짐 테스트를 쓴다: 12분 지점 25초 정지 표본을 `autoPause=false`와 `true`로 만들어 `AssessmentEndPolicy` 종료(`STOP`, 같은 `cutoffAt`)와 `MeasurementCalculator` 결과가 같은지(FR-006) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentStopWithoutAutoPauseTest.kt)
- [x] T018 [P] [US1] `AssessmentFixtures`에 quickstart US1 표본(8분 USER, 5km GOAL, 90분 SAFETY_LIMIT, 12분 지점 25초 정지(자동 일시정지 켜짐·꺼짐), 5분 지점 10초 정지 후 15분 USER, `APP_GAP` 15초·40초, NEW 걷기 중 25초 정지, RECORD 5km 목표에 3km 측정)과 기대 측정값을 채운다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [x] T019 [P] [US1] `MeasurementCalculator` golden 테스트를 쓴다: `sustainedMs`(짧은 멈춤 제외, 20초 이하 `APP_GAP`은 연속 유지·공백 시간 미포함), 거리, 편한 페이스(`WALK_RUN`은 달리기 구간만), `estimatedTargetTimeMs`(RECORD이고 측정 거리 < 목표 거리일 때만, 그 밖에는 null), 유효성과 무효 사유 우선순위(research R6), 같은 run 두 번 계산 시 같은 결과(FR-010, SC-002) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt)
- [x] T020 [P] [US1] 목표 없는 측정의 서버 수용 테스트를 쓴다: `goalSnapshot.goal=null`(DURATION 목표 없음·과거 WEIGHT 측정)과 `{RECORD, distanceMeters}`만 있는 측정 run이 `POST /me/runs:sync`에서, `goal=null`인 측정 결과가 `foundation:sync`에서 거절되지 않는지(001 계약 1.1.0, quickstart 1-13) (server/src/test/java/com/learnrun/assessment/AssessmentGoalSnapshotSyncTest.java)
- [x] T021 [P] [US1] 잠금 화면·안내 카드·HUD Compose UI test를 쓴다: 잠금 문구와 측정 시작 버튼, 나의 기록·설정 접근 가능, 안내 카드의 구성·종료 조건·안전 상한·목표 없음 안내, HUD의 남은 목표 또는 안전 상한까지 남은 시간과 "더 이상 못 뛰겠어요" (android/feature/assessment/src/androidTest/kotlin/com/learnrun/feature/assessment/AssessmentEntryUiTest.kt)

### Implementation for User Story 1

- [x] T022 [US1] `AssessmentPlanFactory`를 구현한다. 시작 시 축·종료 목표·안전 상한을 확정하고 segment·음성 cue를 미리 만든다. 목표가 없거나 일부만 있으면 001 계약 1.1.0대로 `goal=null` 또는 아는 필드만 채운 `Goal`을 쓴다(research R3) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactory.kt)
- [x] T023 [US1] `AssessmentPlan` → 001 `StartRequest`(`kind=ASSESSMENT`, `goalSnapshot`, `safetyLimitMs`, `checkIn=null`, stage 관련 필드 null) 변환을 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentStartMapper.kt)
- [x] T024 [US1] `AssessmentEndPolicy.evaluate`를 O(1)로 구현하고 `Continue`에는 `AssessmentHudState`를 채운다. 멈춤은 자동 일시정지 설정과 무관하게 `stoppedSinceMs`로 판단한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentEndPolicy.kt)
- [x] T025 [P] [US1] `ExpectedRecord.of(편한 페이스, 목표 거리)`를 구현한다. 초 단위 올림 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ExpectedRecord.kt)
- [x] T026 [US1] `MeasurementCalculator.compute`를 구현한다. `Tracking.segments`의 `APP_GAP`을 research R5대로 처리하고, RECORD 측정 거리가 목표 거리보다 짧으면 `ExpectedRecord`로 `estimatedTargetTimeMs`를 채운다. 신호 불량 판정은 006 기준을 쓰고 확정 전에는 정확도 20m 초과를 임시 기준으로 둔다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt)
- [x] T027 [P] [US1] 측정 음성 phrase key(`assessment.start`, `assessment.segment.run`, `assessment.segment.walk`, `assessment.goal_reached`, `assessment.safety_limit`, `assessment.stopped`)를 001 `PhraseRegistry`에 등록하고 `checkCoachPhrases`를 통과시킨다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPhrases.kt)
- [x] T028 [P] [US1] 005 측정 모드 시작 화면 상단에 들어갈 `FirstAssessmentGuideCard(plan)`를 만든다. 스테이지 순서·목표 페이스 범위는 넣지 않는다. 화면에 붙이는 일은 005가 한다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/guide/FirstAssessmentGuideCard.kt)
- [x] T029 [P] [US1] 006 추적 화면에 넣을 `AssessmentHud`를 만든다. 경과·거리·현재 페이스·남은 값·걷기/달리기 구간과 "더 이상 못 뛰겠어요" 버튼 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/hud/AssessmentHud.kt)
- [x] T030 [P] [US1] 004 홈에 넣을 `StageLockedContent(onStart)`를 만든다. "첫 측정 후 내 수준과 목표에 맞게 스테이지를 구성합니다"와 측정 시작 버튼. 이동은 app 모듈 route 콜백으로 하고 자유 러닝 진입점은 두지 않는다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/locked/StageLockedContent.kt)
- [ ] T079 [US1] 무효 기준 이동 시간을 3분에서 10분으로 올린다. `AssessmentRules.MIN_MOVING_MS`·`RULES_VERSION`, `InvalidAdvice`의 "3분 이상 달려요" 안내, 무효 표본(이동 2분 50초 → 10분 미만 값)과 10분 미만이 된 유효 표본(`USER_8MIN` 등)의 기대값, `MeasurementCalculatorTest`·`InvalidStreakAdvisorTest`를 함께 고친다(FR-009, FR-021) (T018·T019·T026·T045·T052 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/InvalidAdvice.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/)
- [ ] T080 [US1] `MeasurementComputation`에 `longestRunMs`·`longestRunMeters`를 더하고 `MeasurementCalculator`가 `WALK_RUN` 측정에서 멈춤으로 끊긴 달리기 구간 중 가장 긴 것을 run 샘플로 계산하게 한다(걷기 구간 제외, 그 밖의 구성은 null, 저장하지 않고 다시 계산). 처음 달려요 표본과 golden 테스트를 더한다(FR-010, FR-013, data-model §5) (T019·T026 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/MeasurementComputation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [ ] T081 [US1] `ExpectedRecord.of(measuredDistanceMeters, measuredMs, targetDistanceMeters)`를 편한 페이스 비례식 대신 측정 기록의 VDOT로 환산한 예상 기록(초 올림)으로 바꾸고, `MeasurementCalculator`는 프로필 목표가 RECORD이고 측정 거리 < 목표 거리일 때만 `estimatedTargetTimeMs`를 채운다. VDOT 식은 004 T103 `VdotCalculator`(`JourneyRules.vdot`)를 그대로 쓰고 003에 복제하지 않는다. 004 T103 뒤에 한다(FR-012, research R7·R8) (T025·T026 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ExpectedRecord.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt)
- [ ] T082 [US1] 004 T101로 `ProfileStageTarget`이 시간 고정·거리 고정과 기본 고정값(30분·5km)을 주게 바뀐 뒤에도 `AssessmentPlanFactory`의 종료 목표와 `goalSnapshot.goal`은 프로필 목표 종류·값(RECORD는 목표 거리, 값이 없으면 안전 상한)으로 잡고 WEIGHT는 목표 없는 시간 측정으로 두게 고친다. `AssessmentPlanFactoryTest`에 목표 값이 빈 DURATION·DISTANCE가 기본 고정값에서 끝나지 않는 경우를 더한다(FR-002, research R3) (T022·T075 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactory.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactoryTest.kt)

**Checkpoint**: 표본 run만으로 측정 계획·종료·측정값·유효성이 재현되고, 목표 없는 측정을 서버가 받으며, 첫 측정 전 진입 화면 요소가 준비됐다

---

## Phase 4: User Story 2 - 체감 강도를 말하고 내 스테이지 사다리를 받는다 (Priority: P1) (S15P31E104-100)

**Goal**: 유효 측정 뒤 체감 강도를 받고 1단계 목표·이유·페이스 범위를 추천하며, "기본으로 시작"/"조금 쉽게" 선택으로 첫 `StageState`를 만든다

**Independent Test**: 세 러닝 축의 표본 측정값과 체감 강도로 추천값이 quickstart US2 2-2~2-5와 같고, 선택하면 `LadderReservation`이 `APPLIED`, `StageState`가 1단계로 생긴다. 2-6의 WEIGHT 목표로는 새 측정을 시작하거나 사다리를 추천·저장하지 않는다. 체감 강도 전 앱을 꺼도 같은 값으로 이어 간다

### Tests for User Story 2

- [x] T031 [P] [US2] `AssessmentFixtures`에 추천 golden 표본(DURATION 20분 체감 3·4, DISTANCE 300m 체감 5, RECORD 5km·3km 측정 6:00/km 체감 2)과 기대 1단계 목표·이유·페이스 범위를 채운다. 과거 WEIGHT 2.4km 표본은 2026-10-20 체중 사다리 제외에 따라 제거했다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [x] T032 [P] [US2] `FakeLadderRules`를 넣은 `LadderRecommender` golden 테스트를 쓴다: 80%·+5%(`ExpectedRecord`) 기본값, 체감 4~5 한 칸 쉽게, "조금 쉽게" 한 칸 더, 단계마다 범위 맞춤, 분·10m 내림과 초 올림 후 재범위, 페이스 ±15초/km, 이유 문구, 같은 입력 같은 출력(SC-002). 2026-10-20 계약 변경에 따라 WEIGHT 사다리 거절도 검증한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/LadderRecommenderTest.kt)
- [x] T033 [P] [US2] 첫 측정 예약 전이 테스트를 쓴다: 새 `AWAITING_SELECTION` 생성 시 이전 대기 취소, 선택 시 `APPLIED`, 선택 전 축·목표 즉시 변경 시(`checkReservation` 대역이 `Cancel`) 대기 `CANCELLED` 후 같은 `measurementId`로 새 제안, 주간 빈도만 바뀌면(`Keep`) 유지 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyFirstTest.kt)
- [x] T034 [P] [US2] Room in-memory 테스트를 쓴다: `saveValid`가 `MeasurementResult`(체감 강도·`estimatedTargetTimeMs` 포함)와 `AWAITING_SELECTION` 예약을 저장, 첫 측정 `choose`가 같은 트랜잭션에서 `StageState`(현재 1, 목표, 페이스, `assessmentId`)를 만듦, 결과 없는 종료 `ASSESSMENT` run을 `observePending`이 체감 강도 대기로 돌려줌(research R11) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryFirstTest.kt)
- [x] T035 [P] [US2] 서버 테스트를 쓴다: 422 `EXERTION_MISMATCH`, `FIRST_AFTER_STAGE`, `KEEP_NOT_ALLOWED` (server/src/test/java/com/learnrun/assessment/FirstAssessmentValidationTest.java)
- [x] T036 [P] [US2] 결과·제안 화면 Compose UI test를 쓴다: 측정값 셋과 토끼 표정 5단계, 고르기 전 다음 불가, 1단계 목표·이유·페이스, 기본/조금 쉽게 선택 후 004 홈에 1단계 표시 (android/feature/assessment/src/androidTest/kotlin/com/learnrun/feature/assessment/FirstLadderFlowTest.kt)

### Implementation for User Story 2

- [x] T037 [US2] `LadderRecommender`를 구현한다. 증가분·범위는 주입받은 `LadderRules`에서 읽고 수치를 복제하지 않는다. RECORD 기본값은 `ExpectedRecord`를 쓴다. 이유 문구 key는 `AssessmentPhrases`에 더해 코치 규칙 검사를 통과시킨다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/LadderRecommender.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPhrases.kt)
- [x] T038 [US2] `ReservationPolicy.onNewSelection`의 첫 측정 전이(대기 생성·취소·적용)를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt)
- [x] T039 [US2] `AssessmentRepositoryImpl`에 `observePending`, `saveValid`(`estimatedTargetTimeMs` 저장 포함), 첫 측정 `choose`(001 `selectLadder`로 `StageState` 생성), `observeHistory`를 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt)
- [x] T040 [US2] 선택 전 적용 중인 축·목표 값이 바뀌면 대기 예약을 취소하고 같은 측정값으로 새 제안을 만드는 관찰자를 구현한다. 바뀌었는지는 004 `LadderReplacementRule.checkReservation`으로 판단하고 같은 규칙을 003에 두지 않는다(FR-002, 002 FR-019) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresher.kt)
- [x] T041 [US2] 측정 결과 화면과 ViewModel을 만든다. 세 측정값, 체감 강도 5단계(1 거뜬해요 ~ 5 한계예요), 선택 전 다음 막기, 재실행 시 체감 강도부터 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultViewModel.kt)
- [x] T042 [US2] 첫 측정 사다리 제안 화면과 ViewModel을 만든다. 스테이지 1 목표·이유·페이스 범위, "기본으로 시작"/"조금 쉽게" (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModel.kt)
- [x] T043 [US2] `StageLockedContent`에 유효 측정 뒤 선택 전 상태("이어서 시작 강도 고르기" → 제안 화면)를 더하고 `AssessmentNavGraph`에 결과·제안 화면을 연결한다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/locked/StageLockedContent.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt)
- [x] T044 [US2] 서버 `MeasurementValidationPolicy`에 `EXERTION_MISMATCH`, `FIRST_AFTER_STAGE`, `KEEP_NOT_ALLOWED` 검사를 더한다 (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java)
- [x] T068 [US2] WEIGHT 사다리 추천·golden 표본을 제거하고 거절 테스트를 추가한다. 신규 WEIGHT 측정 시작과 과거 run의 추천·재제안을 거절하고 결과 재개 후보에서도 제외한다. 세 러닝 축은 유지한다 (T008·T015·T031·T032·T037 변경) (S15P31E104-163)
- [ ] T083 [US2] 003이 쓰던 `LadderRules`를 004 `JourneyRules`(004 T108)로 바꾼다. `AssessmentDataModule` 바인딩, `ProposalWriter`·`AssessmentRepositoryImpl`·`PendingProposalRefresher`의 의존과 003 테스트의 `FakeLadderRules`를 `FakeJourneyRules`로 옮긴다. `LadderRules.kt`·`DefaultLadderRules`·`FakeLadderRules` 삭제와 `StageRuleEngineImpl`의 `LadderRecommender.easier` 호출 제거는 004 T108·T110이 한다(FR-012, 004 stage-interfaces §5) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/)
- [ ] T084 [P] [US2] 003 추천 표본을 새 규칙으로 바꾼다(기대 수치는 004 T105·T107 golden과 같은 값을 쓴다): 시간 고정 30분·3km/20분 → 늘리기 1단계 "30분 동안 3.97km"(7:33/km), 거리 고정 10km·4km/26분 → 줄이기 1단계 75:59, 1단계 페이스가 8:30/km보다 느린 시간·거리 고정 → 버티기(측정값 × 0.9), 처음 달려요 → 버티기(가장 긴 달리기 구간 × 0.9), 버티기 1단계가 고정값 이상이면 기본 경로, 체감 4·5와 1~3이 같은 결과, WEIGHT 프로필 → 시간 고정 30분, 상한 120분·42.195km 맞춤, 페이스 범위 중심(늘리기·줄이기·버티기)과 ±15초/km(FR-012, FR-013, US2 AS2~AS7) (T031 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [ ] T085 [P] [US2] `LadderRecommenderTest`를 `FakeJourneyRules`로 다시 쓴다: 80%·+5%·체감 강도 보정·"조금 쉽게" 검증을 지우고, `JourneyRules.firstJourney` 결과(`JourneyPreview`)가 여정 종류·고정값·1단계 목표·페이스 범위로 그대로 옮겨지는지, 이유 템플릿(늘리기·줄이기, 버티기), 같은 입력 같은 출력(SC-002), 체감 강도가 결과에 영향 없음을 본다. 1단계 수치 golden은 004 T107이 맡는다 (T032 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/LadderRecommenderTest.kt)
- [ ] T086 [US2] `LadderRecommendation`을 `kind`(001 `JourneyKind`)·`fixedValue`·`firstGoal`·`reason`·`pace`로 바꾸고(`easedByExertion`·`easierGoal` 제거) `LadderRecommender.recommend`가 1단계 목표를 직접 계산하지 않고 004 `JourneyRules.firstJourney(measurement, target: ProfileStageTarget)` 결과에 이유 한 줄을 붙여 돌려주게 다시 구현한다. `easier()`와 `AssessmentRules`의 `RECOMMEND_RATIO`·`RECORD_MARGIN_RATIO`·`EASE_EXERTION`을 지우고(0.9·8:30/km는 004 T100 `StageRuleConfig`에 있다), 이유 템플릿 phrase key를 코치 규칙 검사에 통과시킨다. 001 `JourneyKind`와 004 T107·T108이 먼저 있어야 한다(FR-011, FR-012, FR-013, research R8) (T037 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/LadderRecommendation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/LadderRecommender.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPhrases.kt)
- [ ] T087 [US2] 첫 여정 저장 흐름을 "시작" 하나로 바꾼다. `AssessmentRepository`의 `choose(reservationId, choice)`를 `start(reservationId)`로 바꾸고, `ProposalWriter`·`AssessmentRepositoryImpl`은 `choice`를 쓰지 않으며 `selectedFirstGoal=recommendedFirstGoal`, `startStageNumber=1`, 여정 종류를 001 필드에 남긴다. `LadderProposal.easierGoal`을 지우고 `ReservationPolicyFirstTest`·`AssessmentRepositoryFirstTest`를 맞춘다. 001 `LadderReservation` 필드 정리(choice 제거 등)를 따른다(FR-015, FR-016, data-model §3·§4) (T033·T034·T038·T039 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRepository.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/ProposalWriter.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyFirstTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryFirstTest.kt)
- [ ] T088 [US2] `PendingProposalRefresher`가 004 `LadderReplacementRule.checkReservation` 대신 추천 기록의 축·고정값·목표 기록을 `ProfileStageTarget.of(profile)`과 비교해 바뀌었으면 대기 제안을 `CANCELLED`하고 같은 `measurementId`로 다시 판단하게 한다. 주간 빈도만 바뀌면 그대로 둔다. `PendingProposalRefresherTest`를 맞춘다(FR-020, 002 FR-019, research R9) (T040·T070·T076 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresher.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresherTest.kt)
- [ ] T089 [US2] 첫 여정 화면으로 바꾼다. 구현 전 `docs/design/screens.md`의 노드를 확인한다. 여정 종류(늘리기 / 줄이기 / 버티기)·1단계 목표·이유·목표 페이스 범위와 "시작" 버튼 하나만 두고 "기본으로 시작"/"조금 쉽게"를 지운다. ViewModel은 `start`를 부르고, `FirstLadderFlowTest`·`LadderRecommendViewModelTest`를 맞춘다(FR-013, FR-015, US2 AS2·AS8·AS9) (T036·T042 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModel.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/FirstLadderFlowTest.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModelTest.kt)
- [ ] T090 [US2] `StageLockedContent`의 유효 측정 뒤 미확정 상태 문구를 "이어서 시작 강도 고르기"에서 "이어서 첫 여정 시작하기"로 바꾸고 UI 테스트를 맞춘다(FR-016) (T043 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/locked/StageLockedContent.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/AssessmentEntryUiTest.kt)
- [ ] T091 [US2] 서버 `MeasurementValidationPolicy`에서 `RESERVED` 하나 제한 검사를 지우고, `choice=KEEP`이나 `RESERVED`·`KEPT` 상태가 오면 `RESERVATION_TRANSITION_INVALID`로 거절한다. `FirstAssessmentValidationTest`의 `KEEP_NOT_ALLOWED` 기대를 바꾼다. 001 `FoundationTransitions`의 `KEEP_NOT_ALLOWED` 정리는 001·004 쪽 작업이다(contracts/README.md, research R13) (T035·T044 변경) (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java, server/src/test/java/com/learnrun/assessment/FirstAssessmentValidationTest.java)

**Checkpoint**: 첫 측정부터 첫 `StageState` 생성까지 006·004 없이 동작한다

---

## Phase 5: User Story 3 - 측정이 무효면 다시 재고, 나중에 다시 재서 사다리를 새로 짠다 (Priority: P2) (S15P31E104-101)

**Goal**: 무효 측정은 이유·해결 방법과 "다시 재기"만 보여 주고 3회 연속이면 사유별 안내를 강조한다. stage가 있으면 "실력 재기"로 재측정하고 "새로 짜기"(예약) 또는 "지금 스테이지 유지"를 고른다. 목표가 바뀌어 예약이 취소되면 다시 고르도록 안내한다

**Independent Test**: 무효 표본은 체감 강도 없이 무효 안내만 나오고 잠금이 유지된다. 재측정 뒤 새로 짜기는 `RESERVED`, 유지는 `KEPT`이고 선택 전 stage가 바뀌지 않는다. 교체가 적용돼도 이전 러닝·XP·연속 기록·단계 기록은 그대로다. 목표 변경으로 취소되면 재선택 안내에서 새 제안으로 간다(quickstart US3 3-1~3-12)

### Tests for User Story 3

- [x] T045 [P] [US3] `AssessmentFixtures`에 무효 표본(이동 2분 50초, 280m, 정확도 30m 점 60%, 권한 회수, STOP+SHORT_DISTANCE 3연속)을 채운다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt)
- [x] T046 [P] [US3] `InvalidStreakAdvisor` 테스트를 쓴다: 마지막 유효 이후 무효 수, 3회 이상 강조, `POOR_GPS` 안내, STOP+시간·거리 부족이면 "걷기는 멈춤이 아니에요"와 1분/1분 권유, 구성은 바꾸지 않음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/InvalidStreakAdvisorTest.kt)
- [x] T047 [P] [US3] 재측정 예약 전이 테스트를 쓴다: 새로 짜기 `RESERVED`·이전 `RESERVED` 취소, 유지 `KEPT`·이전 `RESERVED` 취소, 무효·미선택은 기존 예약 유지, `startStageNumber=null`. 축·목표 불일치 취소는 004 판단이라 여기서 다루지 않는다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyReassessTest.kt)
- [x] T048 [P] [US3] Room in-memory 테스트를 쓴다: `saveInvalid`가 종료 즉시 `valid=false`·체감 강도 null로 저장하고 예약을 만들거나 바꾸지 않음, 재측정 `choose`가 `StageState`를 덮어쓰지 않음, `repropose`가 취소된 예약의 `measurementId`와 지금 적용 중인 축·목표로 새 `AWAITING_SELECTION`을 만듦 (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryReassessTest.kt)
- [x] T049 [P] [US3] FR-020 보존 테스트를 쓴다: 현재 스테이지 8에서 새로 짜기 → 004 fake `prepareStart`로 `APPLIED`된 뒤에도 이전 run·스테이지 기록(001)과 012 fake의 XP·연속 기록 값이 그대로이고, 측정 결과가 이력에 남는지 (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReassessmentPreservesHistoryTest.kt)
- [x] T050 [P] [US3] 서버 테스트를 쓴다: 422 `INVALID_REASON_MISMATCH`, `RESERVATION_TRANSITION_INVALID`, `INVALID_MEASUREMENT_RESERVATION` (server/src/test/java/com/learnrun/assessment/ReassessmentValidationTest.java)
- [x] T051 [P] [US3] 무효 결과·재측정 제안·재선택 안내 Compose UI test를 쓴다: 무효 시 "다시 재기"만, `POOR_GPS` 문구, 3연속 강조, 재측정 제안의 적용 축·목표와 "선택 후 다음 러닝부터 적용", 새로 짜기(기본/조금 쉽게)·지금 스테이지 유지, `ReselectionNotice`의 "다시 고르기"가 새 제안 화면으로 이동 (android/feature/assessment/src/androidTest/kotlin/com/learnrun/feature/assessment/InvalidAndReassessFlowTest.kt)

### Implementation for User Story 3

- [x] T052 [US3] `InvalidStreakAdvisor`를 구현한다(research R12) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/InvalidStreakAdvisor.kt)
- [x] T053 [US3] `ReservationPolicy`에 재측정 전이(예약 생성, 유지 선택 시 앞선 `RESERVED` 취소, 무효·미선택 무시)를 구현한다(research R9·R10) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt)
- [x] T054 [US3] `AssessmentRepositoryImpl`에 `saveInvalid`, 재측정 `choose`(`RESERVED`/`KEPT`, 이전 예약 취소), `repropose`를 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt)
- [x] T055 [US3] 무효 결과 화면을 만든다. 사유별 이유·해결 방법, "다시 재기"만, `InvalidAdvice` 강조 표시, 첫 유효 측정 전 잠금 유지 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/InvalidResultScreen.kt)
- [x] T056 [US3] 제안 화면에 재측정 모드를 더한다. 적용할 축·목표 값, "선택 후 다음 러닝부터 적용", 새로 짜기(기본/조금 쉽게)·지금 스테이지 유지 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModel.kt)
- [x] T057 [US3] `ReselectionNotice(onReselect)`와 ViewModel을 만든다. "목표가 바뀌어 예약한 새 사다리를 취소했어요. 바뀐 목표로 다시 골라요"와 "다시 고르기". 누르면 최근 취소된 재측정 예약으로 `repropose`를 부르고 `assessment/recommend/{reservationId}`로 보낸다(FR-020, AS8) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/reselect/ReselectionNotice.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/reselect/ReselectionViewModel.kt)
- [x] T058 [US3] `assessment/reassess` 진입을 만들고 001 설정 화면 "목표·러닝"의 "실력 재기"와 011 나의 기록 진입점을 `LearnRunNavHost.kt` route로 연결한다. 재측정 권유 알림은 만들지 않는다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt)
- [x] T059 [US3] `LearnRunNavHost.kt`에서 004 `TodayRunPlan.reselectionRequired`가 true일 때 스테이지 홈 slot에 `ReselectionNotice`를 넣는다. 004 slot이 없으면 004에 요청하고 그 전까지 자리 표시로 둔다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T060 [US3] 서버 `MeasurementValidationPolicy`에 `INVALID_REASON_MISMATCH`, `RESERVATION_TRANSITION_INVALID`, `INVALID_MEASUREMENT_RESERVATION` 검사를 더한다 (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java)
- [x] T077 [US3] 무효 결과 화면에서 "측정이 인정되지 않았어요" 알약을 빼고 지도 높이(390:300 → 390:220)와 간격을 줄여 첫 화면에 "다시 재기"까지 보이게 한다 (T055 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/InvalidResultScreen.kt, InvalidResultMapTest.kt) (S15P31E104-365)
- [x] T078 [US3] 측정 결과 화면(`assessment/result/{runId}`, 무효 결과 포함)에서 하단 탭을 숨겨 측정 흐름 중에 다른 탭으로 빠지지 않게 한다 (T055 변경) (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/test/kotlin/com/learnrun/app/navigation/AssessmentFinishNavigationTest.kt) (S15P31E104-365)
- [ ] T092 [P] [US3] `ReassessmentEvaluator` 테스트를 쓴다: 004 `ReassessmentLevelRule` 대역이 `AtStage(7)`을 주면 `Level(7)`이고 stage는 그대로, `BelowFirstStage(proposal)`이면 그 미리보기로 만든 `ProposeNewJourney`(이유 한 줄 포함), 체감 강도 무관. 수준 계산 수치(0.9 없는 VDOT 환산, 버티기는 쉬지 않고 달린 시간·거리)는 004 테스트가 맡는다(FR-019, US3 AS4·AS5) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReassessmentEvaluatorTest.kt)
- [ ] T093 [US3] `ReassessmentOutcome`(`Level(stageNumber)` / `ProposeNewJourney(recommendation)`)과 `ReassessmentEvaluator`를 구현한다. 수준과 새 여정 미리보기는 004 `ReassessmentLevelRule.evaluate(ladder, state, measurement)`(004 stage-interfaces §6, 004 tasks)에서 받고 003은 결과를 화면 값으로 옮기기만 한다(FR-019, data-model §5) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/ReassessmentOutcome.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReassessmentEvaluator.kt)
- [ ] T094 [US3] `ReservationPolicy`의 재측정 전이를 바꾼다: `RESERVED`·`KEPT`를 없애고, 수준이 1단계 이상이면 추천 기록을 만들지 않으며, `AWAITING_SELECTION`은 "새 여정 시작"이면 `APPLIED`, "지금 여정 계속"·축·목표 변경·새 유효 측정이면 `CANCELLED`, 무효 측정은 아무것도 바꾸지 않는다. `ReservationPolicyReassessTest`를 다시 쓴다(FR-019, FR-020, data-model §3) (T047·T053 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyReassessTest.kt)
- [ ] T095 [US3] `AssessmentRepositoryImpl`의 재측정 저장을 바꾼다: `saveValid`는 `ReassessmentEvaluator` 결과가 `Level`이면 측정 결과만 저장하고 null을 돌려주며, `observeReassessmentOutcome(runId)`를 더한다. 재측정 `start`는 한 Room 트랜잭션에서 지금 여정을 끝내고 새 `ladderId`·`currentStageNumber=1` 여정을 만들고, `dismiss`는 제안을 닫는다. `repropose`와 재측정 `choose`(`RESERVED`/`KEPT`)를 지운다. 여정 종료·생성 저장은 001 `StageRepository`와 004 여정 저장 변경을 따른다. `AssessmentRepositoryReassessTest`·`ReassessmentPreservesHistoryTest`(번호 잇기 대신 1단계 시작, run·XP·연속 기록·측정 기록 보존)를 맞춘다(FR-019, FR-020) (T048·T049·T054 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryReassessTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReassessmentPreservesHistoryTest.kt)
- [ ] T096 [US3] 재측정 결과 화면을 바꾼다. 구현 전 `docs/design/screens.md`의 노드를 확인한다. 수준이 1단계 이상이면 `assessment/level/{runId}`에서 "지금은 ○단계 수준이에요"만 보여 주고, 1단계 미만이면 제안 화면 재측정 모드에 새 여정 1단계·이유·페이스 범위와 "새 여정 시작"/"지금 여정 계속"을 둔다. "선택 후 다음 러닝부터 적용"·새로 짜기(기본/조금 쉽게)·지금 스테이지 유지를 지우고 `AssessmentNavGraph`·`AssessmentResultViewModel`의 체감 강도 저장 뒤 이동을 나눈다. `InvalidAndReassessFlowTest`·`AssessmentNavGraphTest`를 맞춘다(FR-019, US3 AS4~AS7) (T051·T056 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultViewModel.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/)
- [ ] T097 [US3] `ReselectionNotice`·`ReselectionViewModel`과 테스트를 지우고 `LearnRunNavHost.kt`의 `STAGE_RESELECT` route와 `reselectionRequired` slot 연결을 뺀다. 004 `TodayRunPlan.reselectionRequired` 필드 제거는 004 tasks를 따른다(FR-019, contracts/android-interfaces.md) (T057·T059 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/reselect/, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/ReselectionViewModelTest.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [ ] T098 [US3] `LongRestReassessPrompt(onReassess, onSkip)`를 만든다. "오래 쉬었으니 실력을 다시 재 볼까요?"와 "실력 재기"·"그냥 정하기", 상태별 `@Preview`와 UI 테스트를 붙인다. 앱 안 안내만 하고 푸시는 없다(FR-018, FR-022, US3 AS8) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/longrest/LongRestReassessPrompt.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/LongRestReassessPromptTest.kt)
- [ ] T099 [US3] 004 다음 목표 정하기 화면 slot이 생기면 `LearnRunNavHost.kt`에서 마지막 러닝 종료가 14일 넘게 지났을 때만 `LongRestReassessPrompt`를 넣고, "실력 재기"는 `assessment/reassess`로 보낸다. 여정 도중 홈에는 넣지 않는다. slot이 없으면 004에 요청한다(FR-022, US3 AS8·AS9) (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)

**Checkpoint**: 무효·재측정·재선택 안내 흐름이 004 fake와 함께 동작하고 선택 전 stage가 바뀌지 않는다

---

## Phase 6: Polish & Cross-Cutting Concerns (S15P31E104-102)

**Purpose**: golden 출력의 서버 수용, 다른 spec 연동 확인, 지표 확인

- [x] T061 [P] golden fixture 출력 전체를 `foundation:sync`로 보내 모두 수용되고 `GET /me/foundation` 값이 Room과 같은지 서버 테스트를 쓴다(quickstart 4-4·4-5) (server/src/test/java/com/learnrun/assessment/GoldenSyncAcceptanceTest.java)
- [x] T062 005가 측정 모드 시작 화면에 `AssessmentPlanFactory.create`·`AssessmentStartMapper`·`FirstAssessmentGuideCard(plan)`를 붙이고 워치 단독 모드를 막는지 확인하는 통합 테스트를 쓴다. 카드를 붙이는 구현은 005 몫이다(005 구현 뒤) (android/app/src/test/kotlin/com/learnrun/app/navigation/PreRunAssessmentNavigationTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/PreRunStartRequestFactoryTest.kt, android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/RunModeSectionTest.kt) (S15P31E104-273)
- [x] T063 006 추적 루프가 `AssessmentEndPolicy`·`AssessmentHud`·cue를 쓰고, 종료 후 009 결과 화면을 거쳐 같은 runId의 `assessment/result/{runId}`로 넘어가는지 통합 테스트를 쓴다(006 구현 뒤) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/AssessmentTrackingIntegrationTest.kt, android/app/src/test/kotlin/com/learnrun/app/navigation/AssessmentStartIntegrationTest.kt, AssessmentRunSlotTest.kt, AssessmentFinishNavigationTest.kt) (S15P31E104-273)
- [x] T064 004 실제 `LadderRules`·`LadderReplacementRule`로 바꿔 golden 테스트를 다시 돌리고, `prepareStart`가 `RESERVED` 적용 전 `checkReservation`을 부르고 시작 스테이지 번호를 확정하는지 확인한다(quickstart 3-7, 3-10, 004 구현 뒤) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReservationApplyIntegrationTest.kt) (S15P31E104-273)
- [x] T065 004 홈에 `StageLockedContent`가 들어가 첫 유효 측정 전 사용자 100%에게 잠금이 보이는지 UI test로 확인한다(SC-004, 004 구현 뒤) (android/app/src/test/kotlin/com/learnrun/app/navigation/StageHomeNavigationTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/ObserveTodayRunPlanTest.kt) (S15P31E104-273)
- [x] T066 [P] SC-001·SC-003 집계 SQL을 서버 테스트 데이터로 실행해 확인한다 (server/src/test/java/com/learnrun/assessment/AssessmentMetricsQueryTest.java)
- [x] T067 quickstart.md의 자동 테스트와 시나리오 표를 `fakeDebug`·`serverDebug`에서 돌리고 결과(통과·실패·보류 사유)를 기록한다 (specs/003-first-assessment/verification.md)

### 2026-10-27 구현 검토 후 버그 수정

- [x] T069 측정 진행 화면에 기존 `AssessmentHud`와 단일 탭 종료를 연결하고 일반 러닝의 길게 누르기 종료를 보존한다. 구간 갱신·종료 처리 중 중복 요청 방지 회귀 테스트를 추가한다 (T029 연결 누락 수정) (android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/app/src/test/kotlin/com/learnrun/app/navigation/AssessmentRunSlotTest.kt) (S15P31E104-266)
- [x] T071 무효 측정 저장 실패를 표시하고 새 측정이 아닌 저장 재시도를 제공한다. 저장 성공 뒤 이력 기반 안내를 계산하며 저장 실패·재시도·기저장 결과 재진입을 검증한다 (T055 오류 처리 수정) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/) (S15P31E104-268)

- [x] T070 체감 강도 저장 전 목표가 바뀌면 현재 목표로 사다리를 제안하되 측정값은 시작 당시 조건을 유지한다. 선택 직전 목표 유효성을 004 공용 규칙으로 검사하고 첫 사다리 생성과 같은 트랜잭션에 묶는다. 축·목표 거리 변경·오래된 제안 선택 회귀 테스트를 추가한다 (T039·T040 보완) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryFirstTest.kt) (S15P31E104-267)

- [x] T072 T070 리뷰 보완: 규칙·프로필·축 누락 시 선택을 차단하고 기록 목표 거리 변경·주간 빈도 변경·재측정 목표 변경·첫 사다리 저장 롤백·이전 체중 목표 예외를 회귀 테스트로 검증한다. 기존 golden 출력은 유지한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/) (S15P31E104-267)

- [x] T073 T071 리뷰 보완: 저장 재시도 콜백 `onRetrySave`를 필수 인자로 바꾸고 기존 호출부를 명시적으로 연결한다. 저장 실패 화면에서 저장 재시도만 실행되고 새 측정으로 넘어가지 않는 회귀 테스트를 다시 확인한다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultScreen.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/) (S15P31E104-268)

- [x] T074 T071 추가 회귀 검증: 저장 실패 후 재시도에서 `evaluate`가 실패하면 `Missing` 상태로 전환하고 저장을 추가 호출하지 않는지 검증한다 (android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/result/AssessmentResultViewModelTest.kt) (S15P31E104-268)
- [x] T075 [P] WEIGHT 프로필을 이어 달리는 시간·목표 없음으로 해석하는 `ProfileStageTarget`을 만들고 `AssessmentPlanFactory`가 이를 써서 계획한다. 과거 WEIGHT run 거절은 유지(T015·T022 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/) (S15P31E104-335)
- [x] T076 측정 저장·선택·재선택과 대기 제안 갱신이 프로필 축을 `ProfileStageTarget`으로 읽게 한다. 과거 `start.axis=WEIGHT` run 거절은 유지한다(T040·T068 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresher.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/) (S15P31E104-335)

이 항목들은 기존 명세의 구현 버그를 추적한다. T062~T065 전체 통합 검증 완료를 대신하지 않는다.

- [ ] T100 004 실제 `JourneyRules`·`ReassessmentLevelRule`로 T084 표본과 `LadderRecommenderTest`·`ReassessmentEvaluatorTest`를 다시 돌리고, `RESERVED` 적용·`checkReservation`·시작 번호 확정을 보던 `ReservationApplyIntegrationTest`를 "시작"·"새 여정 시작"이 1단계 여정을 만드는지 보는 테스트로 바꾼다(004 구현 뒤) (T064 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReservationApplyIntegrationTest.kt)
- [ ] T101 004 기존 계정 처리(004 FR-043)가 들어오면 배포 전 `StageState`가 있던 계정이 마지막으로 적용한 유효 측정으로 `LadderRecommender`와 같은 첫 여정을 받고, 러닝 기록·XP·측정 기록은 그대로인지 통합 테스트를 쓴다(FR-023, 004 구현 뒤) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/LegacyStageRebuildTest.kt)

---

## Dependencies & Execution Order

### Phase Dependencies

- **선행 조건**: 001 Foundational(1.1.0 포함)이 끝나야 한다(`RunRepository`·`StageRepository`, 001 표와 migration, nullable `GoalSnapshot.goal`·`MeasurementResult.estimatedTargetTimeMs`·`Tracking.segments`, `SampleRunGenerator`, `PhraseRegistry`·`CoachPhraseRuleChecker`·`checkCoachPhrases`, `foundation:sync`, `LearnRunNavHost.kt`·`SettingsScreen.kt`). 002 프로필 값은 fixture로 대신하므로 002 구현을 기다리지 않는다.
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase들.
- **US1 (P1)**: Foundational 뒤 시작.
- **US2 (P1)**: `MeasurementCalculator`(US1 T026)의 결과를 입력으로 쓰지만 golden 표본의 측정값을 직접 넣어 따로 검증할 수 있다.
- **US3 (P2)**: US2의 `ReservationPolicy`·`AssessmentRepositoryImpl`·제안 화면을 확장한다. 같은 파일이라 US2 뒤에 한다.
- **Polish (Phase 6)**: T062는 005, T063은 006, T064·T065는 004 구현 뒤.

2026-10-27: dev에 반영된 004·005·006을 대상으로 T062~T065 자동 통합 검증을 완료했다(S15P31E104-273). 실행 범위와 수동 검증 제외 사항은 [verification.md](verification.md)의 해당 날짜 기록을 따른다. 아래 협의 표의 2026-10-20 보류 내용은 당시 기록이다.

### 다른 spec 의존

- **001 계약 1.1.0**: `GoalSnapshot.goal` nullable, `Goal` 하위 필드 선택, `MeasurementResult.estimatedTargetTimeMs`, `Tracking.segments`(`APP_GAP`), `RunStart.autoPause`(2026-11-06 자동 일시정지 제거로 삭제). 003은 임시 표현을 두지 않고 이 개정을 그대로 쓴다. 서버 수용은 US1 T020에서 확인한다.
- **004**: T007의 `LadderRules` interface를 구현하고(004 쪽 구현 파일은 interface와 다른 이름으로 둔다), FR-033 예약 유지·취소 판단 `LadderReplacementRule.checkReservation`을 제공한다. 그 전까지 T008 fake로 검증한다. `RESERVED` 적용과 시작 스테이지 번호 확정, `TodayRunPlan.reselectionRequired`와 스테이지 홈 slot은 004가 한다.
- **005**: 이름은 003 계약(`AssessmentPlanFactory.create`, `AssessmentPlan`, `AssessmentStartMapper`, `FirstAssessmentGuideCard(plan)`)을 따르고 005가 맞춘다. 안내 카드를 측정 모드 시작 화면에 붙이는 일은 005가 하고 003은 T062로 확인만 한다.
- **006**: 추적 루프·자동 일시정지와 무관한 멈춤 감지·`APP_GAP` 기록. 연동은 T063에서 확인한다. 신호 불량 수치는 006이 정하면 T026 기준을 바꾼다.
- **002**: 첫 사다리 확정 전 축·목표 즉시 변경(T040)은 001 `ProfileRepository.observe()` 변경으로 감지하므로 002 구현 없이 fixture로 검증한다. 002 설정 화면은 T039가 저장한 `estimatedTargetTimeMs`를 읽는다.
- **012**: T049는 012 XP·연속 기록 값이 바뀌지 않는지 fake로 확인한다.

### Within Each User Story

- golden 표본·테스트 → 순수 규칙 → 저장 → 화면 → 서버 검증 순서
- 같은 파일을 고치는 task(`AssessmentFixtures`, `ReservationPolicy`, `AssessmentRepositoryImpl`, `MeasurementValidationPolicy`, `AssessmentPhrases`, `LearnRunNavHost.kt`, 제안 화면)는 Story 순서대로 한다

### Parallel Opportunities

- Foundational의 T004~T008, T010, T012, T013은 병렬로 진행할 수 있다.
- US1의 테스트 T015~T021과 UI 컴포넌트 T028~T030, `ExpectedRecord` T025, 코치 문구 T027은 병렬로 진행할 수 있다.
- 서버 검증 task는 Android 규칙 작업과 사람을 나눠 병렬로 진행할 수 있다.

---

## Parallel Example: User Story 1

```bash
# golden 테스트를 함께 쓴다
Task: "T015 AssessmentPlanFactoryTest"
Task: "T016 AssessmentEndPolicyTest"
Task: "T017 AssessmentStopWithoutAutoPauseTest"
Task: "T019 MeasurementCalculatorTest"
Task: "T020 AssessmentGoalSnapshotSyncTest (server)"

# 다른 spec 화면에 넣을 컴포넌트를 함께 만든다
Task: "T028 FirstAssessmentGuideCard (android/feature/assessment/.../guide/FirstAssessmentGuideCard.kt)"
Task: "T029 AssessmentHud (android/feature/assessment/.../hud/AssessmentHud.kt)"
Task: "T030 StageLockedContent (android/feature/assessment/.../locked/StageLockedContent.kt)"
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다
2. Phase 3 US1을 끝내고 표본 run으로 측정 계획·종료·측정값이 재현되고 서버가 목표 없는 측정을 받는지 검증한다
3. 이어서 US2까지 끝내면 첫 측정에서 첫 `StageState`까지 이어지는 P1 흐름이 완성된다

### Incremental Delivery

1. Setup + Foundational → 모델·fixture·`LadderRules` interface·저장 진입점
2. US1 → 측정 규칙, 서버 수용, 진입 화면 요소
3. US2 → 체감 강도·첫 사다리(P1 완료)
4. US3 → 무효 안내·재측정·교체 예약·재선택 안내
5. Polish → 005·006·004 연동 확인, 서버 golden 수용, 지표

---

## 구현 중 확인한 다른 spec과의 겹침·협의 사항

003 구현(2026-10-20) 중 다른 spec의 구현·계약과 겹치거나 맞춰야 할 부분이다. 다른 팀원 작업과 합칠 때 이 표를 보고 정리한다. "003 임시 처리"는 협의 전까지 003이 한 일이다.

| # | 관련 spec | 내용 | 003 임시 처리 | 관련 task |
| --- | --- | --- | --- | --- |
| 1 | 001 서버 | 001 `FoundationTransitions`가 003 계약(contracts/README.md)의 422 검사 일부를 다른 코드로 먼저 막는다. `ASSESSMENT_RUN_REQUIRED`→`RUN_NOT_FOUND`, `EXERTION_MISMATCH`·`INVALID_REASON_MISMATCH`(유효·체감·사유 조합)→`MEASUREMENT_VALIDITY`, `RESERVATION_TRANSITION_INVALID`→`RESERVATION_TRANSITION`, `INVALID_MEASUREMENT_RESERVATION`→`INVALID_MEASUREMENT`. `KEEP_NOT_ALLOWED`는 이름이 같다. 코드는 `error.details.reason`에 담겨 계약의 `details.code`와도 다르다 | 001 검사를 중복하지 않고 테스트는 001 코드로 확인한다. 003 hook은 001이 막지 않는 규칙만 더하고 코드는 `details.reason`에 담는다. 003 계약 코드표를 001 코드로 고칠지 협의 | T013, T014, T035, T044, T050, T060 |
| 2 | 001 | 서버는 Java(001 T151에서 Kotlin 제거)라 tasks의 `server/src/main/kotlin`·`server/src/test/kotlin` 경로 대신 `server/src/main/java`·`server/src/test/java`에 둔다 | Java로 작성 | T003, T013, T014, 서버 테스트 전체 |
| 3 | 001 | 서버 검증 테스트는 Testcontainers 대신 001과 같은 embedded PostgreSQL 16(`EmbeddedPostgresIntegrationTest`)을 쓴다. Docker 없이도 돈다 | embedded PostgreSQL 사용 | 서버 테스트 전체 |
| 4 | 001 | feature 모듈은 Hilt를 쓰지 않고 app 모듈이 ViewModel factory로 의존성을 넘긴다(`feature:foundation`과 같은 방식). T001의 "Hilt 플러그인 설정"은 하지 않았다 | Hilt 없이 구성 | T001 |
| 5 | 004 | `LadderReplacementRule.checkReservation` 선언이 004에 아직 없다 | 003이 계약 그대로 `core/domain/stage/LadderReplacementRule.kt`에 선언하고 fake로 검증. 004가 이 선언을 가져가 구현 | T008, T040 |
| 6 | 001·004 | 004 규칙 port가 001 `StageRuleEngine`(createInitialLadder 등)과 003 `LadderRules`(증가분·범위) 둘로 나뉘어 있다 | 003은 `LadderRules`만 읽는다. 004가 둘을 함께 구현하거나 합칠지 협의 | T007 |
| 7 | 006 | 006이 `AssessmentEndPolicy`에 넘기는 `AssessmentLiveState`의 약속. `movingMs`는 자동 일시정지 설정과 무관하게 멈춤(진행 중인 멈춤 포함)과 `APP_GAP`을 뺀 값, `stoppedSinceMs`는 멈춤 시작 경과 시간, `userRequestedStop`은 "더 이상 못 뛰겠어요" 눌림, `currentPaceSecPerKm`은 006이 계산한 현재 페이스다. 종료 시점은 `EndDecision.End.cutoffElapsedMs`(출발부터 경과 ms)로 준다 | data-model §5 필드에 `userRequestedStop`·`currentPaceSecPerKm`을 더하고 `cutoffAt`을 `cutoffElapsedMs`로 정했다. 006이 이 값을 채우면 된다 | T024, T063 |
| 8 | 006 | 측정 run의 멈춤 표현. 006 data-model은 자동 일시정지 꺼짐이면 `STOPPED_EXCLUDED`, 켜짐이면 `Pause(AUTO)`로 남기고 006 T072는 "측정은 켜짐이어도 일시정지하지 않음"이다(2026-11-06 자동 일시정지 제거 뒤에는 `STOPPED_EXCLUDED`와 직접 일시정지만 남는다) | `MeasurementCalculator`는 `STOPPED_EXCLUDED`와 `Pause`를 모두 멈춤으로 본다. `trackingEndReason`의 `LOCATION_OFF`는 `PERMISSION_REVOKED`, `START_FAILED`는 `APP_EXIT`로 본다 | T026 |
| 9 | 005 | 계약과 다른 signature. `AssessmentPlanFactory.create(profile, stage)`는 쓰지 않는 `clock`을 빼고 `DomainResult`를 돌려준다(축·경험이 없으면 Validation). `AssessmentStartMapper.toStartRequest(plan, mode, phonePosition, autoPause)`는 `StartRequest.autoPause` 때문에 인자를 하나 더 받는다(2026-11-06 자동 일시정지 제거로 `autoPause` 인자는 지웠다). 시작 snapshot(체중·동의·달력 소속)은 비워 두므로 005·006이 채운다. 체감 강도 입력 전 재계산용 `AssessmentPlanFactory.fromRun(run)`을 더했다 | 005가 이 이름을 그대로 쓴다 | T022, T023, T062 |
| 10 | 001 | 001 표본의 무효 사유가 003 코드(research R6)와 다르다. `SampleRunGenerator.INVALID_ASSESSMENT`는 `invalidReason="APP_EXIT"`, `SampleFactory.assessment` 기본값은 `"TOO_SHORT"`다. `FIRST_VALID`의 예상 기록은 이동 시간 비례 ×1.06이라 003 `ExpectedRecord`(편한 페이스 × 목표 거리, 초 올림)와 다르다 | `InvalidReason.parse`는 모르는 코드를 null로 읽고 무효 안내는 일반 문구를 쓴다. 001 표본을 003 코드·식으로 맞출지 협의 | T019, T046 |
| 11 | 001 | `core:domain` 테스트는 `core:fixtures`를 의존하지 않는다 | fixture가 필요한 T017·T019 테스트는 `core/fixtures/src/test/kotlin/com/learnrun/core/domain/assessment/`에 같은 패키지로 둔다. quickstart의 `:core:domain:test --tests 'com.learnrun.core.domain.assessment.*'`에 `:core:fixtures:test`도 같이 돌려야 한다 | T017, T019, T032 |
| 12 | 001 | Compose UI test를 `src/androidTest`에 두면 에뮬레이터가 있어야 돈다 | app `NavigationShellTest`처럼 Robolectric(`src/test`)으로 둬 에뮬레이터 없이 돌린다 | T021, T036, T051 |
| 13 | 001·004 | app `LearnRunNavHost`의 첫 측정 전 스테이지 탭(001 `LockedStageHome`)이 FR-016 문구와 달랐다 | 001 자리 표시 화면 안에 003 `StageLockedContent`를 넣고 001의 `stage_locked_message` 문자열을 지웠다. 004 스테이지 홈이 생기면 홈 slot에 `StageLockedContent`를 넣는다 | T030, T065 |
| 14 | 001 | `CoachPhraseSources.ALL`은 spec마다 한 줄씩 더하는 공용 목록이다. 시작 문구 "편하게 달려요, 숨이 차면 속도를 줄여요"는 22자라 TTS 실측 경고가 난다 | `AssessmentPhrases`를 목록에 더했다. 다른 spec과 합칠 때 목록 줄만 합친다. 실측 3초를 넘으면 spec FR-003 문구를 고친다(research R13) | T027 |
| 15 | 001 | DESIGN.md의 색·간격·반경 토큰이 아직 `core:designsystem` 테마에 없다 | 색은 MaterialTheme, 간격·반경은 DESIGN.md 값을 `feature/assessment`의 `AssessmentDimens` 한 곳에 모았다. designsystem에 토큰이 생기면 옮긴다 | T028~T030, US2·US3 화면 |
| 16 | 001 | 001 `StageRepository`에는 사다리 예약을 만들거나 취소하는 port가 없고 `saveAssessment`는 측정 결과만 저장한다 | 같은 `core:data` 모듈에서 StageDao·`OutboxWriter`로 측정 결과와 새 제안·이전 제안 취소를 한 트랜잭션·한 foundation 변경으로 쓴다(`ProposalWriter`). 001이 예약 저장 port를 둘지 협의 | T039, T040, T054 |
| 17 | 004 | 첫 측정 "조금 쉽게"(FR-014)는 001 `selectLadder`가 004 `StageRuleEngine.createInitialLadder(reservation, choice)`에 맡긴다. 001 `FakeStageRuleEngine`은 `choice`를 보지 않고 추천 목표를 그대로 쓴다 | 003은 `LadderRecommender.easier(goal, axis, targetDistance, rules)`를 공개했다. 004 `createInitialLadder`는 EASIER일 때 이 함수로 목표를, `LadderRules.nextStageGoal`로 도전 목표를 만든다. 003 Room 테스트는 이렇게 하는 엔진 대역으로 확인한다 | T034, T039 |
| 18 | 001·004 | 2026-10-20 변경 전에는 WEIGHT 거리 사다리 추천과 001 `Goal` 검증이 충돌했다 | 체중 목표는 001 프로필·측정 snapshot에 남기고 러닝 사다리에서는 제외한다. 003 FR-012·004 계약과 구현 경계를 수정했으며 과거 quickstart 2-6 결과는 verification.md에 보존했다 | T031, T037, T039 |
| 19 | 009 | data-model §1은 측정 run의 report `perceivedExertion`을 `MeasurementResult`와 같은 값으로 둔다 | 003은 run report를 쓰지 않는다. 009가 측정 run report를 만들 때 `MeasurementResult.perceivedExertion`을 복사한다 | T039 |
| 20 | 디자인 | 체감 강도 토끼 표정 5단계 그림이 없고 DESIGN.md는 이모지를 쓰지 않는다 | 번호와 말(1 거뜬해요 ~ 5 한계예요)로 고르게 했다. 그림 자산이 정해지면 붙인다 | T041 |
| 21 | 001·004 | app `MainActivity`가 스테이지 홈 잠금을 `hasValidMeasurement=false`로 고정해 두었다 | 001 `StageRepository.observe()`에 StageState가 있으면 잠금을 푼다. `LearnRunNavHost`에 `assessment` 인자를 더해 결과·제안 화면과 "이어서 시작 강도 고르기"를 연결했고, `LearnRunApplication`에서 `PendingProposalRefresher.install()`을 부른다. 004 홈이 생기면 잠금 판단을 004로 옮긴다 | T043, T040 |
| 22 | 공통 | `AssessmentRepository` port를 계약보다 넓혔다. 결과 화면용 `evaluate(runId)`, 제안 화면용 `observeProposal(reservationId)`를 더했고 `PendingAssessment`는 `AwaitingResult(runId)`·`AwaitingSelection(reservation)` 두 가지다 | contracts/android-interfaces.md 저장 port 표를 이 이름으로 맞출지 협의 | T006, T039 |
| 23 | Jira | S15P31E104-96~102는 AGENTS.md에 "담당자·스토리 포인트·상위 Epic" 규칙이 생기기 전에 만들어 담당자와 스토리 포인트가 비어 있다 | 사용자 확인 뒤 채운다 | - |
| 24 | 005·006·004 | T062(005 측정 모드 시작 화면 연동), T063(006 추적 루프 연동), T064(004 실제 `LadderRules`·`LadderReplacementRule`·`prepareStart`), T065(004 홈의 잠금 표시)는 해당 spec 구현이 있어야 쓸 수 있는 통합 테스트다 | 2026-10-20 기준 005·006·004 구현이 없어 쓰지 않고 체크하지 않았다. 각 spec 구현이 dev에 들어오면 이 task를 이어서 한다. 그 전까지 003 쪽 계약은 fake(`FakeLadderRules`·`FakeLadderReplacementRule`·T034 `EasierAwareRuleEngine`·T049 `ApplyReservedRuleEngine`)로 확인했다 | T062~T065 |
| 25 | 공통 | golden 표본 출력을 서버와 나누려고 `shared/assessment/golden-foundation-sync.json`을 새로 두었다. Android `AssessmentGoldenExportTest`가 만들고 서버 `GoldenSyncAcceptanceTest`가 읽는다 | 표본·규칙을 바꾸면 `LEARNRUN_UPDATE_GOLDEN=true`로 Android 테스트를 한 번 돌려 파일을 새로 쓴다 | T061 |
| 26 | 002 | SC-001 집계 SQL이 읽는 `onboarding_progress` 표가 아직 서버 migration에 없다 | 테스트에서는 같은 이름의 CTE로 온보딩 완료 시각을 넣고 SQL 본문은 quickstart 그대로 돌렸다. 002 표가 생기면 실제 표로 돌린다 | T066 |
| 27 | 012 | T049의 "XP·연속 기록이 그대로"는 012 구현·port가 없어 확인하지 못했다 | 이전 run·측정 이력·교체 이력이 남는지만 확인했다. 012가 생기면 같은 흐름에 XP·연속 기록 확인을 더한다 | T049 |
