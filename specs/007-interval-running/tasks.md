Epic: S15P31E104-136

# Tasks: 인터벌 러닝

**Input**: `specs/007-interval-running/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료, 006 Foundational 완료(`RunPolicy`(`initialRecord` 포함)·`RunSessionReader`·`VoiceGuidance` 인터페이스와 `FakeRunEngine`). 001 계약 1.1.0에서 쓰는 필드는 아래 Dependencies 절에 모았다.

**Tests**: quickstart가 정한 구성·판정 표 기반 JUnit5 테스트, 006 `FakeRunEngine` tick으로 정책 coroutines-test, 화면 조각 Compose UI test를 넣는다. 실제 006 엔진과 묶는 통합 테스트는 `app` 모듈 androidTest에 둔다. 각 phase에서 테스트 task를 구현 task보다 앞에 둔다. 전환 시각 녹음과 사용자 테스트는 Polish phase에 둔다.

**Organization**: User Story별로 phase를 나눠 각 Story를 따로 구현·검증할 수 있게 했다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있음
- **[Story]**: User Story phase의 task만 `[US1]`처럼 표시
- 공통 접두어
  - domain: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/`
  - domain test: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/`
  - fixtures: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/interval/`
  - feature: `android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/`

---

## Phase 1: Setup (S15P31E104-137)

**Purpose**: `feature/interval` 모듈 생성. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [x] T001 `feature/interval` 모듈 생성과 `settings.gradle.kts` 등록, `core/domain`·`core/designsystem` 의존 추가. 다른 feature 모듈에는 의존하지 않는다 (android/feature/interval/build.gradle.kts, android/settings.gradle.kts)

---

## Phase 2: Foundational (S15P31E104-138)

**Purpose**: 모든 User Story가 같이 쓰는 인터벌 타입, 초안 값, 샘플, 문구 키

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [x] T002 [P] 초안 값 묶음 `IntervalRuleConfig`(버전 `interval-1`): 워밍업 5분, 빠르게 1분 + 회복 2분 × 6, 쿨다운 3분, 빠른 구간 −30초/km·하한 180초/km, 예고 10초, 통과 0.70, 완료 0.5, 판정 제외 상한 0.5, 구간 판정 시간 하한 0.5(`minJudgedRatio`), 피로 조정 20초/km·2회, 심박 Z4 80~90%·Z2 60~70% (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalRuleConfig.kt)
- [x] T003 [P] 타입 정의: `IntervalPlan`(variant·source·stageTargetPace·heartRateBasis·segments·ruleVersion), `IntervalSegmentPlan`, `IntervalPlanInput`, `SegmentKind`, `SegmentStatus`, `IntervalPolicyState`, `IntervalSummary`, `IntervalAdjustment`, `ExcludedReason`(001 계약 1.1.0의 PAUSED·SIGNAL_LOST·STOPPED_EXCLUDED·APP_GAP·UNFINISHED), `IntervalView`, `ActiveSegment` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPlan.kt)
- [x] T004 [P] 샘플: 사용자 A(CURRENT, 7:00~7:30, 휴대폰만)·B(NEW)·C(A + 휴대폰+워치, 최대 심박 190), 구간 결과가 채워진 완료·미완료·제외 포함·심박 일부 null 기록, 008 FATIGUE·OVERLOAD·DRIFT 신호 주입 도우미 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/interval/IntervalSamples.kt)
- [x] T005 [P] 007 문구 키를 001 `PhraseRegistry`로 등록: `interval.warmup`, `interval.pre_fast`, `interval.pre_run`, `interval.pre_recovery`, `interval.pre_walk`, `interval.pre_cooldown`, `interval.fast`, `interval.run`, `interval.recovery`, `interval.walk`, `interval.cooldown`, `interval.done`, `interval.adjust_easier`, `interval.switch_recovery`, `interval.suggest_finish`. `IntervalPhrases`를 `PhraseSource`로 만들고 `CoachPhraseSources.ALL`에 더해 `checkCoachPhrases` 검사 대상에 넣는다. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPhrases.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/CoachPhraseSources.kt)
- [x] T006 문구 규칙 테스트: 007 phraseKey 전체를 `CoachPhraseRuleChecker`로 검사해 위반 0건, 원인·질환 표현 없음, 회복 구간 문구 "천천히 2분, 걸어도 괜찮아요"가 한 문장인지 확인 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/IntervalPhraseRuleTest.kt)

**Checkpoint**: 타입·샘플·문구가 준비돼 구성, 실행·판정, 결과 화면을 따로 시작할 수 있다.

---

## Phase 3: User Story 1 - 오늘 인터벌 구성을 보고 시작한다 (Priority: P1) 🎯 MVP (S15P31E104-140)

