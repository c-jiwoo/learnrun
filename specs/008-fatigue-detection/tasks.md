# Tasks: 피로·과강도 감지와 상태 맞춤 코칭

**Input**: `specs/008-fatigue-detection/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, `core/domain`·`core/data`·`core/fixtures`, Room, `RunRepository`, `SampleRunGenerator`, `CoachPhraseRuleChecker`, `shared/coach/coach-rules.json`)

**Tests**: plan·quickstart가 엔진·코칭 정책 단위 테스트, 재생 테스트, 문구 검사(SC-003), 라벨 샘플 정확도 평가(SC-001)를 정했으므로 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶었다. 판정 규칙은 `android/core/domain`의 순수 Kotlin, 생명주기·DI·Room 쓰기는 `android/feature/fatigue`가 맡는다. 화면은 없다(피로 구간 UI는 009).

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task만 `[US1]`~`[US4]`를 붙인다

## 경로 기준

- 도메인: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/`
- 도메인 테스트: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/`
- 기능 모듈: `android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/`
- 기능 테스트: `android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/`
- 저장: `android/core/data/src/main/kotlin/com/learnrun/core/data/fatigue/`
- fixture: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/`
- 규칙 원본: `shared/rules/fatigue-rules.json`, `shared/coach/coach-rules.json`

---

## Phase 1: Setup

**Purpose**: 008 모듈과 패키지, 판정 기준 세트 원본을 만든다. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [ ] T001 `android/feature/fatigue` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `android/feature/fatigue/build.gradle.kts`에 `core:domain`·`core:data`·Hilt·Coroutines 의존성을 001 version catalog로 추가
- [ ] T002 [P] `core/domain`·`core/data`·`core/fixtures`에 `fatigue` 패키지와 테스트 패키지를 만들고 패키지 첫 파일로 빈 골격 추가 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSet.kt`)
- [ ] T003 [P] research 12절 초안 값 전부와 `version: "fatigue-1.0.0"`을 담은 `shared/rules/fatigue-rules.json` 작성
- [ ] T004 `fatigue-rules.json` 스키마 검사(모든 수치 > 0, 비율 범위)와 `FatigueRuleSet` Kotlin 객체 생성 Gradle task를 `android/core/domain/build.gradle.kts`에 추가하고, 검사 실패 시 빌드를 멈추게 설정

---

## Phase 2: Foundational

**Purpose**: 모든 User Story가 기다리는 입력 타입, 1분 창, 초반 기준, 지속 판정, 엔진 골격, 판정 요약 저장, 재생 fixture를 만든다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [ ] T005 [P] `FatigueRuleSet` 로딩·스키마 검사 단위 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSetTest.kt`)
- [ ] T006 [P] 이동 시간 1분 창이 자동·수동 일시정지·`STOPPED_EXCLUDED` 구간을 빼고 시계를 멈추는지 검증하는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/window/MinuteWindowsTest.kt`)
- [ ] T007 [P] 시작 후 3분 제외, 3:00~8:00 창 5개로 평균 케이던스·GAP 페이스·변동 폭 기준을 잡고 8분 전에는 기준 없음을 돌려주는지 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTrackerTest.kt`)
- [ ] T008 [P] 지속 시간 충족·30초 이하 거짓 끼임 허용·30초 이하 참 버림·60초 거짓이면 종료·민감 기준 절반·GAP 없음 2배 규칙 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/PersistenceGateTest.kt`)
- [ ] T009 `FatigueRuleSet` 구현과 JSON 생성 결과 연결 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSet.kt`)
- [ ] T010 [P] `LiveRunFrame`, `FatigueContext`, `IntervalBoundary`, `SignalUpdate`, `FatigueEvaluation`(data-model 3절) 타입 정의 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueInputs.kt`)
- [ ] T011 [P] 이동 시간 1분 창 구현. GAP 1분 페이스(창 GAP 거리 ÷ 이동 시간), 같은 출처 케이던스 평균, 최근 10분 창만 유지 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/window/MinuteWindows.kt`)
- [ ] T012 [P] 초반 기준 추적기 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTracker.kt`)
- [ ] T013 [P] 조건별 지속 판정 게이트 구현. `startedAt`은 참이 시작된 시각, `endedAt`은 거짓이 시작된 시각 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/PersistenceGate.kt`)
- [ ] T014 `FatigueEngine` 골격 구현. `step(frame) → SignalUpdate`, `replay(run: RunRecord, context)`가 저장 기록을 5초 프레임으로 바꿔 같은 경로로 넣고, 신호 id는 재생 때 `runId + kind + startedAt` UUIDv5로 만든다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [ ] T015 [P] `run_fatigue_evaluations` Room entity·DAO와 `FatigueEvaluationRepository` 구현, 001 Room DB에 entity 등록과 migration 추가 (`android/core/data/src/main/kotlin/com/learnrun/core/data/fatigue/`)
- [ ] T016 [P] 008 재생 시나리오 골격 작성. seed `8008`, clock `2026-10-20T06:00:00Z`, `Asia/Seoul` 고정, 001 `SampleRunGenerator` 시나리오를 조합하는 builder (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)

