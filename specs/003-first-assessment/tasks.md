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
- [x] T079 [P] `AssessmentRules` 초안 값을 research R16 개편값으로 바꾼다. 무효 기준 이동 시간을 10분으로 올리고(FR-009) `RULES_VERSION`을 올린다. 10분 기준으로 판정이 바뀌는 US1·US3 표본(T084·T104의 10분 경계 부분), 기존 테스트 기대값, 공용 golden 파일도 같은 커밋에서 맞춘다. 추천 비율 80%·105%(`RECOMMEND_RATIO`·`RECORD_MARGIN_RATIO`)와 체감 강도 4~5 보정 범위(`EASE_EXERTION`)는 `LadderRecommender`가 아직 쓰므로 T097에서 지운다. 1단계 환산 계수 0.9와 걷기 기준 페이스 1km당 8분 30초는 004 `StageRuleConfig`에 있으므로 003에 더하지 않는다(FR-012·FR-013, research R8·R16) (T004 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRules.kt) (S15P31E104-467)
- [x] T080 [P] data-model §5대로 값 객체를 바꾼다. `LadderRecommendation`은 `kind`(001 `JourneyKind`)·`fixedValue`·`firstGoal`·`reason`·`pace`로 줄여 `easedByExertion`·`easierGoal`을 지우고, `ReassessmentOutcome`(`Level(stageNumber)` / `ProposeNewJourney(recommendation)`)을 새로 둔다 (T005 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/MeasurementComputation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/LadderRecommendation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/ReassessmentOutcome.kt) 2026-11-09: `LadderRecommendation`에 004가 "시작" 때 같은 여정을 다시 풀 수 있게 `finalTarget`을 더했다. (S15P31E104-467)
- [x] T081 [P] `AssessmentRepository` port를 contracts/android-interfaces.md 저장 port 표대로 바꾼다. `saveValid`는 `LadderReservation?`을 돌려주고, `choose`·`repropose`를 지우고 `start(reservationId)`·`dismiss(reservationId)`·`observeReassessmentOutcome(runId)`를 더한다. `LadderProposal.easierGoal`도 지운다 (T006 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRepository.kt) (S15P31E104-467)
- [x] T082 [P] 003이 선언하던 `LadderRules`를 더 쓰지 않게 한다. `AssessmentDataModule` 바인딩과 `ProposalWriter`·`AssessmentRepositoryImpl`·`PendingProposalRefresher`의 의존을 004 `JourneyRules`(004 T107)·`ReassessmentLevelRule`로 바꾸고, 003은 규칙 interface를 선언하지 않는다. `LadderRules.kt`·`DefaultLadderRules` 삭제는 004 T146이 한다(contracts/android-interfaces.md "003이 부르는 004 규칙") (T007 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderRules.kt) 2026-11-09: `JourneyRules` 주입은 004 `StageDataModule`에 더했다. (S15P31E104-467)
- [x] T083 [P] 003 테스트의 `FakeLadderRules`를 004 `FakeJourneyRules`(004 T107)와 `ReassessmentLevelRule` 대역으로 바꾸고 `FakeLadderRules`를 지운다. VDOT·0.9·상한은 대역이 돌려주는 값을 그대로 쓰고 003에서 계산하지 않는다. 교체 예약이 없어졌으므로 `LadderReplacementRule.checkReservation` 대역도 지운다 (T008 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/FakeLadderRules.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/) (S15P31E104-467)
- [x] T132 [P] `AssessmentRules`에서 걷기·달리기 일정 값(`WALK_RUN_RUN_MS`·`WALK_RUN_WALK_MS`)을 지우고 안전 상한을 경험과 관계없이 90분 하나로 합친 뒤 `RULES_VERSION`을 올린다(spec FR-001·FR-002, research R2·R3·R16, 2026-11-09) (T004·T079 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRules.kt) (S15P31E104-467)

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
- [x] T084 [P] [US1] `AssessmentFixtures`의 US1 표본을 무효 기준 10분에 맞춘다. 8분 USER 표본은 이제 `SHORT_MOVING_TIME`이므로 유효 표본을 10분 이상으로 바꾸고 9분 50초 무효 경계를 더한다(이 부분은 T079에서 함께 했다: `USER_12MIN`, `WALK_RUN_STOP_IN_WALK` 11분 30초, `INVALID_SHORT_TIME` 9분 50초). `WALK_RUN` 표본에는 달리기 구간이 멈춤으로 끊긴 경우의 가장 긴 연속 달리기 구간 기대값을, RECORD 표본에는 10km 목표에 4km/26분 측정 → 예상 기록 68:23을 넣는다(FR-009·FR-013, research R7) (T018 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt) (S15P31E104-468)
- [x] T085 [P] [US1] `MeasurementCalculatorTest`를 고친다: 이동 10분 미만 무효, `longestRunMs`·`longestRunMeters`는 `WALK_RUN`에서만 채우고 걷기 구간은 넣지 않으며 멈춤으로 끊긴 달리기 구간 중 가장 긴 것을 고름, 그 밖의 구성은 null, `estimatedTargetTimeMs`는 VDOT 환산값(초 올림), 같은 run 두 번 계산 시 같은 결과(FR-009·FR-010·FR-013) (T019 변경) (android/core/fixtures/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt) (S15P31E104-468)
- [x] T086 [P] [US1] `ExpectedRecordTest`를 새로 쓴다: 4km/26분 측정 → 10km 68:23, 초 단위 올림, 측정 거리와 목표 거리가 같으면 측정 기록 그대로, 같은 입력 같은 출력(research R7·R8) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ExpectedRecordTest.kt) (S15P31E104-468)
- [x] T087 [P] [US1] `AssessmentPlanFactoryTest`에 측정 종료 목표는 프로필 목표 값을 쓰고 002 `ProfileStageTarget`의 기본 고정값(30분·5km)을 쓰지 않는 경우를 더한다: DURATION·DISTANCE 값 없음 → `goal=null`과 안전 상한, WEIGHT → 목표 없는 DURATION 측정, RECORD → 프로필 목표 거리(FR-002, research R3) (T015 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactoryTest.kt) (S15P31E104-468)
- [x] T088 [US1] `ExpectedRecord.of(measuredDistanceMeters, measuredMs, targetDistanceMeters)`로 바꿔 측정 기록의 VDOT로 목표 거리 예상 기록을 구한다. VDOT 식은 004 구현(`core/domain/stage`)을 부르고 003에 두지 않는다(research R7·R8) (T025 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ExpectedRecord.kt) (S15P31E104-468)
- [x] T089 [US1] `MeasurementCalculator`가 T079의 10분 기준으로 유효성을 판정하고, `WALK_RUN`의 `longestRunMs`·`longestRunMeters`를 `Tracking.segments`에서 계산하고, `estimatedTargetTimeMs`를 새 `ExpectedRecord`로 채우게 한다(FR-009·FR-013, research R7) (T026 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt) (S15P31E104-468)
- [x] T090 [US1] `AssessmentPlanFactory.create`·`goalOf`가 측정 종료 목표를 `ProfileStageTarget` 대신 프로필 축·목표에서 직접 만들게 한다. 002 T170 뒤 `ProfileStageTarget`은 빈 값을 30분·5km로 채우고 RECORD를 DISTANCE로 바꾸므로, 그대로 쓰면 목표 없는 측정이 30분에 끝난다. WEIGHT는 목표 없는 DURATION, RECORD는 목표 거리 측정을 유지한다(FR-002, research R3) (T022·T075 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactory.kt) (S15P31E104-468)
- [x] T133 [P] [US1] `AssessmentPlanFactoryTest`를 고친다: NEW → `COMFORTABLE`, 종료 목표는 다른 경험과 같은 프로필 목표, `safetyLimitMs` 90분, `segments` 빈 목록, 구간 전환 cue 없음(spec FR-001·FR-002, research R2·R3, 2026-11-09) (T015·T087 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactoryTest.kt) (S15P31E104-468)
- [x] T134 [P] [US1] `AssessmentEndPolicyTest`에 이동 10분 전 목표 도달 경우를 더한다: 이동 10분 전에 목표 거리·시간에 닿으면 끝나지 않고, 이동 10분(20초 미만 멈춤·20초 이하 `APP_GAP` 제외)이 지난 뒤 `GOAL`로 끝난다. 표본은 거리 1km를 이동 6분에 채움 → 이동 10분에 `GOAL`, 시간 5분 목표 → 이동 10분에 `GOAL`, 시간 20분 목표 → 버틴 시간 20분에 `GOAL`, 거리 목표를 이동 10분 뒤에 채움 → 채운 시점에 `GOAL`이다. NEW도 다른 경험과 같은 판정이고 안전 상한은 경과 90분이다(spec FR-002·FR-004, research R3) (T016 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/AssessmentEndPolicyTest.kt) (S15P31E104-468)
- [x] T135 [P] [US1] `AssessmentFixtures`에 NEW 편한 페이스 표본(1.1km/10분)과 DISTANCE 1km 목표를 이동 10분 전에 넘는 표본(이동 10분에 `GOAL`)을 더하고, `WALK_RUN` 표본은 2026-11-09 전 기록 표본으로만 남기며 가장 긴 연속 달리기 구간 기대값은 넣지 않는다(spec FR-002·FR-009, Edge Cases) (T084 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt) 2026-11-09: `WALK_RUN` 표본의 가장 긴 달리기 기대값은 004 T167이 들어오기 전까지 004 규칙이 요구해서 남겼고 T141에서 지운다. (S15P31E104-468)
- [x] T136 [US1] `AssessmentPlanFactory`가 NEW에도 `COMFORTABLE`과 다른 경험과 같은 종료 목표·안전 상한 90분으로 계획하게 한다. 걷기·달리기 `segments`와 구간 전환 cue를 만들지 않는다(spec FR-001·FR-002, research R2·R3) (T022·T090 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPlanFactory.kt) (S15P31E104-468)
- [x] T137 [US1] `AssessmentEndPolicy`가 "목표 도달(시간 목표는 버틴 시간, 거리 목표는 누적 거리) AND `AssessmentLiveState.movingMs` ≥ 10분"일 때만 `GOAL`로 끝내게 한다. 경험별 분기는 두지 않고 안전 상한은 지금처럼 경과 시간 90분이다(spec FR-002, research R3) (T024 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentEndPolicy.kt) (S15P31E104-468)
- [x] T138 [P] [US1] `FirstAssessmentGuideCard`의 처음 달려요 문구를 다른 경험과 같은 "편한 속도로 쉬지 않고 달려요"와 종료 조건 4가지(사용자 종료 / 20초 멈춤 / 목표 도달 / 안전 상한 90분)로 바꾸고, `AssessmentHud`에서 걷기/달리기 구간 표시를 지운다. 목표에 닿았지만 이동 10분 전이면 남은 값에 이동 10분까지 남은 시간을 보인다(FR-004). UI test를 같이 고친다(spec US1 AS1·AS3·AS4, FR-004) (T021·T028·T029 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/guide/FirstAssessmentGuideCard.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/hud/AssessmentHud.kt, android/feature/assessment/src/main/res/values/strings.xml, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/) (S15P31E104-468)
- [x] T141 [US1] 이미 구현된 가장 긴 연속 달리기 구간 계산을 걷어 낸다: `MeasurementComputation`의 `longestRunMs`·`longestRunMeters`와 `MeasurementCalculator`의 계산, 표본·테스트의 기대값을 지우고, `WALK_RUN`(2026-11-09 전 측정) 편한 페이스도 이동 시간 ÷ 거리로 계산한다. T139와 함께 004·001에 넘기던 값도 사라진다(spec FR-008·FR-013, research R7, 2026-11-09) (T080·T084·T085·T089 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/MeasurementComputation.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt, android/core/fixtures/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt) 2026-11-09: 이전 `WALK_RUN` 측정도 구간 없이 다시 읽어 구간 전환 안내를 내지 않는다. (S15P31E104-468)
- [x] T142 [P] [US1] 측정 중 일시정지 계산 테스트를 먼저 쓴다(FR-006, 2026-11-13): 15분 측정 중 8분에 30초 일시정지하면 `USER`로 끝나고 버틴 시간에서 30초만 빠진다, 10초 멈춤에 이어 15초 일시정지해도 합쳐서 20초 멈춤으로 보지 않는다 (T019 변경) (android/core/fixtures/src/test/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculatorTest.kt) (S15P31E104-565)
- [x] T143 [P] [US1] 측정 추적 통합 테스트를 더한다(FR-006): 실제 엔진에서 5분에 30초 일시정지하고 다시 달려 12분에 끝낸 기록을 `MeasurementCalculator`에 넣으면 `USER`로 끝나고 버틴 시간이 엔진의 이동 시간과 같다 (T063 변경) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/AssessmentTrackingIntegrationTest.kt) (S15P31E104-565)
- [x] T144 [US1] `MeasurementCalculator`가 측정을 자르는 멈춤에 `Pause`를 넣지 않게 한다. 일시정지는 버틴 시간에서 빼기만 한다(019 FR-008과 맞춤) (T026 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/MeasurementCalculator.kt) (S15P31E104-565)
- [x] T230 [US1] 실력 측정 안내 카드를 "측정은 이럴 때 끝나요" 제목과 아이콘 줄 네 개로 바꾸고 측정 방식 문구·소제목을 뺀다. 종료 조건 문구는 "20초 이상 멈추면"·"목표 10분을 채우면"(거리는 "목표 2km를 달리면")·"시작하고 90분이 지나면"이다. 안내 카드 UI 테스트 포함 (T138 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/guide/FirstAssessmentGuideCard.kt) (S15P31E104-659)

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
- [x] T091 [P] [US2] `AssessmentFixtures`의 추천 golden 표본을 VDOT 규칙으로 바꾼다: 시간 고정 30분 3km/20분 → 늘리기 1단계 "30분 동안 3.97km"(1km당 7분 33초), 거리 고정 10km 4km/26분 → 줄이기 1단계 "10km 75:59", 1단계 페이스가 1km당 8분 30초보다 느린 표본 → 버티기(시간 고정은 `sustainedMs` × 0.9, 거리 고정은 `distanceMeters` × 0.9), 처음 달려요 측정 1.1km/10분·시간 고정 30분 → 다른 측정과 같은 규칙으로 버티기 "쉬지 않고 9분", 2026-11-09 전 `WALK_RUN` 표본 → 구성과 관계없이 같은 규칙(2026-11-09 변경), 버티기 1단계가 이미 고정값 이상이면 늘리기·줄이기, 상한 120분·42.195km, WEIGHT → 시간 고정 30분, 빈 목표 → 30분·5km. 체감 강도별 표본은 지운다(FR-012·FR-013, research R8) (T031 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt) 2026-11-09: 처음 달려요 측정 표본 `JOURNEY_HOLD_SLOW`(1.1km/10분)와 같은 값의 이전 `WALK_RUN` 표본, 쉬지 않고 3분 중간 목표 표본을 두고 US2 표본 기대값을 004 실제 규칙과 비교한다. (S15P31E104-469)
- [x] T092 [P] [US2] `LadderRecommenderTest`를 `FakeJourneyRules`로 다시 쓴다: `JourneyRules.firstJourney` 결과(`JourneyPreview`)의 여정 종류·고정값·1단계 목표·페이스 범위·`intermediateOptions`가 `LadderRecommendation`으로 그대로 옮겨지는지, 이유 문구 템플릿(늘리기·줄이기, 버티기), 같은 입력 같은 출력(SC-002), 체감 강도 1과 5가 같은 결과(US2 AS7). 80%·105%, 한 칸 쉽게, "조금 쉽게" 단언은 지운다. VDOT·0.9·10m 내림·1초 올림 수치 golden은 004 T102가 맡고 003은 T120에서 실제 규칙으로 확인한다 (T032 변경) (android/core/fixtures/src/test/kotlin/com/learnrun/core/domain/assessment/LadderRecommenderTest.kt) (S15P31E104-469)
- [x] T093 [P] [US2] `ReservationPolicyFirstTest`를 고친다: "시작"이면 `APPLIED`이고 `choice`는 쓰지 않음, `selectedFirstGoal = recommendedFirstGoal`, `boundary = INITIAL_SELECTION`, `startStageNumber = 1`, 답하기 전 축·고정값·목표 기록이 바뀌면 `ProfileStageTarget` 비교로 `CANCELLED` 후 같은 `measurementId`로 새 제안, 주간 빈도만 바뀌면 유지. `checkReservation` 대역은 쓰지 않는다(data-model §3, research R9) (T033 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyFirstTest.kt) (S15P31E104-469)
- [x] T094 [P] [US2] Room in-memory 테스트를 고친다: `saveValid`가 체감 강도와 관계없이 같은 1단계 목표로 `AWAITING_SELECTION`을 만듦, `start`가 같은 트랜잭션에서 `StageState`(현재 1, 1단계 목표, 페이스, 여정 종류, `assessmentId`)를 만듦, 답하기 전 목표 변경 시 `PendingProposalRefresher`가 같은 측정값으로 다시 제안함(FR-015, 002 FR-019) (T034 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryFirstTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresherTest.kt) (S15P31E104-469)
- [x] T095 [P] [US2] 서버 테스트에서 `KEEP_NOT_ALLOWED`를 지우고, 첫 측정 예약에 `choice=KEEP`이 오면 `RESERVATION_TRANSITION_INVALID`인지 본다(contracts/README.md). 001 Phase 2가 `[1.6.0-보류]`로 뺀 `FirstAssessmentValidationTest`의 KEEP 테스트 1건은 이 Task에서 기대 사유를 바꿔 다시 살린다(001 T227이 이미 `RESERVATION_TRANSITION_INVALID`로 거절한다). (T035 변경) (server/src/test/java/com/learnrun/assessment/FirstAssessmentValidationTest.java) (S15P31E104-469)
- [x] T096 [P] [US2] 첫 여정 화면 UI test를 고친다: 체감 강도 뒤 여정 종류(늘리기/줄이기/버티기)·1단계 목표·이유·페이스 범위와 "시작" 버튼 하나만 보임, "기본으로 시작"·"조금 쉽게"와 확인 시트 없음, VDOT 값 미표시, "시작" 뒤 004 홈에 1단계(US2 AS2·AS8·AS9) (T036 변경) (android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/FirstLadderFlowTest.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModelTest.kt) (S15P31E104-469)
- [x] T097 [US2] `LadderRecommender.recommend(m, computation, target: ProfileStageTarget, rules: JourneyRules)`를 다시 만든다. 1단계 목표는 직접 계산하지 않고 004 `JourneyRules.firstJourney` 결과(`JourneyPreview`)에 이유 한 줄을 붙여 `LadderRecommendation`으로 돌려준다(`wrap(preview, m, computation)`은 재측정 새 여정 제안이 같이 쓴다). 체감 강도는 입력에서 빼고 `easier`와 80%·105% 계산을 지운다. 이때 `AssessmentRules`의 `RECOMMEND_RATIO`·`RECORD_MARGIN_RATIO`·`EASE_EXERTION`도 지운다(T079에서 옮김). VDOT·0.9·걷기 판별·상한·세계 기록은 004가 계산하고 003에 복제하지 않는다. 이유 문구 두 템플릿을 `AssessmentPhrases`에 두고 코치 규칙 검사를 통과시킨다. 004 T107이 먼저 있어야 한다(FR-011~FR-013, research R8) (T037 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/LadderRecommender.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentPhrases.kt) (S15P31E104-469)
- [x] T098 [US2] `ReservationPolicy`의 첫 측정 전이를 "시작" → `APPLIED` 하나로 줄이고 `LadderChoice`(`DEFAULT`·`EASIER`·`KEEP`) 분기를 지운다(data-model §3) (T038 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt) (S15P31E104-469)
- [x] T099 [US2] `AssessmentRepositoryImpl`·`ProposalWriter`를 새 port에 맞춘다. `saveValid`는 `LadderRecommendation.kind`와 추천 기록을 저장하고, 첫 측정 `start`는 001 `selectLadder`로 `StageState`를 만들며 `selectedFirstGoal = recommendedFirstGoal`, `startStageNumber = 1`로 둔다. 체감 강도 저장 전 목표가 바뀐 경우의 처리(T070)는 `ProfileStageTarget` 기준으로 유지한다(FR-015) (T039·T070 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/ProposalWriter.kt) (S15P31E104-469)
- [x] T100 [US2] 제안 화면을 첫 여정 화면으로 바꾼다. 여정 종류·1단계 목표·이유·페이스 범위와 "시작" 버튼 하나를 두고 "기본으로 시작"·"조금 쉽게"·확인 시트와 관련 문자열을 지운다(FR-013·FR-015, US2 AS2) (T042 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModel.kt, android/feature/assessment/src/main/res/values/strings.xml) 2026-11-09: "조금 쉽게"·확인 화면·"지금 스테이지 유지"와 관련 문자열을 지우고 "시작" 하나만 남겼다. 여정 종류 표시와 004 단계 목표 글을 더하고 215:2 시안과 대조해 다른 점을 docs/design/screens.md에 적었다. (S15P31E104-469)
- [x] T101 [US2] `PendingProposalRefresher`가 004 `LadderReplacementRule.checkReservation` 대신 추천 기록의 축·고정값·목표 기록과 `ProfileStageTarget.of(profile)`을 비교해 답하기 전 제안을 다시 만들게 한다(002 FR-019, research R9). DI에서 `LadderReplacementRule` 주입을 뺀다 (T040·T076 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresher.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentDataModule.kt) (S15P31E104-469)
- [x] T102 [US2] `StageLockedContent`의 측정 뒤 대기 상태 문구를 "이어서 첫 여정 시작하기"로 바꾸고, 결과 화면의 "시작 강도" 문구(`assessment_locked_pending`·`assessment_result_rules_unavailable` 등)를 첫 여정 기준으로 고친다(FR-016) (T043 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/locked/StageLockedContent.kt, android/feature/assessment/src/main/res/values/strings.xml) (S15P31E104-469)
- [x] T103 [US2] 서버 `MeasurementValidationPolicy`에서 `KEEP_NOT_ALLOWED`를 지우고 `choice=KEEP`을 `RESERVATION_TRANSITION_INVALID`로 거절한다(contracts/README.md). 2026-11-07 확인: 003 정책에는 `KEEP_NOT_ALLOWED` 검사가 없었고, 새 `choice=KEEP`은 001 1.6.0 `FoundationTransitions.checkReservationLegacyValues`가 이미 `RESERVATION_TRANSITION_INVALID`로 거절해 003 코드 변경은 없다. T095 테스트로 확인했다 (T044 변경) (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java) (S15P31E104-469)
- [x] T122 [P] [US2] `AssessmentEntryUiTest`의 측정 뒤 대기 상태 기대 문구를 "이어서 시작 강도 고르기"에서 "이어서 첫 여정 시작하기"로 바꾸고 누르면 첫 여정 화면으로 가는지 본다(FR-016) (T043 변경) (android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/AssessmentEntryUiTest.kt) (S15P31E104-469)
- [x] T123 [P] [US2] 중간 목표 선택 테스트를 쓴다: `FakeJourneyRules`가 `intermediateOptions`를 주면 첫 여정 화면에 선택지가 보이고 가장 큰 값이 기본 선택, 비어 있으면 선택지가 없음, 다른 값을 고르고 "시작"하면 `start(reservationId, journeyGoal)`에 고른 값이 넘어가고 저장소는 그 값을 001 `selectLadder`에 넘김, 고를 일이 없으면 null(FR-024, US2 AS10) (android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModelTest.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/FirstLadderFlowTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryFirstTest.kt) (S15P31E104-469)
- [x] T124 [US2] 중간 목표를 저장 흐름에 잇는다. `LadderRecommendation`에 `intermediateOptions`·`defaultIntermediate`를 두고 T097에서 `JourneyPreview` 값을 그대로 옮기며, `AssessmentRepository.start(reservationId, journeyGoal: Goal? = null)`와 `AssessmentRepositoryImpl`이 첫 측정 "시작" 때 고른 값을 001 `selectLadder`에 넘겨 004 `createInitialLadder`가 여정 목표로 쓰게 한다. 001 `selectLadder`·004 `createInitialLadder` signature에 `journeyGoal`이 없으면 001·004에 요청한다(FR-015·FR-024, data-model §4·§5) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/LadderRecommendation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/AssessmentRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt) 2026-11-09: 저장소·ViewModel 쪽만 했고 화면의 중간 목표 선택은 T125에서 붙인다. (S15P31E104-469)
- [x] T125 [US2] 첫 여정 화면에 중간 목표 선택을 붙인다. 구현 전 `docs/design/screens.md`에서 첫 여정 화면과 004 다음 목표 정하기 화면의 노드를 확인하고, 004가 둔 공용 중간 목표 선택 컴포넌트를 그대로 쓴다(없으면 004와 둘 곳을 정하고 003에서 따로 만들지 않는다). `intermediateOptions`가 있을 때만 보이고 기본 선택은 가장 큰 값이며, ViewModel은 고른 값을 들고 있다가 "시작" 때 `start`에 넘긴다(FR-024, US2 AS10) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendScreen.kt, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/LadderRecommendViewModel.kt) (S15P31E104-469)
- [x] T139 [US2] 003이 004·001에 가장 긴 연속 구간(`longestContinuous`)을 넘기던 호출을 지운다(`JourneyRules.firstJourney`, `StageRepository.selectLadder`, `ReassessmentLevelRule.evaluate`, `acceptReassessmentJourney`). 처음 달려요 측정과 이전 `WALK_RUN` 측정도 다른 측정과 같은 입력으로 첫 여정·재측정 수준을 받는다. 004 T167과 같은 MR에서 컴파일을 맞춘다(spec FR-013, 004 stage-interfaces §5·§6, 2026-11-09) (T097·T099·T112·T124 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/) 2026-11-09: 004 T167·T168·T169 일부(인자 제거, 기존 계정·다음 여정 분기 제거, 샘플)와 서버 `StageRuleValidator`의 처음 달려요 분기 제거를 같은 MR에서 맞췄다. 측정 run 없이 측정 결과만으로 다시 판단하므로 run이 없을 때의 우회 경로도 지웠다. (S15P31E104-469)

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
- [x] T104 [P] [US3] `AssessmentFixtures`의 무효 표본에서 이동 2분 50초를 9분 50초로 바꾸고, 3연속 표본(STOP+`SHORT_DISTANCE`)이 10분 기준에서 `SHORT_MOVING_TIME`으로 바뀌지 않게 이동 시간을 맞춘다(이 부분은 T079에서 함께 했다: 거리 부족 표본 둘을 10분 280m·270m로 바꿨다). 재측정 표본(현재 여정 5단계에서 7단계 수준, 1단계보다 낮은 수준, 버티기 여정 중 재측정)을 더한다(FR-009·FR-019·FR-021) (T045 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/assessment/AssessmentFixtures.kt) 2026-11-09: 재측정 표본은 측정값만 고정했다(1단계 이상 30분 5km, 1단계보다 낮은 10분 1km, 버티기 여정 중 15분 1.5km). 몇 단계 수준인지는 004 ReassessmentLevelRuleTest가 맡는다. (S15P31E104-470)
- [x] T105 [P] [US3] `ReassessmentEvaluatorTest`를 쓴다: 004 `ReassessmentLevelRule` 대역이 `AtStage(7)`을 주면 `Level(7)`이고 스테이지 상태는 그대로, `BelowFirstStage(preview)`면 그 미리보기에 이유 한 줄을 붙인 `ProposeNewJourney`, 체감 강도와 무관. 수준 계산 수치(0.9 없는 VDOT 환산, 버티기는 쉬지 않고 달린 시간·거리)는 004 테스트가 맡는다(FR-019, US3 AS4·AS5) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReassessmentEvaluatorTest.kt) (S15P31E104-470)
- [x] T106 [P] [US3] `ReservationPolicyReassessTest`를 다시 쓴다: 수준이 1단계 이상이면 추천 기록을 만들지 않음, 낮으면 `AWAITING_SELECTION`, "새 여정 시작" → `APPLIED`, "지금 여정 계속" → `CANCELLED`, 새 유효 측정이면 앞선 대기 `CANCELLED`, 무효는 아무것도 바꾸지 않음, `RESERVED`·`KEPT`는 만들지 않음(data-model §3) (T047 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/ReservationPolicyReassessTest.kt) (S15P31E104-470)
- [x] T107 [P] [US3] Room in-memory 테스트를 고친다: 재측정 `saveValid`가 `Level`이면 `null`을 돌려주고 `StageState`를 바꾸지 않음, `start`가 같은 트랜잭션에서 지금 여정을 끝내고 단계 번호 1인 새 여정을 만듦, `dismiss`는 `CANCELLED`만, 답하기 전 축·목표가 바뀌면 같은 측정값을 새 목표로 다시 판단해 여전히 1단계보다 낮을 때만 새 제안. `repropose` 테스트는 지운다(FR-019·FR-020) (T048 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryReassessTest.kt) 2026-11-09: 교체 예약·repropose 전제의 이전 `AssessmentRepositoryReassessTest`는 U2 저장소 변경(T099)과 함께 지웠고 이 Task에서 새로 쓴다. (S15P31E104-470)
- [x] T108 [P] [US3] FR-020 보존 테스트를 고친다: "새 여정 시작" 뒤 현재 스테이지가 1이고(번호 잇기 단언 삭제) 이전 run·스테이지 기록·측정 이력과 012 fake의 XP·연속 기록이 그대로인지 본다. 004 fake `prepareStart`의 `RESERVED` 적용 경로는 지운다 (T049 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReassessmentPreservesHistoryTest.kt) 2026-11-09: 이전 테스트는 T099와 함께 지웠고 이 Task에서 새로 쓴다. (S15P31E104-470)
- [x] T109 [P] [US3] 서버 테스트를 고친다: `RESERVED`·`KEPT` 상태와 `choice=KEEP`은 `RESERVATION_TRANSITION_INVALID`, 재측정 예약의 `AWAITING_SELECTION` → `APPLIED`(새 여정 시작)과 → `CANCELLED`(지금 여정 계속)는 받음(contracts/README.md, research R9). 001 Phase 2가 `[1.6.0-보류]`로 뺀 재측정 RESERVED 전제 테스트 3건(`ReassessmentValidationTest` 2건·`AssessmentMetricsQueryTest` SC-003 1건)은 이 Task에서 새 여정 시작·계속 흐름으로 다시 살린다. 2026-11-07: RESERVED·KEPT·KEEP 거절, CANCELLED 수용, `ReassessmentValidationTest`의 RESERVED 전제 테스트 정리는 T118에서 함께 했다. APPLIED 수용 테스트와 `AssessmentMetricsQueryTest` SC-003은 004 서버 여정 생성(004 T140~T142) 뒤에 한다 (T050 변경) (server/src/test/java/com/learnrun/assessment/ReassessmentValidationTest.java) 2026-11-09: `AssessmentMetricsQueryTest` SC-003을 재측정 제안에 답한 시각(CANCELLED)으로 다시 살렸다. 재측정 APPLIED 수용은 004 서버 여정 생성과 함께 들어온 `FoundationTransitionsTest.reassessmentStartsNewJourney`가 확인한다. (S15P31E104-470)
- [x] T110 [P] [US3] 무효·재측정 UI test를 고친다: 무효 사유 문구가 10분 기준, 재측정 수준이 1단계 이상이면 "지금은 7단계 수준이에요"만 보이고 단계 그대로, 낮으면 새 여정 제안과 "새 여정 시작"·"지금 여정 계속", "새로 짜기"·"지금 스테이지 유지"·"선택 후 다음 러닝부터 적용"·`ReselectionNotice` 없음, `LongRestReassessPrompt`의 "실력 재기"·"그냥 정하기"(US3 AS1·AS4~AS8). `ReselectionViewModelTest`는 지운다 (T051 변경) (android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/InvalidAndReassessFlowTest.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/reselect/ReselectionViewModelTest.kt) 2026-11-09: 무효 사유 10분 기준·수준 안내·새 여정 제안 두 키 테스트를 더했다. `LongRestReassessPrompt`는 T117대로 004 긴 휴식 안내로 대신해 003 테스트를 두지 않는다. (S15P31E104-470)
- [x] T111 [US3] 무효 사유·해결 방법 문구와 `InvalidAdvice` 설명의 "3분"을 "10분"으로 바꾼다(FR-009·FR-021) (T055 변경) (android/feature/assessment/src/main/res/values/strings.xml, android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/model/InvalidAdvice.kt) (S15P31E104-470)
- [x] T112 [US3] `ReassessmentEvaluator.evaluate(m, computation, ladder, stage, rule: ReassessmentLevelRule)`를 만든다. 수준과 새 여정 미리보기는 004 `ReassessmentLevelRule.evaluate`에서 받고, `AtStage(n)` → `Level(n)`, `BelowFirstStage(preview)` → T097 `LadderRecommender.wrap`으로 이유를 붙인 `ProposeNewJourney`로 옮기기만 한다(FR-019, contracts/android-interfaces.md, 004 stage-interfaces §6) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReassessmentEvaluator.kt) (S15P31E104-470)
- [x] T113 [US3] `ReservationPolicy`의 재측정 전이를 T106대로 바꾼다. `RESERVED`·`KEPT`와 앞선 `RESERVED` 취소 분기를 지운다(research R9) (T053 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/ReservationPolicy.kt) 2026-11-09: U2(T099·T106)에서 `ReservationPolicy`를 `onNewProposal`·`onStart`·`onCancel`로 줄일 때 함께 했다. (S15P31E104-470)
- [x] T114 [US3] `AssessmentRepositoryImpl`에 재측정 `saveValid`(`ReassessmentEvaluator` 결과에 따라 추천 기록을 만들거나 만들지 않음), 재측정 `start`(지금 여정 종료와 새 여정 생성을 한 트랜잭션, 004 여정 생성 호출), `dismiss`, `observeReassessmentOutcome`을 구현하고 재측정 `choose`·`repropose`를 지운다. `PendingProposalRefresher`의 재측정 제안 재판단도 여기서 붙인다(FR-019·FR-020) (T054 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/AssessmentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/assessment/PendingProposalRefresher.kt) (S15P31E104-470)
- [x] T115 [US3] 재측정 결과 화면을 바꾼다. `assessment/level/{runId}` destination에 "지금은 ○단계 수준이에요" 안내를 만들고, 1단계보다 낮으면 제안 화면 재측정 모드에 새 여정 1단계·이유·페이스와 "새 여정 시작"·"지금 여정 계속"을 둔다. "새로 짜기"·"지금 스테이지 유지"·"선택 후 다음 러닝부터 적용"을 지운다. 004 다음 목표 대기(`AwaitingNextGoal`) 중 재측정이면 수준 판단 없이 004 다음 목표 정하기로 `measurementId`를 넘긴다(004 contracts §6) (T056 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/recommend/, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/level/, android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt) 2026-11-09: `assessment/level/{runId}` 수준 안내와 새 여정 제안의 "새 여정 시작"·"지금 여정 계속"을 붙이고 "선택 후 다음 러닝부터 적용"을 지웠다. 004 다음 목표 대기 중 재측정은 `ReassessmentOutcome.AwaitingNextGoal`로 수준 판단 없이 측정만 남기고 다음 목표 정하기에 `measurementId`를 넘긴다. (S15P31E104-470)
- [x] T116 [US3] `ReselectionNotice`·`ReselectionViewModel`과 `LearnRunNavHost.kt`의 `reselectionRequired` 연결을 지운다(contracts/android-interfaces.md, 교체 예약 폐지) (T057·T059 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/reselect/, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-470)
- [x] T117 [US3] `LongRestReassessPrompt(onReassess, onSkip)`를 만든다. "오래 쉬었으니 실력을 다시 재 볼까요?"와 "실력 재기"·"그냥 정하기"이고 푸시는 없다. `LearnRunNavHost.kt`에서 004 다음 목표 정하기 화면이 `longBreak`일 때 넣고, "실력 재기"는 `assessment/reassess`로 보낸다. 004 slot이 없으면 004에 요청하고 그 전까지 자리 표시로 둔다(FR-018·FR-022) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/longrest/LongRestReassessPrompt.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) 2026-11-09: 004 다음 목표 정하기(004 T157)가 이미 `longBreak`일 때 긴 휴식 안내와 "실력 다시 재기" 키(→ `assessment/reassess`)를 같은 화면에 두어, 003 컴포넌트를 따로 만들지 않고 004 안내로 대신하기로 했다(사용자 결정). "그냥 정하기"는 안내를 두고 바로 목표를 정하는 것으로 갈음한다. (S15P31E104-470)
- [x] T118 [US3] 서버 `MeasurementValidationPolicy`의 상태 전이 검사를 T109대로 바꾼다. `RESERVED`·`KEPT`를 거절하고 사용자당 `RESERVED` 하나 검사(`checkOnePerStatus(RESERVED)`)를 지운다 (T060 변경) (server/src/main/java/com/learnrun/assessment/MeasurementValidationPolicy.java) (S15P31E104-470)
- [x] T126 [P] [US3] `InvalidStreakAdvisorTest`를 10분 기준으로 맞춘다. STOP+`SHORT_MOVING_TIME` 반복 표본의 이동 시간을 10분 미만 값으로 바꾸고, 9분 50초 무효 3회에서 "걷기는 멈춤이 아니에요"와 1분/1분 구성 권유가 그대로 강조되는지 본다(FR-021) (T046 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/InvalidStreakAdvisorTest.kt) (S15P31E104-470)
- [x] T127 [US3] `AssessmentResultViewModel`이 재측정 체감 강도 저장 뒤 `observeReassessmentOutcome` 결과로 이동을 나누게 한다: `Level`이면 `assessment/level/{runId}`, `ProposeNewJourney`면 `assessment/recommend/{reservationId}`. 첫 측정은 지금처럼 첫 여정 화면으로 간다. `AssessmentNavGraphTest`에 두 경로와 `assessment/level/{runId}` 등록을 더한다(FR-019, US3 AS4·AS5) (T051·T056 변경) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultViewModel.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/AssessmentNavGraphTest.kt) (S15P31E104-470)
- [x] T128 [US3] `LearnRunNavHost.kt`에서 `STAGE_RESELECT` route와 관련 navigation 테스트 기대를 지운다. 004 `TodayRunPlan.reselectionRequired` 필드 제거는 004 tasks를 따른다(contracts/android-interfaces.md) (T057·T059 변경) (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) 2026-11-09: app main의 route는 004가 먼저 지워 남은 navigation 테스트만 지웠다. (S15P31E104-470)
- [x] T129 [P] [US3] `LongRestReassessPrompt`에 상태별 `@Preview`를 붙이고 `LongRestReassessPromptTest`를 쓴다: "실력 재기"·"그냥 정하기" 콜백, 004 다음 목표 정하기에서 `longBreak`일 때만 보이고 여정 도중 홈에는 넣지 않음. 14일 판단(마지막 러닝 = 끝까지 마친 스테이지 러닝·첫 측정·재측정, 중단·무효 제외)은 004 `longBreak`를 그대로 쓰고 003에서 다시 세지 않는다(FR-018·FR-022, US3 AS8·AS9) (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/longrest/LongRestReassessPrompt.kt, android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/LongRestReassessPromptTest.kt) 2026-11-09: T117과 같이 004 안내로 대신한다. 상태별 확인은 004 `NextGoalScreen` 미리보기와 테스트(`next_goal_long_break`·`next_goal_reassess`)가 맡는다. (S15P31E104-470)
- [x] T140 [US3] 무효 3회 연속 안내에서 걷기·달리기 섞기(1분/1분) 권유를 "힘들면 속도를 줄이거나 걸어서라도 10분 동안 멈추지 말아요"로 바꾸고 `InvalidStreakAdvisorTest`·문구 리소스를 함께 고친다(spec FR-021, research R12, 2026-11-09) (T111·T126 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/assessment/InvalidStreakAdvisor.kt, android/feature/assessment/src/main/res/values/strings.xml, android/core/domain/src/test/kotlin/com/learnrun/core/domain/assessment/InvalidStreakAdvisorTest.kt) (S15P31E104-470)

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
- [x] T119 [P] 바뀐 golden 표본으로 `AssessmentGoldenExportTest`를 `LEARNRUN_UPDATE_GOLDEN=true`로 돌려 공용 파일을 새로 쓰고, 서버가 모두 받는지 다시 확인한다. 001 Phase 2가 `[1.6.0-보류]`로 뺀 `GoldenSyncAcceptanceTest` 1건과 004 Phase 2(T108 RECORD 예약 거절)가 `[1.6.0-보류]`로 뺀 앱 `AssessmentGoldenExportTest` 1건은 새 golden 표본으로 다시 살린다. (T061 변경) (shared/assessment/golden-foundation-sync.json, android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/AssessmentGoldenExportTest.kt, server/src/test/java/com/learnrun/assessment/GoldenSyncAcceptanceTest.java) 2026-11-09: 1.6.0에서 첫 StageState는 먼저 올린 여정 사다리를 참조하므로, Android가 `stage-ladders:sync`로 보낸 사다리 본문과 사용자 id를 golden 파일에 함께 내보내고 서버는 같은 사용자 id 계정에서 그 사다리부터 재생한다. (S15P31E104-471)
- [x] T120 004 실제 여정 규칙(VDOT·상한·세계 기록·단계 수준)으로 golden 테스트를 다시 돌려 spec 예시(3km/20분 → 30분 동안 3.97km, 4km/26분 → 10km 75:59)가 그대로 나오는지 확인하고, `prepareStart`·`checkReservation` 확인은 지운다(004 구현 뒤) (T064 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReservationApplyIntegrationTest.kt) 2026-11-09: `ReservationApplyIntegrationTest`를 004 실제 규칙으로 다시 써 두 예시를 저장 흐름에서 확인했다. 교체 예약 확인은 테스트와 함께 지웠다. (S15P31E104-471)
- [ ] T121 quickstart 시나리오를 2026-11-06 spec에 맞춘다(US2 2-2~2-8의 80%·체감 강도 보정·"조금 쉽게", US3 3-1의 이동 2분 50초 표본, 3-6~3-12의 교체 예약·번호 잇기·`ReselectionNotice`를 새 규칙으로). 그 뒤 `fakeDebug`·`serverDebug`에서 다시 돌려 결과를 기록한다 (T067 변경) (specs/003-first-assessment/quickstart.md, specs/003-first-assessment/verification.md) 2026-11-09: US2·US3 표를 새 규칙(004 VDOT 첫 여정, "시작" 하나, 중간 목표, 수준 안내·새 여정 즉시 시작·지금 여정 계속, 다음 목표 대기 재측정)으로 고쳤다. `fakeDebug`·`serverDebug` 실기기 재실행과 verification.md 기록이 남았다. (S15P31E104-471)
- [x] T130 004 실제 `JourneyRules`·`ReassessmentLevelRule`로 `LadderRecommenderTest`·`ReassessmentEvaluatorTest`를 다시 돌리고, `ReservationApplyIntegrationTest`에 첫 측정 "시작"과 재측정 "새 여정 시작"이 단계 번호 1인 여정을 만드는지, 중간 목표를 고르면 그 값이 여정 목표(`intermediateGoal=true`)로 저장되는지를 더한다(004 구현 뒤) (T064 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/ReservationApplyIntegrationTest.kt) 004 MR이 `[1.6.0-보류]`로 뺀 `ReservationApplyIntegrationTest`의 "실제 출발 준비는 빈도만 바뀌면 예약을 유지하고 9단계에 적용하며 이력을 보존한다" 1건도 이 Task에서 재측정 새 여정 1단계 기준으로 다시 살린다. 2026-11-09: 교체 예약 전제의 이전 `ReservationApplyIntegrationTest`는 T099와 함께 지웠고 이 Task에서 새로 쓴다. 2026-11-09: 실제 규칙 확인은 저장부터 여정 생성까지 잇는 `ReservationApplyIntegrationTest`와 `ReassessmentEvaluatorTest`(실제 `DefaultJourneyRules` 미리보기)로 했다. `LadderRecommenderTest`는 옮기기만 보는 대역 테스트로 둔다. (S15P31E104-471)
- [x] T131 004 기존 계정 처리(004 FR-043)가 들어오면 배포 전 `StageState`가 있던 계정이 마지막으로 적용한 유효 측정으로 004 `JourneyRules.firstJourney`와 같은 첫 여정을 받고, 러닝 기록·XP·측정 기록은 그대로인지 통합 테스트를 쓴다(FR-023, 004 구현 뒤) (android/core/data/src/test/kotlin/com/learnrun/core/data/assessment/LegacyStageRebuildTest.kt) (S15P31E104-471)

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