**Goal**: 005 시작 화면의 인터벌 구역 slot(`IntervalPlanSection`)에 구성(워밍업·빠른/회복 구간·쿨다운·목표 페이스·심박 구간)을 보여 주고, 시작하면 006 `RunPolicy.initialRecord`로 구성이 001 `intervals`와 `intervalSummary`에 run 생성과 함께 저장된 채 워밍업부터 시작한다. 기록 도전으로 바꾸면 인터벌 구성이 만들어지지 않는다.

**Independent Test**: 004 배치 없이 기록 유지 자리에서 인터벌을 고르는 경로로 샘플 A·B·C의 구역 내용을 확인하고, `initialRecord`가 계획 `intervals` 14개와 `intervalSummary` 구성 정보를 돌려주면 통과. 실제 트랜잭션 저장은 006 시작 저장 테스트와 Polish 연동 확인에서 본다.

### Tests for User Story 1

- [x] T007 [P] [US1] `IntervalPlanner` 테스트: A는 기본 구성·빠른 목표 6:30~7:00·회복 null, B는 `WALK_RUN` 라벨 "러닝"/"걷기"·러닝 목표는 스테이지 범위 그대로, C는 빠른 152~171bpm·회복 114~133bpm, 빠른 쪽 180초/km 하한, `selectedKind≠INTERVAL`이면 `NOT_INTERVAL`, `mode=WATCH`면 `WATCH_ONLY_NOT_ALLOWED`, 같은 입력 같은 결과 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalPlannerTest.kt)
- [x] T008 [P] [US1] `IntervalPlanSection` Compose UI 테스트: 첫 줄에 빠른 구간 횟수, 워밍업·쿨다운 길이, "빠르게 1분 + 천천히 2분 × 6"(B는 "달리기 1분 + 걷기 2분 × 6"), 회복 "천천히 또는 걷기", C는 구간별 bpm과 추정 표시, 버튼 없음 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/plan/IntervalPlanSectionTest.kt)
- [x] T009 [P] [US1] 시작 보충값 테스트: `IntervalPolicy.initialRecord`가 계획 `intervals` 14개(실제 값 null, 첫 구간 워밍업)와 `intervalSummary` 구성 정보(variant·source·stageTargetPace·심박 기준, 결과 값 null)를 돌려주고, `initialState`는 워밍업 ACTIVE·`currentIndex=0` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalInitialRecordTest.kt)
- [x] T010 [P] [US1] 인터벌 선택 해제 테스트(FR-007): 기록 도전이 기본인 러닝에서 선택 종류를 기록 유지 → 인터벌로 바꾸면 `build`가 구성을 만들고(`source=USER_SELECTED`), 다시 기록 도전으로 바꾸면 `NOT_INTERVAL`로 구성이 없으며, 인터벌 예정 러닝(`source=PLACEMENT`)에서도 기록 도전이면 구성이 없음. 판단은 이번에 선택한 종류로만 한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalSelectionTest.kt)

### Implementation for User Story 1

- [x] T011 [P] [US1] `IntervalPlanner.build`: 기본·걷기달리기 구성, 빠른 구간 목표(DEFAULT는 스테이지 범위 양쪽 −30초/km, 폭 유지, 180초 하한, WALK_RUN은 스테이지 범위 그대로), 휴대폰+워치 심박 구간(하한 올림·상한 내림), 검증 규칙, 화면용 `totalPlannedMs`·`repetitions`·라벨 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPlanner.kt)
- [x] T012 [P] [US1] `IntervalPlanSection(plan)` 컴포저블: 005 시작 화면 인터벌 구역 slot에 들어가는 조각. 005 ViewModel이 `IntervalPlanner.build`로 만든 plan을 받아 버튼 없이 구성만 보여 줌 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/plan/IntervalPlanSection.kt)
- [x] T013 [US1] `IntervalPolicy.initialRecord`·`initialState`: plan을 001 `Interval` 계획 필드와 `intervalSummary` 구성 정보로 나눠 `RecordSupplement`로 돌려주고, `IntervalPolicyState`(currentIndex 0, 워밍업 ACTIVE) 생성. 001 계약 1.1.0의 `intervalSummary` 필드 필요 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPolicy.kt)
- [x] T014 [US1] Hilt 모듈: `IntervalPolicy`를 `RunPolicy` `@IntoMap(INTERVAL)`로 등록 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/di/IntervalModule.kt)

**Checkpoint**: 구성을 보여 주고 시작 보충값을 만든다. 005 slot 데모와 006 시작 저장 연동이 가능하다.

---

## Phase 4: User Story 2 - 구간이 바뀔 때 듣고, 구간별로 판정받는다 (Priority: P1) (S15P31E104-142)

**Goal**: 이동 시간 기준 구간 타이머로 전환 10초 전 예고와 전환 안내를 내고, 화면에 구간·남은 시간·n/N을 보여 주며, 끝나면 구간별 목표 범위 비율과 빠른·회복 평균·완료·통과를 저장한다.