**Checkpoint**: 엔진에 빈 detector로 기록을 재생하면 신호 0개가 결정적으로 나온다.

---

## Phase 3: User Story 1 - 휴대폰만으로 피로 신호를 잡는다 (Priority: P1) 🎯 MVP

**Goal**: 휴대폰 측정값(GAP 페이스·케이던스·일시정지·체크인)만으로 피로 신호를 판정해 `RunRecord.fatigueSignals`에 남긴다.

**Independent Test**: `FatigueScenarios`의 US1 기록을 `FatigueEngine.replay`에 넣어 신호의 시각·원인·`sensitive`가 quickstart 표와 같으면 통과. 006 없이 검증한다.

### Tests for User Story 1

- [ ] T017 [P] [US1] US1 fixture 추가: `CADENCE_DROP_15MIN`, `PACE_UNSTABLE`, `AUTO_PAUSE_30S`, `EARLY_SPIKE`, `GPS_SPIKE_10S`, `SENSITIVE_CHECKIN`, `NO_ELEVATION`, `SHORT_9MIN`, 001 `NO_CADENCE` 저하 구간 변형 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)
- [ ] T018 [P] [US1] 케이던스 ≤ 기준 × 0.95 그리고 GAP 페이스 ≥ 기준 × 1.10 조건과 케이던스 없음(60초 무샘플·권한 거절) 시 `PACE_SLOWDOWN` 단독 판정 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/CadenceDropDetectorTest.kt`)
- [ ] T019 [P] [US1] 최근 3분 변동 폭 ≥ 기준 × 2 조건과 기준 변동 폭 5초/km 바닥 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/PaceInstabilityDetectorTest.kt`)
- [ ] T020 [US1] quickstart US1 표 전체를 재생해 신호 개수·`startedAt`·causes·`sensitive`·`evaluated`를 확인하고, 같은 seed 두 번 재생 결과(id·시각·evidence)가 같은지 보는 재생 테스트 작성. SC-007(시작 후 3분·일시정지 안 신호 0건) 단언 포함 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueReplayUs1Test.kt`)
- [ ] T021 [P] [US1] 001 `INTERVAL` 기록에서 `FAST`끼리·`RECOVERY`끼리만 비교하고 전환 앞뒤 15초·`WARMUP`·`COOLDOWN`을 빼 신호 0개인지 보는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/IntervalComparisonTest.kt`)

### Implementation for User Story 1