---

## 측정을 10분 전에 끝낼 때 확인 (S15P31E104-575)

- [x] T228 [US1] 측정 HUD의 "더 이상 못 뛰겠어요"는 이동 10분 전이면 "지금 끝내면 무효예요"와 남은 이동 시간을 보여 주는 확인 창(계속 달리기·끝내기)을 띄우고, 10분을 넘긴 뒤에는 바로 끝낸다(FR-005). 화면 테스트 포함 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/hud/AssessmentHud.kt)

## 무효 결과 설명 문단 정리 (S15P31E104-576)

- [x] T229 [US3] 무효 측정 결과에서 제목 아래 설명 문단("10분은 달려야 실력을 잴 수 있어요…" 등 사유별 5개)을 빼고, 제목 다음에 바로 "다시 잴 때는" 카드가 오게 한다. 모든 무효 사유에 같다(FR-017 개정) (`android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/InvalidResultScreen.kt`, `android/feature/assessment/src/main/res/values/strings.xml`, `android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/InvalidAndReassessFlowTest.kt`) (S15P31E104-576)

## Dependencies & Execution Order

### Phase Dependencies

- **선행 조건**: 001 Foundational(1.1.0 포함)이 끝나야 한다(`RunRepository`·`StageRepository`, 001 표와 migration, nullable `GoalSnapshot.goal`·`MeasurementResult.estimatedTargetTimeMs`·`Tracking.segments`, `SampleRunGenerator`, `PhraseRegistry`·`CoachPhraseRuleChecker`·`checkCoachPhrases`, `foundation:sync`, `LearnRunNavHost.kt`·`SettingsScreen.kt`). 002 프로필 값은 fixture로 대신하므로 002 구현을 기다리지 않는다.
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase들.
- **US1 (P1)**: Foundational 뒤 시작.
- **US2 (P1)**: `MeasurementCalculator`(US1 T026)의 결과를 입력으로 쓰지만 golden 표본의 측정값을 직접 넣어 따로 검증할 수 있다.
- **US3 (P2)**: US2의 `ReservationPolicy`·`AssessmentRepositoryImpl`·제안 화면을 확장한다. 같은 파일이라 US2 뒤에 한다.
- **Polish (Phase 6)**: T062는 005, T063은 006, T064·T065는 004 구현 뒤.
- **2026-11-09 처음 달려요 측정 변경(T132~T140)**: T132 → T133·T134·T135 테스트 → T136·T137 → T138 순서다. T139는 004 T167(`longestContinuous` 인자 제거)과 같은 MR에서 컴파일을 맞춘다. T140은 T111·T126 뒤다. 시작 전이던 T080·T091에서는 가장 긴 달리기 구간 작업을 같은 날 지웠고, 이미 구현된 T084·T085·T089의 계산은 T141로 걷어 낸다. T141은 T139와 같은 MR이어야 컴파일된다.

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