**Independent Test**: `FakeRunEngine`으로 26분 인터벌을 재생해 4:50 예고·5:00 전환 안내가 나오고 화면이 "1/6"으로 바뀌며, 끝난 뒤 구간마다 `inRangeTimeRatio`와 `intervalSummary`가 저장되면 통과.

### Tests for User Story 2

- [x] T015 [P] [US2] `IntervalPolicy` 실행 테스트(`FakeRunEngine`): 워밍업 4:50 `interval.pre_fast`, 5:00 `interval.fast`와 `IntervalView`(빠른 구간·남은 1:00·1/6), 6:00 `interval.recovery`, `wakeAtMovingMs`로 예고·전환 시점 예약, 전환 요청은 `interruptLower=true`, 빠른 구간만 `paceCues={FAST, IN_RANGE}`·회복·워밍업·쿨다운은 빈 집합, `disableCues`에 `GOAL_COMPLETED`, 쿨다운 끝 `interval.done` 1회 뒤 `policyTag="AFTER"`, 쿨다운 뒤에도 자동 종료 없이 기록이 이어지고 그 시간은 쿨다운 `movingMs`에 더해지지 않음(FR-029) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalPolicyRunTest.kt)
- [x] T016 [P] [US2] 일시정지·복구 테스트: 빠른 구간 20초에 수동 일시정지 40초 뒤 재개하면 남은 0:40부터, 회복 구간 4km/h 걷기에서 페이스 안내 요청 0건, 직렬화한 `policyState`로 복구하면 같은 구간·남은 시간 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalPolicyRecoveryTest.kt)
- [x] T017 [P] [US2] `SegmentJudge` 테스트: 빠른 구간 느림 30초 + 범위 안 30초 = 0.5, 회복은 스테이지 범위 빠른 쪽보다 느리거나 같은 초 비율, 걷기는 항상 달성, `SIGNAL_LOST`·`STOPPED_EXCLUDED`·`APP_GAP` 초는 분모·분자에서 빼고 남은 판정 초로 계산(1분 구간 중 멈춤 20초 → 40초로 판정), 판정 초가 이동 초의 50% 미만이거나 `UNFINISHED`면 구간 제외하고 사유는 정해진 순서의 첫 번째, 일시정지만 있던 구간은 그대로 판정, 쿨다운이 끝난 뒤의 초는 어느 구간 판정에도 들어가지 않음(FR-029), 워밍업·쿨다운은 null·excluded=false, 심박은 신뢰 샘플 5초 유지 시간 가중·덮인 비율 50% 미만이면 null (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/SegmentJudgeTest.kt)
- [x] T018 [P] [US2] `IntervalSummaryCalculator` 테스트: 분모는 계획된 빠른·회복 구간 전체 수(12)이고 끝난 구간 5/12 미완료·6/12 완료, 빠른 평균 0.70 통과·0.69 실패, 회복 평균 0.0·빠른 0.8 통과, 끝난 빠른 4개 중 2개가 판정 초 50% 미만으로 제외(예: `SIGNAL_LOST` 40초)면 `judgeable=false`·`passed=null`·`completed` 유지, `SIGNAL_LOST`가 일부만 걸쳐 판정 초 50% 이상인 구간은 제외로 세지 않음, 제외 판단은 끝난 구간만 보고 PLANNED 구간은 세지 않음, 미완료면 `passed=null`, 케이던스 무효 기록도 결과 불변, SC-003용으로 완료 샘플 전체에 구간 판정·평균·통과가 채워짐 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalSummaryCalculatorTest.kt)
- [x] T019 [P] [US2] `IntervalRunPanel` Compose UI 테스트: 구간 종류·라벨·남은 시간·n/N·빠른 구간 목표 범위·심박 범위(있으면)·전체 남은 시간 표시 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/run/IntervalRunPanelTest.kt)

### Implementation for User Story 2