- [ ] T022 [P] [US1] 케이던스 하락·페이스 저하 detector 구현. 원인 `CADENCE_DROP`·`PACE_SLOWDOWN`, evidence 키 `baselineCadenceSpm`·`cadenceAtDetectSpm`·`cadenceRatio`·`baselineGapPaceSecPerKm`·`gapPaceAtDetectSecPerKm`·`paceRatio`·`gapAvailable` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/CadenceDropDetector.kt`)
- [ ] T023 [P] [US1] 페이스 흔들림 detector 구현. 원인 `PACE_UNSTABLE`, evidence `baselinePaceRangeSecPerKm`·`recentPaceRangeSecPerKm`·`rangeRatio` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/PaceInstabilityDetector.kt`)
- [ ] T024 [US1] `FatigueEngine`에 두 detector 연결. 같은 시점 원인 병합·정렬, 출발 때 고정한 민감 기준(체크인 통증·피로도 4~5, 직전 체감 4~5, 직전 스테이지 미통과) 적용, GAP 없는 창에서 원 페이스·지속 2배 적용 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [ ] T025 [US1] `FatigueEngine`에 인터벌 구간 경계 처리 추가. 종류별 초반 기준(같은 종류 구간 첫 2분), 전환 앞뒤 15초 제외 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [ ] T026 [US1] 종료 처리 기본 구현. 열린 신호 닫기, `laterCadenceSpm`·`laterGapPaceSecPerKm` 확정, 이동 10분 미만 `TOO_SHORT`·유효 페이스 창 없음 `NO_PACE_DATA`로 `evaluated=false`, `sensitiveReasons`·`cadenceAvailable`·`gapAvailable` 채우기 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalizer.kt`)
- [ ] T027 [US1] 판정 결과를 `RunRepository.appendTracking` 패치로 `fatigueSignals`에 쓰고 `FatigueEvaluation`을 `run_fatigue_evaluations`에 저장하는 writer 구현 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueResultWriter.kt`)

**Checkpoint**: 샘플 기록만으로 US1 Acceptance 1~7과 Edge Cases(GAP 없음·인터벌·짧은 기록)가 재생 테스트로 통과한다.

---

## Phase 4: User Story 2 - 상태에 맞춰 코치가 짧게 말한다 (Priority: P1)

**Goal**: 신호에 맞춰 006에 안내·메트로놈 요청을 보내고 실제 발화를 `voiceLogs`에 남긴다.

**Independent Test**: 신호 이벤트 목록을 `CoachingPolicy`·`FatigueSession`에 넣고 `FakeCoachOutputPort`로 문구·시각·메트로놈 요청·`VoiceLog`가 quickstart US2 표대로 나오면 통과.

### Tests for User Story 2

- [ ] T028 [P] [US2] 코칭 정책 테스트 작성: 원인별 문구 선택(`fatigue.cadence`+메트로놈, `PACE_UNSTABLE`만이면 `fatigue.unstable`), 90초 간격(실제 발화 시각 기준), 같은 종류 3회 상한, 우선순위 멈춤 > 과강도 > 피로 > 걷기 권유와 한 tick 하나만, `experience=NEW` 첫 안내 뒤 2분이면 `fatigue.walk`, 멈춤 1회 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/coaching/CoachingPolicyTest.kt`)
- [ ] T029 [P] [US2] 006 대체용 `FakeCoachOutputPort`(요청 즉시 `onSpoken`, 선택적 `onDropped`)와 `FakeTrackingSessionPort` 작성 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FakeCoachOutputPort.kt`)
- [ ] T030 [US2] Turbine으로 `FatigueSession` 테스트 작성: 신호 → `CoachingRequest`(`deadlineAt` = 신호 시각 + 10초) → `onSpoken`에서만 `VoiceLog` 생성, `onDropped`면 다음 tick 재평가, 신호 `spoken` 갱신 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueSessionTest.kt`)

### Implementation for User Story 2

- [ ] T031 [P] [US2] `shared/coach/coach-rules.json`에 `fatigue.cadence`·`fatigue.unstable`·`fatigue.overload`·`fatigue.walk`·`fatigue.stop` 문구 추가하고 coach-rules 버전 올리기 (`shared/coach/coach-rules.json`)
- [ ] T032 [P] [US2] 계약 타입 정의: `CoachingRequest`, `CoachingPriority`, `TrackingSessionPort`, `CoachOutputPort`(`onSpoken`·`onDropped`) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/coaching/CoachingContracts.kt`)
- [ ] T033 [US2] 코칭 정책 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/coaching/CoachingPolicy.kt`)
- [ ] T034 [US2] 5초 tick 실시간 세션 구현: `start(runId, context)`·`onFrame`·`onIntervalBoundary`·`finish()`, `requests: Flow<CoachingRequest>`, `VoiceLog` 작성과 `appendTracking` 반영, "워치만"이면 세션을 만들지 않음 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSession.kt`)
- [ ] T035 [P] [US2] 007·009용 신호 feed 구현: `observe(runId): StateFlow<SignalSnapshot>`, `latestEvent`(Opened/Closed), `hasFatigueOrOverload`, 달리기 종료 때 닫기 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSignalFeed.kt`)
- [ ] T036 [US2] Hilt 모듈로 `FatigueSession`·`FatigueSignalFeed`·`FatigueRuleSet`·`FatigueEvaluationRepository` 바인딩 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/di/FatigueModule.kt`)