- [x] T020 [US2] `IntervalPolicy.onTick`·`onEvent`: 이동 시간 기준 구간 타이머, 10초 전 예고·전환 안내 요청(`source=INTERVAL`), 구간별 `targetPace`·`paceCues`·`wakeAtMovingMs`·`view` 반환, 쿨다운 뒤 `interval.done`, `disableCues={GOAL_COMPLETED}` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPolicy.kt)
- [x] T021 [US2] 구간 경계 노출: `RunSample.policyTag`(`WARMUP:0`, `FAST:n`, `RECOVERY:n`, `COOLDOWN:0`, `AFTER`)와 008이 구독하는 `IntervalSegmentsReader.current: StateFlow<ActiveSegment?>`. 인터페이스는 domain에 두고, 구현은 006 `RunSessionReader.snapshot`의 `IntervalView`가 바뀔 때 갱신한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalSegmentsReader.kt, android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/run/IntervalSegmentsTracker.kt)
- [x] T022 [P] [US2] `SegmentJudge`: 구간 안 매초 `PaceSecond`(초별 시각·페이스, 007 domain 타입)와 001 `Tracking`의 `pauses`·`segments`·`heartRateSamples`로 제외 사유 초를 뺀 판정 초 기준 범위 비율·심박 비율, 판정 초 50% 미만 구간 제외와 사유(정해진 순서의 첫 번째) 계산. 013 심박 보충 재계산이 같은 함수를 쓰게 공개 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/SegmentJudge.kt)
- [x] T023 [P] [US2] `IntervalSummaryCalculator`: 끝난 구간 수(DONE·CUT) / 계획된 빠른·회복 구간 수로 완료, 빠른·회복 단순 평균, 끝난 빠른 구간 기준 judgeable, passed (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalSummaryCalculator.kt)
- [x] T024 [US2] `IntervalPolicy.finalize`: 진행 중 구간 `UNFINISHED`, 001 `Interval` 실제 필드(시각·이동 시간·평균 페이스·비율·제외)와 `intervalSummary` 결과, `tracking.completed`에 같은 완료 값 반환(006이 저장). 001 계약 1.1.0의 `intervalSummary`와 `Interval.excludedReason` 코드 목록 필요 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPolicy.kt)
- [x] T025 [P] [US2] `IntervalRunPanel` 컴포저블: 006 러닝 화면이 `policyView`가 `IntervalView`일 때 큰 숫자 영역 대신 꽂는 조각 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/run/IntervalRunPanel.kt)

**Checkpoint**: P1 Story 두 개로 인터벌 한 번을 구성·실행·판정·저장할 수 있다.

---

## Phase 5: User Story 3 - 인터벌 결과를 본다 (Priority: P2) (S15P31E104-144)

**Goal**: 009 결과 화면 안 인터벌 섹션에 구간별 달성률 막대, 빠른·회복 평균, 통과 여부, 심박 달성률(워치)을 보여 주고, 013이 심박을 나중에 채우면 심박 비율만 갱신한다.

**Independent Test**: 구간 결과가 들어 있는 샘플 기록으로 섹션을 열어 막대·평균·통과가 기록 값과 같고, 심박 보충 주입 뒤 해당 구간 심박만 바뀌며 통과는 그대로면 통과.

### Tests for User Story 3

- [x] T026 [P] [US3] `IntervalResultSection` Compose UI 테스트: 빠른 6·회복 6 막대 순서, 빠른 평균·회복 평균(참고)·통과, `excluded` 구간 "판정 제외"와 평균 제외, 워치 기록은 막대 옆 심박 비율·보충 중이면 "심박 채우는 중", `passed=null` 안내 문구, 조정 구간 표시, 점수·별 없음 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/result/IntervalResultSectionTest.kt)
- [x] T027 [P] [US3] `IntervalHeartRateRecalculator` 테스트: 심박 일부 null 샘플에 보충 심박 주입 시 해당 구간 `inHeartRateRangeRatio`만 갱신, `inRangeTimeRatio`·평균·`completed`·`passed` 불변, tracking 갱신 1건 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/IntervalHeartRateRecalculatorTest.kt)

### Implementation for User Story 3

- [x] T028 [P] [US3] `IntervalResultSection(intervals, summary)` 컴포저블: 막대·평균·통과·판정 제외·심박·조정 표시 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/result/IntervalResultSection.kt)
- [x] T029 [P] [US3] `IntervalHeartRateRecalculator`: `RunRepository.observe(runId)`의 `heartRateSamples` 변화 또는 013 호출로 `SegmentJudge` 심박 비율만 다시 계산해 tracking 영역 갱신 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/IntervalHeartRateRecalculator.kt)

**Checkpoint**: 결과 섹션이 샘플 기록만으로 동작한다. 009 slot 연결은 Polish에서 한다.

---

## Phase 6: User Story 4 - 힘들면 강도를 낮춘다 (Priority: P3) (S15P31E104-146)

**Goal**: 008 피로 신호에 다음 빠른 구간 목표를 늦추고, 과강도 신호에 바로 회복 구간으로 바꾸며, 조정이 2회에 이른 뒤 오는 피로 신호에는 조정 없이 종료를 제안한다. 조정 내역을 `intervalSummary.adjustments`에 남긴다.

**Independent Test**: 008 fake 신호를 주입해 피로 뒤 다음 빠른 구간이 6:50~7:20, 과강도 뒤 1초 안 `CUT`·회복 시작, 조정 2회 뒤 종료 제안, `intervalSummary.adjustments`에 내역이 남으면 통과.

### Tests for User Story 4

- [x] T030 [P] [US4] `IntervalPolicy.onExternalSignal` 테스트: 빠른 구간 2 중 FATIGUE면 구간 2 유지·구간 3부터 6:50~7:20·`interval.adjust_easier`·`adjusted=true`·`originalTargetPace` 저장, 빠른 구간 중 OVERLOAD면 1초 안 `CUT`·계획 길이 회복 시작·`interval.switch_recovery`, 회복·워밍업·쿨다운 중 OVERLOAD는 조정으로 세지 않음, 조정 2회 뒤 세 번째 FATIGUE면 조정 없이 `interval.suggest_finish`·`suggestFinish=true`, 2회 뒤 OVERLOAD는 횟수와 관계없이 회복 전환 + 종료 제안, 같은 신호 id 2번은 한 번만, DRIFT 무시 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalPolicyAdjustmentTest.kt)
- [x] T031 [P] [US4] 조정 판정 테스트: 조정된 빠른 구간은 조정된 목표로 `inRangeTimeRatio` 계산, `intervalSummary.adjustments`에 시각·사유·신호 id·구간·전후 목표 기록, OVERLOAD는 페이스 값 null, `finishSuggestedAt` 저장 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/interval/IntervalAdjustmentJudgeTest.kt)

### Implementation for User Story 4

- [x] T032 [US4] `IntervalPolicy.onExternalSignal`: 신호 id 중복 방지, 피로 누적 오프셋(`paceOffsetSecPerKm`), 과강도 `CUT`·회복 전환과 즉시 `wakeAtMovingMs`, 조정 횟수·세 번째 신호부터 제안만 하는 규칙 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPolicy.kt)
- [x] T033 [US4] `finalize`에 조정 반영: 조정 구간 판정 목표, `adjustmentCount`·`adjustments`·`finishSuggestedAt` 저장 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/interval/IntervalPolicy.kt)
- [x] T034 [US4] `IntervalRunPanel`에 조정 표시와 종료 제안 카드("계속"을 누르면 기록 이어짐) 추가 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/run/IntervalRunPanel.kt)

**Checkpoint**: 모든 User Story가 fake 엔진·fake 신호로 독립 검증된다.

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-148)

**Purpose**: 005·006·008·009·013 연동 확인, 에뮬레이터·실기기 검증, 사용자 테스트

> 2026-11-05 인터벌 제거(Phase 9)로 T041~T043은 하지 않는다.

- [x] T035 시작 연동 확인 테스트: 005 시작 화면에서 인터벌을 고르면 `IntervalPlanSection`이 펼쳐지고, 기록 도전으로 바꾸면 접히며 plan이 버려지는지, 시작 버튼이 `RunSessionController.start(policy=INTERVAL, policyInput=plan)`을 불러 계획 `intervals`·`intervalSummary`가 run과 함께 저장되는지, 인터벌 예정 러닝에서 기록 도전을 고르면 `kind=CHALLENGE`·인터벌 없이 시작하는지 확인. 연결 코드는 005가 만든다 (android/app/src/androidTest/kotlin/com/learnrun/app/interval/IntervalStartWiringTest.kt)
- [x] T036 006 러닝 화면 `policyView` slot에 `IntervalRunPanel`, 009 결과 화면 인터벌 자리에 `IntervalResultSection` 연결, 009 그래프 띠가 `intervals` 시작·끝과 일치하는지 확인 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T037 013 심박 보충 완료 이벤트를 `IntervalHeartRateRecalculator`에 fake 대신 연결. 008 신호는 006 엔진이 `onExternalSignal`로 넘기므로 007이 따로 구독하지 않는다 (android/feature/interval/src/main/kotlin/com/learnrun/feature/interval/di/IntervalModule.kt)
- [x] T038 001 계약 1.1.0 반영 확인: `intervalSummary`·`IntervalAdjustment`·`Interval.excludedReason` 코드가 Room ↔ OpenAPI 매핑에서 그대로 오가는지 계약 테스트 (android/feature/interval/src/test/kotlin/com/learnrun/feature/interval/IntervalOutputContractTest.kt)
- [x] T039 [P] 통합 테스트: 실제 006 엔진 + 008 fake `SharedFlow<FatigueSignal>`으로 같은 tick의 전환·008·페이스 요청이 전환 → 008 → 페이스 순서로 재생되고 재생 중 페이스 안내가 끊김, 완료한 인터벌을 004가 기록 유지 1회로 인정하고 현재 스테이지는 그대로. feature 모듈끼리 의존하지 않도록 `app` 모듈에 둔다 (android/app/src/androidTest/kotlin/com/learnrun/app/interval/IntervalEngineIntegrationTest.kt)
- [x] T040 에뮬레이터 검증: GPX 재생으로 26분 인터벌 전체를 화면 끈 상태로 실행, 전환 안내 14회 이상이 `voiceLogs`에 남음, 앱 강제 종료 후 이어 가면 같은 구간·남은 시간에서 재개되고 공백은 `APP_GAP` 제외 (android/app/src/androidTest/kotlin/com/learnrun/app/interval/IntervalEmulatorRunTest.kt)
- [ ] T041 실기기 전환 시각 측정: Galaxy·이어폰·음악 재생 상태로 인터벌 5회 녹음, `intervals.startedAt`과 녹음상 발화 시작 차이 ±2초 안 비율 95% 이상 확인. 못 넘으면 고정 전환 문구 미리 합성 방식으로 다시 측정 (specs/007-interval-running/field-test-results.md)
- [ ] T042 [P] 실기기 워치 끊김: 휴대폰+워치로 달리다 워치 연결을 3분 끊었다 다시 연결, 페이스 판정 계속·끊긴 구간 심박이 013 보충 뒤 채워지는지 확인 (specs/007-interval-running/field-test-results.md)
- [ ] T043 [P] 사용자 테스트: 구역을 본 직후 "오늘 몇 번 빠르게 달리나요?" 정답률 80% 이상, 처음 달려요 사용자 걷기·달리기 인터벌 완료율 80% 이상, 결과 화면 인터벌 섹션 열람률 90% 이상(화면 이벤트 로그) (specs/007-interval-running/field-test-results.md)