**Checkpoint**: US1 신호로 안내 요청·로그가 규칙대로 나온다. 실제 음성 출력은 fake port로 확인한다.

---

## Phase 5: User Story 3 - 워치 심박으로 과강도와 드리프트를 본다 (Priority: P2)

**Goal**: 013이 넘긴 심박으로 과강도·심박 드리프트·디커플링·과강도 누적 시간을 판정하고 안내한다.

**Independent Test**: 심박이 있는 샘플을 재생해 `OVERLOAD`·`DRIFT` 신호, `decouplingPct`, `overloadTotalMs`, `hrLimitBpm`이 quickstart US3 표대로 나오고, 심박 없는 샘플에서는 이 항목이 비어 있으면 통과.

### Tests for User Story 3

- [ ] T037 [P] [US3] US3 fixture 추가: 001 `HIGH_HEART_RATE`(birthYear 1986) 변형, `HR_DRIFT`, `HR_GAP_40S`, `NO_BIRTH_YEAR`, `HR_BACKFILL`, 001 `WATCH_ONLY` (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)
- [ ] T038 [P] [US3] 과강도 detector 테스트 작성: 상한 `round((220 − 나이) × 0.9)`·생년 없으면 171, `trusted`·`WATCH_LIVE` 샘플만, 1분 3개 미만 창 제외, 30초 끊김 시 휴대폰 규칙만, 상한 초과 5분·불규칙 조건에서 멈춤 트리거 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/OverloadDetectorTest.kt`)
- [ ] T039 [P] [US3] 종료 계산 테스트 작성: 앞·뒤 절반 심박 ÷ GAP 속도 비율로 디커플링, 페이스 차 ≤ 5%·심박 +5% 이상이면 `DRIFT`, 과강도 누적 시간, 나중에 채운 `WATCH_RETRY`·`HEALTH_CONNECT` 샘플은 이 계산에만 쓰고 달리는 중 신호는 그대로 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalizerHeartRateTest.kt`)
- [ ] T040 [P] [US3] "워치만" 기록 수신 뒤 재생 판정 테스트 작성: 같은 규칙으로 신호 생성, `voiceLogs` 빈 목록, `liveEvaluated=false` (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/WatchOnlyFatigueEvaluatorTest.kt`)

### Implementation for User Story 3

- [ ] T041 [US3] 과강도 detector 구현. 원인 `HR_OVER_LIMIT`, evidence `hrLimitBpm`·`hrAtDetectBpm`·`overloadMs` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/OverloadDetector.kt`)
- [ ] T042 [US3] `FatigueEngine`에 과강도 detector 연결, 이동 1000m 전 `OVERLOAD`이면 `firstKmOverload` 상태를 내고 같은 신호로 `fatigue.overload`를 내지 않게 처리 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [ ] T043 [US3] `FatigueSession`에 `firstKmOverload: StateFlow<Boolean>` 노출과 과강도·멈춤 안내 요청 연결 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSession.kt`)
- [ ] T044 [US3] 종료 계산에 디커플링·드리프트(`DRIFT` 신호, evidence `firstHalfHrPerSpeed`·`secondHalfHrPerSpeed`·`decouplingPct`·`paceDiffPct`·`hrRisePct`)·과강도 누적·`hrLimitBpm`·`hrLimitSource` 추가, 심박 backfill 때 심박 항목만 다시 계산하는 `recomputeHeartRate` 추가 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalizer.kt`)
- [ ] T045 [US3] "워치만" 기록 수신 뒤 재생 판정과 013 심박 backfill 수신 시 `recomputeHeartRate` 호출 구현 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/WatchOnlyFatigueEvaluator.kt`)

**Checkpoint**: 심박이 있는 기록과 없는 기록 모두 재생 테스트가 통과하고 US1·US2 테스트도 그대로 통과한다.

---

## Phase 6: User Story 4 - 결과에서 피로 구간을 본다 (Priority: P2)

**Goal**: 009 피로 구간 섹션과 "다음에 고칠 점"에 넘길 `FatigueSectionModel`을 저장된 값으로 만든다.

**Independent Test**: `FatigueSectionMapperTest`에 quickstart US4 기록을 넣어 `state`, 문구, `numbers`, `heartRate` 유무가 기대대로 나오면 통과. 009 화면 없이 검증한다.

### Tests for User Story 4

- [ ] T046 [P] [US4] 섹션 매퍼 테스트 작성: `CADENCE_DROP_15MIN` → "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)"와 `improvementHint.text`, 과강도 3분 → `overloadTotalMs=180000`, 신호 없음 → `NO_SIGNAL`, `SHORT_9MIN` → `NOT_EVALUATED`, 심박 없는 모든 fixture → `heartRate=null` (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionMapperTest.kt`)
- [ ] T047 [P] [US4] SC-004 재계산 테스트 작성: 저장된 케이던스·GAP 시계열로 `baseline*`·`later*`를 다시 계산해 `numbers`와 표시 단위 ±1 안에서 일치하는지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionNumbersTest.kt`)

### Implementation for User Story 4

- [ ] T048 [P] [US4] `FatigueSectionModel`, `FirstSignalLine`, `HeartRateLine`, `ImprovementHint` 타입과 상태 `NOT_EVALUATED`·`NO_SIGNAL`·`HAS_SIGNAL`·`PENDING` 정의 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionModel.kt`)
- [ ] T049 [P] [US4] 섹션 문구 템플릿(원인별 4종, "심박이 올라갔어요"·"심박이 안정적이었어요", 미판정·신호 없음 문구)을 코치 규칙 원본에 추가 (`shared/coach/coach-rules.json`)
- [ ] T050 [US4] `FatigueSectionMapper.map(run, evaluation)` 구현. 저장 값만 읽고 다시 판정하지 않음, 첫 `FATIGUE` 없으면 첫 `OVERLOAD`, 숫자 반올림 정수, `text`와 `numbers`를 같은 evidence에서 생성 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionMapper.kt`)

**Checkpoint**: 009가 `FATIGUE` 자리에 그릴 모델과 고칠 점 입력이 샘플로 검증된다.

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 문구 검사, 정확도 평가, 006·007·009·013 실제 연동, 001 계약 개정 반영.

- [ ] T051 [P] `fatigue.*` phraseKey와 섹션 템플릿 전체를 001 `CoachPhraseRuleChecker`로 검사해 금지 표현·질환명·원인 단정 0건을 확인하는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatiguePhraseRuleTest.kt`)
- [ ] T052 [P] 팀 라벨 기록 40개(피로 있음 20·없음 20) 평가 테스트 작성. 재현율 ≥ 80%, 거짓 신호율 ≤ 10%, 기록별 결과 표 출력 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueLabeledEvaluationTest.kt`, 데이터 `android/core/fixtures/src/test/resources/fatigue/labeled/`)
- [ ] T053 [P] 2시간 기록 재생에서 5초 tick 평균 처리 시간이 1ms 수준이고 최근 10분 창만 유지하는지 보는 성능 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueEnginePerformanceTest.kt`)
- [ ] T054 006 foreground service의 실제 `TrackingSessionPort`·`CoachOutputPort` 구현과 `FatigueSession` 연결, 006 큐 우선순위(007 전환 다음, 006 페이스 안내 앞) 확인 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/di/FatigueModule.kt`)
- [ ] T055 007 인터벌 조정과 009 `RecommendationPolicy`가 `FatigueSignalFeed`·저장된 `fatigueSignals`를 읽도록 연결하는 통합 테스트 작성 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueSignalFeedIntegrationTest.kt`)
- [ ] T056 001 계약 1.1.0의 `tracking.fatigueEvaluation` 필드 필요: 개정 뒤 `FatigueEvaluation`을 run sync payload에 실어 동기화하도록 writer 수정 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueResultWriter.kt`)
- [ ] T057 001 계약 1.1.0의 `Pause.kind = STOP_DETECTED` 필드 필요: 개정 뒤 멈춤(판정 제외) 구간을 `AUTO` 대신 새 값으로 읽도록 `MinuteWindows` 입력 매핑 수정 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/window/MinuteWindows.kt`)
- [ ] T058 quickstart 명령(`:core:domain:test`, `:feature:fatigue:testDebugUnitTest`, `:core:fixtures:test`)을 모두 돌려 표의 기대 결과와 일치하는지 확인 (`specs/008-fatigue-detection/quickstart.md`)