---

## Dependencies & Execution Order

### Phase 의존성

- **선행 spec**: 001 Setup·Foundational, 006 Foundational(T004~T023: `RunPolicy`, `RunSessionReader`, `VoiceGuidance`, `FakeRunEngine`, `TrackReplaySource`)이 끝나야 Phase 1을 시작한다. 006 US1 엔진(정책 호출부·`wakeAtMovingMs`·`onExternalSignal` 전달·`initialRecord` 시작 저장)과 US3 음성 큐는 Polish의 통합 task(T035·T039·T040) 전에 끝나야 한다.
- **Setup(1)** → **Foundational(2)** → US1(3) → US2(4) → US3(5)·US4(6) → Polish(7)
- US1과 US2는 둘 다 P1이고 `IntervalPolicy.kt`를 같이 고친다. US2의 테스트와 `SegmentJudge`·`IntervalSummaryCalculator`는 US1과 병렬로 해도 되지만 `IntervalPolicy.kt` 수정(T013 → T020 → T024 → T032 → T033)은 순서대로 한다.
- US3은 `SegmentJudge`(T022)와 타입(T003)만 있으면 샘플 기록으로 시작할 수 있다. US4는 US2의 `IntervalPolicy` 실행부(T020)가 있어야 한다.

### 001 계약 1.1.0에서 쓰는 것 (contracts/interval-result.md, 006 contracts/run-record-output.md와 함께)

- `Tracking.intervalSummary`(`IntervalSummary`, `IntervalAdjustment` 스키마): T013, T024, T033, T038
- `Interval.excludedReason` 코드 목록(PAUSED·SIGNAL_LOST·STOPPED_EXCLUDED·APP_GAP·UNFINISHED): T024, T038
- `Tracking.completed`(006 FR-039, 006이 저장): T024
- 001 1.1.0이 머지되기 전에는 Room 로컬 저장과 domain 계산까지만 하고 서버 매핑·계약 테스트(T038)는 머지 뒤 진행한다.

### 006 머지 전 진행 범위 (2026-10-20)

006 Foundational(`RunPolicy`·`RunSample`·`FakeRunEngine`·`VoiceGuidance`)이 아직 dev에 없어, 006이 머지되기 전에는 그것 없이 되는 task만 한다.

- 지금 진행: T001~T008, T010~T012, T017~T019, T022, T023, T025~T029
- 006 머지 뒤 진행: T009, T013~T016, T020, T021, T024, US4 전체(T030~T034), Polish 전체(T035~T043)
- `SegmentJudge`(T022)는 006 `RunSample` 대신 007 domain 타입 `PaceSecond`(초별 시각·페이스) 목록을 받는다. `RunSample` → `PaceSecond` 변환은 T024 `finalize`에서 한다.
- 일부 task만 끝난 phase(U1·U2)는 끝난 task까지 MR로 머지하고, Jira 이슈는 In Progress로 둔다. 남은 task는 006 머지 뒤 같은 브랜치 이름·Jira 키로 MR을 하나 더 올린다.

### Polish 남은 확인 (2026-10-21)

- T036: 006 러닝 화면 slot 연결은 끝났다(`app` `RunPolicySlot`). 남은 것은 두 가지다. 009 결과 화면에 `IntervalResultSection`을 연결하는 일(009 머지 뒤)과, 계약대로 패널이 006 `RunScreen`의 큰 숫자 영역을 대신하게 하는 일이다. 지금은 큰 숫자 아래에 그려지고, 이 배치는 006 화면 쪽에서 고친다. (2026-10-27) 009 결과 화면 연결은 앱 `ResultSlots`(LearnRunNavHost.kt)로 모으고 `IntervalResultSlotTest`로 007 섹션이 그려지는지와 그래프 빠른·회복 띠가 `intervals` 시작·끝과 같은지 확인했다. 큰 숫자 영역 배치는 006 계약에 없는 규칙이라 T046으로 옮겼다.
- T039: 테스트는 기기 없이 돌아서 `android/app/src/test/kotlin/com/learnrun/app/interval/IntervalEngineIntegrationTest.kt`(JVM)에 두었다. 같은 tick 순서, 재생 중 끊김, 완료·조정 저장, 일시정지 구간 판정은 확인했다. 004 "기록 유지 1회 인정"은 004 `JudgementRule`이 구현돼 같은 테스트에서 저장된 run을 판정해 확인했다(인정 1회, 승급 없음, 현재 스테이지 그대로).
- T035 (2026-10-27): 기기 없이 돌아서 `android/app/src/test/kotlin/com/learnrun/app/interval/IntervalStartWiringTest.kt`(Robolectric)에 두었다. 실제 앱 NavHost로 펼침·접힘·시작 요청(`INTERVAL` 정책·계획)과 인터벌 예정 러닝의 도전 전환을 보고, 저장할 계획 구간·요약은 006이 시작 때 부르는 `IntervalPolicy.initialRecord`로 확인한다. 실제 Room 저장 경로는 005 `StartRunIntegrationTest`가 본다.
- T037 (2026-10-27): 001 심박 보충 묶음이 구간 심박 비율 변경을 받게 한 뒤(T044) 013 알림을 008과 같이 받게 하고(T045), `IntervalHeartRateBackfillListener`가 알림마다 `IntervalHeartRateRecalculator.recalculateWithRetry`를 불러 `RepositoryIntervalHeartRateWriter`로 저장한다. 앱 시작 때 `LearnRunApplication`에서 `install()`한다. 알림이 유실되면(프로세스 종료 등) 그 기록은 다시 계산하지 않는다.
- T046 (2026-10-29): 문서를 코드에 맞췄다. 10/27 하이파이 디자인 뒤 006 `RunScreen`은 인터벌이면 `policySlot` 구간 카드를 남은 시간 카드 자리에 그리고, 페이스 카드와 다음 구간 한 줄이 붙은 보조 지표 카드를 이어 그린다. 멈춤 중에도 멈춤 카드 대신 이 구성을 쓴다. 006 `contracts/run-session.md`(1.3.0)에 "화면 — 정책 slot 배치"를 추가하고 007 `contracts/interval-plan.md`의 "큰 숫자 영역 대신"을 이 배치로 고쳤다. 코드는 바꾸지 않았다.
- T038: Room ↔ OpenAPI 매핑이 `core:data`에 있어서 테스트를 `android/core/data/src/test/kotlin/com/learnrun/core/data/interval/IntervalOutputContractTest.kt`에 두었다.

### 다른 spec 연동

- 004: 인터벌 선택 가능 여부·출처·선택 스테이지 목표 페이스, 완료 인터벌의 기록 유지 1회 인정. 그 전에는 샘플 입력(T004)으로 검증.
- 005: 시작 화면 ViewModel이 `IntervalPlanner.build`(T011)로 plan을 만들어 slot `IntervalPlanSection`(T012)에 넘기고, `PreRunStartRequestFactory`가 `IntervalPlan`과 `INTERVAL` 정책을 담아 006 `RunSessionController.start`를 부른다. 연결은 005가 하고 007은 T035로 확인한다.
- 006: 엔진·음성 큐·러닝 화면 slot·`initialRecord` 시작 저장. 그 전에는 `FakeRunEngine`.
- 008: 실시간 신호는 006 엔진이 구독해 `onExternalSignal`로 넘긴다. 008은 `IntervalSegmentsReader.current`(T021)를 구독한다. 그 전에는 `IntervalSamples` 신호 주입(T004).
- 009: 결과 화면 slot과 `report.passed` 복사(T036).
- 012: XP·연속 기록은 012가 001 `Tracking.completed`로 센다. 007이 따로 넘기지 않는다.
- 013: 최대 심박(심박 구간 기준)과 심박 보충. 그 전에는 샘플 C와 보충 주입(T027).

### Story 안 순서

- 테스트 → domain 규칙 → 정책 → 화면 조각 순서
- 같은 파일(`IntervalPolicy.kt`, `IntervalRunPanel.kt`)을 고치는 task는 병렬로 하지 않는다.

---

## Parallel Example: User Story 2