---

## Dependencies & Execution Order

### Phase 의존성

- **선행 spec**: 001 Setup·Foundational(모노레포, Room, `RunRepository`, `SampleRunGenerator`, `CoachPhraseRuleChecker`, `coach-rules.json`)이 끝나야 Phase 1을 시작한다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다.
- **US1(3)**: Foundational만 필요. MVP.
- **US2(4)**: 신호 이벤트 입력은 US1 detector 결과를 쓰지만, 정책 테스트(T028)는 신호 목록을 직접 넣어 US1과 병렬로 시작할 수 있다. `FatigueSession`(T034)은 T024 이후.
- **US3(5)**: Foundational 이후 시작 가능. T042·T043은 각각 T024·T034 이후.
- **US4(6)**: 저장된 신호·`FatigueEvaluation`만 읽으므로 Foundational 이후 시작 가능. 문구 숫자 검증(T046)은 T026의 `later*` 확정이 필요하다.
- **Polish(7)**: 대상 User Story가 끝난 뒤. T054는 006, T055는 007·009, T045의 실제 수신은 013 구현이 있어야 한다.

### 다른 spec·계약 의존

- 006: `TrackingSessionPort`·`CoachOutputPort`(live-coaching 계약)의 실제 구현, 멈춤(판정 제외) 구간 기록, `firstKmOverload` 소비. 그 전에는 fake port로 검증한다.
- 007: `IntervalBoundary` 전달, feed 소비. 그 전에는 001 `INTERVAL` 샘플로 검증한다.
- 009: `FatigueSectionMapper`와 `FatigueFinalizer.finish`를 종료 처리에서 호출한다. GAP 1분 창은 009 `MinutePaceSeries`와 같은 계산을 써야 한다.
- 013: 실시간 심박(`WATCH_LIVE`), "워치만" 기록 전달, backfill 알림.
- 001 계약 1.1.0 요청(모아 둔 것):
  - `tracking.fatigueEvaluation` 선택 필드 — T056
  - `Pause.kind`에 `STOP_DETECTED` 추가 — T057
  - 개정 전에는 `run_fatigue_evaluations`에만 저장하고 다른 기기는 재생으로 다시 만든다.