```text
# 테스트를 먼저 같이 작성
T015 IntervalPolicyRunTest
T016 IntervalPolicyRecoveryTest
T017 SegmentJudgeTest
T018 IntervalSummaryCalculatorTest
T019 IntervalRunPanelTest

# 서로 다른 파일 구현
T022 SegmentJudge.kt
T023 IntervalSummaryCalculator.kt
T025 IntervalRunPanel.kt
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1: 구성 계산·시작 화면 slot·시작 보충값
3. 멈추고 검증: 샘플 A·B·C 구성 테스트(T007~T010). 구성만으로 005 화면 데모가 가능하다.

### 점진 추가

1. US2 실행·판정(P1까지 끝나면 인터벌 한 번이 처음부터 끝까지 동작)
2. US3 결과 섹션(P2)
3. US4 피로 조정(P3, 008 실제 신호는 006 엔진 연동 뒤 확인)
4. Polish: 005·006·009 연동 확인과 slot 연결, 001 1.1.0 계약 반영, 전환 시각 실측, 사용자 테스트

---

## Phase 8: Convergence (S15P31E104-148)

**Purpose**: 2026-10-27 converge 결과. Phase 7(진행 중) 안의 변경이라 C2로 같은 Jira 이슈(S15P31E104-148)에서 한다.

- [x] T044 001 계약의 013 심박 보충 묶음(`HEART_RATE`)이 `intervals`의 `inHeartRateRangeRatio`만 바뀐 변경도 받게 한다. 다른 구간 값이 바뀌면 거절. 서버 `SupplementGroup`·`RunPayloadValidator`, Android `TrackingSupplement.HeartRate.intervals`·`RunRepositoryImpl`·`ConflictMerger`, 001 `data-model.md`·`openapi.yaml` 설명을 같이 고친다. 지금은 종료 뒤 `intervals` 변경이 `TRACKING_FINALIZED`로 막혀 T037을 연결할 수 없다 per FR-021 (missing) (server/src/main/java/com/learnrun/run/SupplementGroup.java, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [x] T045 013 `HeartRateBackfillNotifications`를 여러 소비자가 같이 받게 바꾼다. 지금은 단일 소비자 `Channel`이라 007이 구독하면 008 `HeartRateBackfillListener`와 이벤트를 나눠 갖는다 per FR-021 (partial) (android/core/data/src/main/kotlin/com/learnrun/core/data/fatigue/HeartRateBackfillNotificationsImpl.kt)
- [x] T046 계약(`contracts/interval-plan.md`)은 `IntervalRunPanel`을 006 러닝 화면의 큰 숫자 영역 대신 꽂는다고 하지만 006 `RunScreen`은 큰 숫자 아래에 slot을 그리고 006 계약에는 이 규칙이 없다. 006 담당과 정한 뒤 006 계약·화면이나 007 계약 중 하나를 맞춘다 per FR-009 (contradicts) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)

---

## Phase 9: 인터벌 제거 (S15P31E104-445)

**Purpose**: 2026-11-05 결정. 인터벌 러닝을 앱·워치·서버·스펙에서 모두 없앤다. 이미 저장된 인터벌 러닝은 구간 정보만 지우고 일반 기록 유지 러닝으로 남기며, 이미 받은 완료 수·XP는 그대로 둔다. 처음 달려요 사용자도 다른 사용자처럼 스테이지 목표로 달린다. 남은 T041~T043(실기기·사용자 테스트)은 하지 않는다.

- [ ] T047 스펙 정리: 007을 폐기 문서로 바꾸고, 001·002·004·005·006·008·009·010·012·013·015·017 spec·data-model·contracts의 인터벌 선택·구간·결과·XP 문장과 필드를 지운다 (specs/)
- [ ] T048 앱 도메인·데이터: `RunSlotKind`·`RunPolicy`의 인터벌, `core/domain/interval`, `IntervalSummary`·`intervals`, XP·피로·코칭 규칙의 인터벌 분기, Room 인터벌 컬럼·테이블과 동기화 DTO를 지우고, 저장된 인터벌 러닝은 Room 마이그레이션으로 기록 유지 러닝으로 바꾼다. 공용 규칙 파일(`shared/`)도 맞춘다 (android/core/domain, android/core/data, shared/)
- [ ] T049 앱 화면·엔진·워치: `feature/interval` 모듈을 지우고 시작 전 화면·홈·러닝 화면·결과·기록 상세·워치·시뮬레이터 시나리오·프로토타입·fixtures의 인터벌을 없앤다 (android/)
- [ ] T050 서버: 러닝 API·검증·동기화의 `intervals`·`intervalSummary`, `RunKind.INTERVAL`, XP·피드백 입력의 인터벌을 지우고, Flyway 마이그레이션으로 저장된 인터벌 러닝을 기록 유지로 바꾸며 인터벌 컬럼·테이블을 지운다 (server/)
- [ ] T051 에뮬레이터 확인: 시작 전 화면에 인터벌 선택이 없고, 예전 인터벌 기록이 기록 탭·상세에서 일반 러닝으로 보이는지 확인한다