### Story 안 순서

- 테스트 → 타입·모델 → detector·정책 → 엔진 연결 → feature 모듈 연결
- 같은 파일(`FatigueEngine.kt`, `FatigueSession.kt`, `FatigueFinalizer.kt`, `FatigueScenarios.kt`)을 고치는 task는 순서대로 한다.

---

## Parallel Example: Foundational

```text
동시에 시작:
T005 FatigueRuleSetTest.kt
T006 MinuteWindowsTest.kt
T007 BaselineTrackerTest.kt
T008 PersistenceGateTest.kt

테스트 작성 뒤 동시에 구현:
T010 FatigueInputs.kt
T011 window/MinuteWindows.kt
T012 baseline/BaselineTracker.kt
T013 detect/PersistenceGate.kt
T015 core/data/fatigue Room
T016 fixtures FatigueScenarios.kt
```

## Parallel Example: User Story 1

```text
T018 CadenceDropDetectorTest.kt, T019 PaceInstabilityDetectorTest.kt, T021 IntervalComparisonTest.kt 동시 작성
→ T022 CadenceDropDetector.kt, T023 PaceInstabilityDetector.kt 동시 구현
→ T024·T025 FatigueEngine 연결(순서대로)
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup, Phase 2 Foundational
2. Phase 3 US1: 휴대폰 피로 신호 판정과 저장
3. **멈추고 검증**: quickstart US1 표 재생 테스트, SC-007 0건
4. 이 상태로 009 피로 구간 섹션이 읽을 `fatigueSignals`가 생긴다

### 점진 추가

1. US2 코칭 → fake port로 안내·로그 검증(US1과 함께 P1 범위 완성)
2. US3 심박 → 워치 사용자 판정 정확도 보강
3. US4 섹션 모델 → 009 결과 화면에 연결
4. Polish → 문구 검사·정확도 평가·실제 006/007/009/013 연동·001 1.1.0 반영
