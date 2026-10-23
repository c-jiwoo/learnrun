Epic: S15P31E104-190

# Tasks: 피로·과강도 감지와 상태 맞춤 코칭

**Input**: `specs/008-fatigue-detection/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, `core/domain`·`core/data`·`core/fixtures`, Room, `RunRepository`, `SampleRunGenerator`, `CoachPhraseRuleChecker`, `shared/coach/coach-rules.json`, 001 계약 1.1.0 `Tracking.segments`·`Tracking.fatigueEvaluation`). 006 `core/domain/tracking` 인터페이스(`RunSessionReader`, `VoiceGuidance`, `MetronomeRequests`, `GapCalculator`, `LiveGap`), 007 `IntervalSegmentsReader`, 009 Foundational의 `MinutePaceSeries`

**Tests**: plan·quickstart가 프레임 조립·엔진·코칭 정책 단위 테스트, 재생 테스트, 실제 재생 시각 기준 SC-002 측정, 문구 검사(SC-003), 라벨 샘플 정확도 평가(SC-001)를 정했으므로 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶었다. 판정 규칙은 `android/core/domain`의 순수 Kotlin, 생명주기·DI·저장 호출은 `android/feature/fatigue`가 맡는다. 화면은 없다(피로 구간 UI는 009).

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
- 규칙 원본: `shared/rules/fatigue-rules.json`, `shared/coach/coach-rules.json`(규칙만. 문구는 넣지 않는다)
- 코치 문구: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatiguePhrases.kt`(`PhraseSource`, 001 `CoachPhraseSources.ALL`에 등록)

---

## Phase 1: Setup (S15P31E104-191)

**Purpose**: 008 모듈과 패키지, 판정 기준 세트 원본을 만든다. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [X] T001 `android/feature/fatigue` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `android/feature/fatigue/build.gradle.kts`에 `core:domain`·Hilt·Coroutines 의존성을 001 version catalog로 추가. feature 모듈은 `core:data`를 참조할 수 없으므로(루트 `build.gradle.kts` 검사) 저장은 `core:domain` port로 받는다
- [X] T002 [P] `core/domain`에 `fatigue` 패키지를 만들고 패키지 첫 파일로 빈 골격 추가 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSet.kt`). `core/data`·`core/fixtures`와 테스트 쪽 `fatigue` 패키지는 첫 파일을 만드는 P2 task(T005·T011·T021·T023)에서 생긴다
- [X] T003 [P] research 12절 초안 값 전부와 `version: "fatigue-1.0.0"`을 담은 `shared/rules/fatigue-rules.json` 작성
- [X] T004 `fatigue-rules.json` 스키마 검사(모든 수치 > 0, 비율 범위)와 `FatigueRuleSet` Kotlin 객체 생성 Gradle task를 `android/core/domain/build.gradle.kts`에 추가하고, 검사 실패 시 빌드를 멈추게 설정

---

## Phase 2: Foundational (S15P31E104-192)

**Purpose**: 모든 User Story가 기다리는 입력 타입·공개 계약, 006 1Hz 샘플 → 5초 프레임 어댑터, 저장 기록 프레임 변환, 1분 창 지표, 초반 기준, 지속 판정, 엔진 골격, `FatigueContext` 로더, 판정 요약 저장소, 재생 fixture를 만든다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [X] T005 [P] `FatigueRuleSet` 로딩·스키마 검사 단위 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSetTest.kt`)
- [X] T006 [P] `LiveFrameAssembler` 테스트 작성: 006 1Hz `RunSample` 5개를 5초 `LiveRunFrame` 하나로 묶고, `excluded` 샘플은 거리에서 빼고, 샘플 `excludedReason`(일시정지·`STOPPED_EXCLUDED`·`SIGNAL_LOST`)을 프레임 `state`로 옮기고, `liveGap.gapPaceSecPerKm`을 초당 GAP 거리로 바꿔 더한 값을 `gapDistanceMeters`로(null 샘플이 있으면 null), `SamplesDropped`가 낀 프레임은 `dropped=true` (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/input/LiveFrameAssemblerTest.kt`)
- [X] T007 [P] `RecordFrameSource` 테스트 작성: 저장 기록을 5초 프레임으로 바꿀 때 001 `pauses`와 `Tracking.segments`의 `STOPPED_EXCLUDED`·`SIGNAL_LOST`·`APP_GAP`으로 `state`를 만들고, GAP 거리는 기기 고도로 006 `GapCalculator`를 불러 만들며, 같은 1Hz 데이터를 `LiveFrameAssembler`에 넣은 결과와 같은지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/input/RecordFrameSourceTest.kt`)
- [X] T008 [P] `MinuteMetricWindows` 테스트 작성: 009 `MinutePaceSeries` 창 경계에 같은 출처 케이던스 평균·심박 평균을 붙이고, `STOPPED_EXCLUDED`·일시정지 창은 빠지고 `SIGNAL_LOST`에서 창이 끊기며, `dropped` 프레임이 든 창은 판정에서 빠지고, 최근 10분 창만 유지 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/window/MinuteMetricWindowsTest.kt`)
- [X] T009 [P] 시작 후 3분 제외, 3:00~8:00 창 5개로 평균 케이던스·GAP 페이스·변동 폭 기준을 잡고 8분 전에는 기준 없음을 돌려주는지 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTrackerTest.kt`)
- [X] T010 [P] 지속 시간 충족·30초 이하 거짓 끼임 허용·30초 이하 참 버림·60초 거짓이면 종료(`endedAt` = 거짓 시작 시각)·민감 기준 절반·GAP 없음 2배 규칙 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/PersistenceGateTest.kt`)
- [X] T011 [P] `FatigueContextLoader` 테스트 작성: 이번 체크인 통증·피로도, 직전 종료 기록 체감 강도(비어 있으면 민감 조건에서 뺌), 직전 스테이지 달리기(`MAINTENANCE`·`CHALLENGE`) `passed`, `experience`, `birthYear`를 출발 때 한 번 읽어 `FatigueContext`로 고정 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueContextLoaderTest.kt`)
- [X] T012 `FatigueRuleSet` 구현과 JSON 생성 결과 연결 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueRuleSet.kt`)
- [X] T013 [P] `LiveRunFrame`, `FatigueContext`, `SignalUpdate`, `MinuteMetric` 타입 정의. `FatigueEvaluation`(data-model 3절)은 001 `model.run.FatigueEvaluation`을 그대로 쓴다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueInputs.kt`)
- [X] T014 [P] 공개 계약 정의: `FatigueSignalSource`(`events: SharedFlow<FatigueSignal>`, `observe(runId): StateFlow<SignalSnapshot>`), `FatigueFinalizer` port(`suspend fun finish(runId): DomainResult<FatigueEvaluation>`), `CoachingDecision`·`CoachingPriority` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueContracts.kt`)
- [X] T015 [P] `LiveFrameAssembler` 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/input/LiveFrameAssembler.kt`)
- [X] T016 [P] `RecordFrameSource` 구현. 재생 입력의 구간은 `Tracking.segments`에서만 읽고 `Pause.kind`에 기대지 않는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/input/RecordFrameSource.kt`)
- [X] T017 [P] `MinuteMetricWindows` 구현. 1분 창 페이스는 009 `MinutePaceSeries`를 호출하고 008은 따로 계산하지 않는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/window/MinuteMetricWindows.kt`)
- [X] T018 [P] 초반 기준 추적기 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTracker.kt`)
- [X] T019 [P] 조건별 지속 판정 게이트 구현. `startedAt`은 참이 시작된 시각, `endedAt`은 거짓이 시작된 시각 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/PersistenceGate.kt`)
- [X] T020 `FatigueEngine` 골격 구현. `step(frame) → SignalUpdate`, `replay(run: RunRecord, context)`가 `RecordFrameSource` 프레임을 같은 경로로 넣고, 신호 id는 재생 때 `runId + kind + startedAt` UUIDv5로 만든다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [X] T021 [P] `FatigueEvaluationRepository` 구현: 001 1.1.0 `Tracking.fatigueEvaluation`을 `RunRepository`로 읽고, 종료 뒤 확정값은 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Fatigue(fatigueSignals, fatigueEvaluation))`으로 쓴다. 008 전용 Room 표는 만들지 않는다. feature 모듈이 쓰도록 port는 `core/domain/fatigue/FatigueEvaluationRepository.kt`, 구현은 `FatigueEvaluationRepositoryImpl`로 두고 `DataModule`에 바인딩한다 (`android/core/data/src/main/kotlin/com/learnrun/core/data/fatigue/FatigueEvaluationRepositoryImpl.kt`)
- [X] T022 `FatigueContextLoader.load(runId)` 구현 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueContextLoader.kt`)
- [X] T023 [P] 008 재생 시나리오 골격 작성. seed `8008`, clock `2026-10-20T06:00:00Z`, `Asia/Seoul` 고정, 001 `SampleRunGenerator` 시나리오를 조합하는 builder (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)
- [X] T066 [P] 초반 기준 창이 신호 끊김 등으로 `baselineMinWindows`(3개)보다 적으면 8분 뒤 창을 더해 3개가 찼을 때 기준을 잡고, 그 전에는 기준 없음을 돌려주는지 테스트 추가 (T009 변경) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTrackerTest.kt`)
- [X] T067 `shared/rules/fatigue-rules.json`에 `baselineMinWindows: 3`을 더하고 version을 `fatigue-1.1.0`으로 올려 생성 task·`FatigueRuleSet`에 반영한 뒤, `BaselineTracker`가 최소 창 수를 채울 때까지 뒤 창을 더해 기준을 잡도록 수정 (T018 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/baseline/BaselineTracker.kt`)

**Checkpoint**: 엔진에 빈 detector로 기록을 재생하면 신호 0개가 결정적으로 나오고, 같은 1Hz 데이터에서 실시간 프레임과 재생 프레임이 같다.

---

## Phase 3: User Story 1 - 휴대폰만으로 피로 신호를 잡는다 (Priority: P1) 🎯 MVP (S15P31E104-193)

**Goal**: 휴대폰 측정값(GAP 페이스·케이던스·일시정지·멈춤·체크인)만으로 피로 신호를 판정하고, 종료 처리에서 `RunRecord.fatigueSignals`와 `fatigueEvaluation`을 확정한다.

**Independent Test**: `FatigueScenarios`의 US1 기록을 `FatigueEngine.replay`에 넣어 신호의 시각·원인·`sensitive`가 quickstart 표와 같으면 통과. 006 없이 검증한다.

### Tests for User Story 1

- [X] T024 [P] [US1] US1 fixture 추가: `CADENCE_DROP_15MIN`, `PACE_UNSTABLE`, `AUTO_PAUSE_30S`, `STOPPED_40S`(`Tracking.segments`의 `STOPPED_EXCLUDED`), `EARLY_SPIKE`, `GPS_SPIKE_10S`, `SENSITIVE_CHECKIN`, `NO_ELEVATION`, `SHORT_9MIN`, 001 `NO_CADENCE` 저하 구간 변형 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)
- [X] T025 [P] [US1] 케이던스 ≤ 기준 × 0.95 그리고 GAP 페이스 ≥ 기준 × 1.10 조건과 케이던스 없음(60초 무샘플·권한 거절) 시 `PACE_SLOWDOWN` 단독 판정 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/CadenceDropDetectorTest.kt`)
- [X] T026 [P] [US1] 최근 3분 변동 폭 ≥ 기준 × 2 조건과 기준 변동 폭 5초/km 바닥, 한 방향으로만 바뀐 3분은 흔들림이 아님 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/PaceInstabilityDetectorTest.kt`)
- [X] T027 [US1] quickstart US1 표 전체를 재생해 신호 개수·`startedAt`·causes·`sensitive`·`evaluated`를 확인하고, 같은 seed 두 번 재생 결과(id·시각·evidence)가 같은지 보는 재생 테스트 작성. SC-007(시작 후 3분·일시정지·`STOPPED_EXCLUDED` 안 신호 0건) 단언 포함 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueReplayUs1Test.kt`)
- [X] T028 [P] [US1] 인터벌 비교 테스트 작성: 001 `INTERVAL` 기록 재생(`intervals`)과 007 `IntervalSegmentsReader.current` 값을 순서대로 넣은 실시간 입력이 같은 결과를 내고, `FAST`끼리·`RECOVERY`끼리만 비교하며 전환 앞뒤 15초·`WARMUP`·`COOLDOWN`을 빼 신호 0개인지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/IntervalComparisonTest.kt`)
- [X] T029 [P] [US1] `FatigueFinalizer` 테스트 작성: 같은 runId로 두 번 불러도 한 번만 쓰고 두 번째는 저장값을 돌려줌, 열린 신호를 `run.endedAt`으로 닫음, `later*` 확정, `TOO_SHORT`·`NO_PACE_DATA` 미판정, `fatigueEvaluation`을 001 1.1.0 필드에 씀, `mode=WATCH`가 아니면 저장된 신호를 다시 판정하지 않음 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueFinalizerTest.kt`)
- [X] T068 [P] [US1] 30초 이하 급변 걸러내기 테스트 작성: 10초 GPS 튐은 1분 창 페이스에서 지워지고, 30초 넘게 이어진 변화와 계단식 저하는 그대로 남는지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/window/PaceSpikeFilterTest.kt`)

### Implementation for User Story 1

- [X] T030 [P] [US1] 케이던스 하락·페이스 저하 detector 구현. 원인 `CADENCE_DROP`·`PACE_SLOWDOWN`, evidence 키 `baselineCadenceSpm`·`cadenceAtDetectSpm`·`cadenceRatio`·`baselineGapPaceSecPerKm`·`gapPaceAtDetectSecPerKm`·`paceRatio`·`gapAvailable` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/CadenceDropDetector.kt`)
- [X] T031 [P] [US1] 페이스 흔들림 detector 구현. 창 사이 두 변화가 바닥값보다 크고 방향이 반대일 때만 흔들림. 원인 `PACE_UNSTABLE`, evidence `baselinePaceRangeSecPerKm`·`recentPaceRangeSecPerKm`·`rangeRatio` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/PaceInstabilityDetector.kt`)
- [X] T032 [US1] `FatigueEngine`에 두 detector 연결. 판정은 1분 창이 끝날 때 창 단위로 하고 창 시작 시각을 신호 시각으로 쓴다. 같은 종류 신호가 열려 있으면 원인을 그 신호에 병합·정렬, 출발 때 고정한 민감 기준(체크인 통증·피로도 4~5, 직전 체감 4~5, 직전 스테이지 미통과) 적용, GAP 없는 창에서 원 페이스·지속 2배 적용 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [X] T033 [US1] `FatigueEngine`에 인터벌 구간 입력 추가. 실시간은 007 `ActiveSegment`, 재생은 001 `intervals`. 종류별 초반 기준(같은 종류 구간 첫 2분), 전환 앞뒤 15초 제외 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [X] T034 [US1] 종료 계산 순수 함수 구현. 열린 신호 닫기, `laterCadenceSpm`·`laterGapPaceSecPerKm` 확정, 이동 10분 미만 `TOO_SHORT`·유효 페이스 창 없음 `NO_PACE_DATA`로 `evaluated=false`, `sensitiveReasons`·`cadenceAvailable`·`gapAvailable` 채우기 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalCalculator.kt`)
- [X] T035 [US1] `FatigueFinalizer` 구현: 009 `FinalizeRunResultUseCase`가 부르는 `finish(runId)`. 저장된 신호를 읽어 `FatigueFinalCalculator`로 확정하고 `fatigueSignals`·`fatigueEvaluation`을 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Fatigue(fatigueSignals, fatigueEvaluation))` 한 번으로 쓴다(`FatigueEvaluationRepository` 경유, 001은 이 묶음을 종료 뒤 한 번만 받는다). 이미 저장됐으면 그 값을 돌려준다 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueFinalizerImpl.kt`)
- [X] T069 [US1] 30초 이하 급변 걸러내기 구현: 1분 창을 만들기 전 5초 프레임 페이스를 앞뒤 30초 중앙값으로 바꾼다(FR-007, research 4절) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/window/PaceSpikeFilter.kt`)
- [X] T070 [P] [US1] 같은 종류 인터벌 구간이 반복될 때 사이 구간을 건너뛰어 지속 시간을 이어 붙이지 않고, 열린 신호는 그 구간 마지막 판정 창 끝에 닫히는지 테스트 추가 (T028 변경) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/IntervalComparisonTest.kt`) (S15P31E104-229)
- [X] T071 [US1] 인터벌 레인의 지속 판정·최근 창을 구간 하나 안에서만 보고, 다음 구간 창이 오면 앞 구간 신호를 닫도록 수정. 초반 기준은 같은 종류 구간을 이어 잡는다 (T033 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`) (S15P31E104-229)

**Checkpoint**: 샘플 기록만으로 US1 Acceptance 1~7과 Edge Cases(GAP 없음·멈춤·인터벌·짧은 기록)가 재생 테스트로 통과하고, 종료 처리 한 번으로 신호와 판정 요약이 저장된다.

---

## Phase 4: User Story 2 - 상태에 맞춰 코치가 짧게 말한다 (Priority: P1) (S15P31E104-194)

**Goal**: 006 진행 중 달리기를 구독해 실시간으로 판정하고, 신호에 맞춰 006 `VoiceGuidance`·`MetronomeRequests`에 요청하며, 신호 이벤트를 `SharedFlow`로 공개한다.

**Independent Test**: fake `RunSessionReader`에 1Hz 샘플을 흘리고 `FakeVoiceGuidance`로 요청 문구·`source`·`triggerSignalId`·메트로놈 요청·`Spoken` 시각이 quickstart US2 표대로 나오면 통과.

### Tests for User Story 2

- [X] T036 [P] [US2] 코칭 정책 테스트 작성: 원인별 문구 선택(`fatigue.cadence`+메트로놈, `PACE_SLOWDOWN`만이어도 `fatigue.cadence`+메트로놈, `PACE_UNSTABLE`만이면 `fatigue.unstable`), 90초 간격(`Spoken.at` 기준), 같은 종류 3회 상한, 우선순위 멈춤 > 과강도 > 피로 > 걷기 권유와 한 tick 하나만, `experience=NEW` 첫 안내 뒤 2분이면 `fatigue.walk`, 멈춤 1회, 처음 1km 과강도도 `fatigue.overload`로 결정 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/coaching/CoachingPolicyTest.kt`)
- [X] T037 [P] [US2] 006·007 대체 fake 작성: `FakeRunSessionReader`(1Hz 샘플·events·snapshot), `FakeVoiceGuidance`(요청마다 정한 재생 지연으로 `Spoken(at)`, 지연이 `expiresAfterMs`를 넘으면 `Skipped(EXPIRED)`, `VOICE_DISABLED` 선택, 처음 1km `OVERLOAD`이면 `pace.first_km_overload`로 바꿔 `Spoken`), `FakeMetronomeRequests`(`TurnedOn`·`SuggestedOnly`), `FakeIntervalSegmentsReader` (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FakeTrackingInterfaces.kt`)
- [X] T038 [US2] Turbine으로 `FatigueSession` 테스트 작성: `Started` → `FatigueContextLoader`로 시작, 1Hz 샘플 → 5초 프레임 판정, 신호 열림·닫힘마다 `events`에 한 번씩, `observe` 상태 갱신, `requestOn(FATIGUE, signalId)` 뒤 `GuidanceRequest(source=FATIGUE, triggerSignalId, metronomeRequested, expiresAfterMs = 판정 시각 + 10초 − 지금)`, `SuggestedOnly`여도 같은 문구, `Spoken`이면 신호 `spoken=true`, `Skipped(EXPIRED)`면 다음 tick 재평가, `Skipped(VOICE_DISABLED)`면 재요청 없음, 신호를 `appendTracking`으로 저장, `Finished` → `finish()`는 정리만 하고 `fatigueEvaluation`을 쓰지 않음 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueSessionTest.kt`)
- [X] T039 [US2] SC-002 측정 테스트 작성: 스토리 1·3 fixture 전부를 `FakeRunSessionReader`로 흘려 `FatigueSession`을 돌리고, `FakeVoiceGuidance` 재생 지연 0~8초에서 신호마다 `Spoken.at` − 신호 판정 시각 ≤ 10초, 같은 `phraseKey`의 `Spoken.at` 간격 ≥ 90초를 모든 기록에서 확인. 지연 12초면 `Skipped(EXPIRED)`로 발화에 세지 않음 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueSpeechLatencyTest.kt`)

### Implementation for User Story 2

- [X] T040 [P] [US2] `fatigue.cadence`·`fatigue.unstable`·`fatigue.overload`·`fatigue.walk`·`fatigue.stop` 문구를 `FatiguePhrases`(`PhraseSource`)에 등록하고 `CoachPhraseSources.ALL`에 더해 `checkCoachPhrases` 검사 대상에 넣기. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatiguePhrases.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/CoachPhraseSources.kt`)
- [X] T041 [US2] 코칭 정책 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/coaching/CoachingPolicy.kt`)
- [X] T042 [P] [US2] 신호 feed 구현: `FatigueSignalSource`의 `events: SharedFlow<FatigueSignal>`(열림·닫힘, replay 0, buffer 16)와 `observe(runId): StateFlow<SignalSnapshot>`(`signals`, `hasFatigueOrOverload`), 달리기 종료 때 닫기 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSignalFeed.kt`)
- [X] T043 [US2] 실시간 세션 구현: `RunSessionReader.events`·`snapshot`·`samples`와 `IntervalSegmentsReader.current` 구독, `LiveFrameAssembler`로 5초 tick, 신호를 feed와 `appendTracking`으로 내보냄, `VoiceGuidance.request`·`results` 처리와 `MetronomeRequests.requestOn`, 프로세스 재시작 뒤 중간 저장 기록 재생으로 복원, `finish()`는 구독 해제·메모리 정리만, "워치만"이면 세션을 만들지 않음 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSession.kt`)
- [X] T044 [US2] Hilt 모듈로 `FatigueSession`(앱 시작 때 `RunSessionReader.events` 구독)·`FatigueSignalSource`·`FatigueFinalizer`·`FatigueContextLoader`·`FatigueRuleSet`·`FatigueEvaluationRepository` 바인딩 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/di/FatigueModule.kt`)

**Checkpoint**: fake 006으로 실시간 판정·안내 요청·신호 이벤트가 규칙대로 나오고, SC-002가 실제 재생 시각 기준으로 통과한다.

---

## Phase 5: User Story 3 - 워치 심박으로 과강도와 드리프트를 본다 (Priority: P2) (S15P31E104-195)

**Goal**: 013이 넘긴 심박으로 과강도·심박 드리프트·디커플링·과강도 누적 시간을 판정하고 안내한다.

**Independent Test**: 심박이 있는 샘플을 재생해 `OVERLOAD`·`DRIFT` 신호, `decouplingPct`, `overloadTotalMs`, `hrLimitBpm`이 quickstart US3 표대로 나오고, 심박 없는 샘플에서는 이 항목이 비어 있으면 통과.

### Tests for User Story 3

- [X] T045 [P] [US3] US3 fixture 추가: 001 `HIGH_HEART_RATE`(birthYear 1986) 변형, `HR_DRIFT`, `HR_GAP_40S`, `NO_BIRTH_YEAR`, `HR_BACKFILL`, 001 `WATCH_ONLY` (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fatigue/FatigueScenarios.kt`)
- [X] T046 [P] [US3] 과강도 detector 테스트 작성: 상한 `round((220 − 나이) × 0.9)`·생년 없으면 171, 재생은 `trusted`·`WATCH_LIVE` 샘플만, 1분 3개 미만 창 제외, 30초 끊김 시 휴대폰 규칙만, 상한 초과 5분·불규칙 조건에서 멈춤 트리거 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/detect/OverloadDetectorTest.kt`)
- [X] T047 [P] [US3] 종료 계산 테스트 작성: 앞·뒤 절반 심박 ÷ GAP 속도 비율로 디커플링, 페이스 차 ≤ 5%·심박 +5% 이상이면 `DRIFT`, 과강도 누적 시간, 나중에 채운 `WATCH_RETRY`·`HEALTH_CONNECT` 샘플은 이 계산에만 쓰고 달리는 중 신호는 그대로 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalCalculatorHeartRateTest.kt`)
- [X] T048 [P] [US3] "워치만" 마감 테스트 작성: `mode=WATCH` 기록에 `FatigueFinalizer.finish`를 부르면 재생으로 신호를 만들고 `voiceLogs` 빈 목록, `liveEvaluated=false`. 013 심박 채움 뒤에는 심박 항목만 다시 계산 (`android/feature/fatigue/src/test/kotlin/com/learnrun/feature/fatigue/FatigueFinalizerWatchOnlyTest.kt`)

### Implementation for User Story 3

- [X] T049 [US3] 과강도 detector 구현. 원인 `HR_OVER_LIMIT`, evidence `hrLimitBpm`·`hrAtDetectBpm`·`overloadMs` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/detect/OverloadDetector.kt`)
- [X] T050 [US3] `FatigueEngine`에 과강도 detector 연결. 처음 1km 여부는 따로 보지 않는다(006이 바꿔 말함) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatigueEngine.kt`)
- [X] T051 [US3] `FatigueSession`에 과강도·멈춤 안내 요청 연결 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueSession.kt`)
- [X] T052 [US3] 종료 계산에 디커플링·드리프트(`DRIFT` 신호, evidence `firstHalfHrPerSpeed`·`secondHalfHrPerSpeed`·`decouplingPct`·`paceDiffPct`·`hrRisePct`)·과강도 누적·`hrLimitBpm`·`hrLimitSource` 추가, 심박 backfill 때 심박 항목만 다시 계산하는 `recomputeHeartRate` 추가 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/finalize/FatigueFinalCalculator.kt`)
- [X] T053 [US3] `FatigueFinalizer`에 "워치만" 분기 추가: `mode=WATCH`이면 `FatigueEngine.replay`로 신호를 만든 뒤 같은 확정·저장 경로를 탄다 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/FatigueFinalizerImpl.kt`)
- [X] T054 [US3] 013 심박 backfill 알림을 받아 `recomputeHeartRate`로 `fatigueEvaluation`의 심박 항목만 덮어쓰는 listener 구현 (`android/feature/fatigue/src/main/kotlin/com/learnrun/feature/fatigue/HeartRateBackfillListener.kt`)

**Checkpoint**: 심박이 있는 기록과 없는 기록 모두 재생 테스트가 통과하고 US1·US2 테스트도 그대로 통과한다.

---

## Phase 6: User Story 4 - 결과에서 피로 구간을 본다 (Priority: P2) (S15P31E104-196)

**Goal**: 009 피로 구간 섹션과 "다음에 고칠 점"에 넘길 `FatigueSectionModel`을 저장된 값으로 만든다.

**Independent Test**: `FatigueSectionMapperTest`에 quickstart US4 기록을 넣어 `state`, 문구, `numbers`, `heartRate` 유무가 기대대로 나오면 통과. 009 화면 없이 검증한다.

### Tests for User Story 4

- [X] T055 [P] [US4] 섹션 매퍼 테스트 작성: `CADENCE_DROP_15MIN` → "15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)"와 `improvementHint.text`, 과강도 3분 → `overloadTotalMs=180000`, 신호 없음 → `NO_SIGNAL`, `SHORT_9MIN` → `NOT_EVALUATED`, 심박 없는 모든 fixture → `heartRate=null` (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionMapperTest.kt`)
- [X] T056 [P] [US4] SC-004 재계산 테스트 작성: 저장된 케이던스·GAP 시계열로 `baseline*`·`later*`를 다시 계산해 `numbers`와 표시 단위 ±1 안에서 일치하는지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionNumbersTest.kt`)

### Implementation for User Story 4

- [X] T057 [P] [US4] `FatigueSectionModel`, `FirstSignalLine`, `HeartRateLine`, `ImprovementHint` 타입과 상태 `NOT_EVALUATED`·`NO_SIGNAL`·`HAS_SIGNAL`·`PENDING` 정의 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionModel.kt`)
- [X] T058 [P] [US4] 섹션 문구 템플릿(원인별 4종, "심박이 올라갔어요"·"심박이 안정적이었어요", 미판정·신호 없음 문구)을 `FatiguePhrases`에 `SCREEN` 채널로 등록해 `checkCoachPhrases` 검사 대상에 넣기. `shared/coach/coach-rules.json`에는 넣지 않는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/FatiguePhrases.kt`)
- [X] T059 [US4] `FatigueSectionMapper.map(run, evaluation)` 구현. 저장 값(`fatigueSignals`, `tracking.fatigueEvaluation`)만 읽고 다시 판정하지 않음, 첫 `FATIGUE` 없으면 첫 `OVERLOAD`, 숫자 반올림 정수, `text`와 `numbers`를 같은 evidence에서 생성 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/fatigue/report/FatigueSectionMapper.kt`)

**Checkpoint**: 009가 `FATIGUE` 자리에 그릴 모델과 고칠 점 입력이 샘플로 검증된다.

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-197)

**Purpose**: 문구 검사, 정확도 평가, 성능, 006·007·009·013 실제 연동 확인, 검증 결과 기록.

- [X] T060 [P] `fatigue.*` phraseKey와 섹션 템플릿 전체를 001 `CoachPhraseRuleChecker`로 검사해 금지 표현·질환명·원인 단정 0건을 확인하는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatiguePhraseRuleTest.kt`)
- [ ] T061 [P] 팀 라벨 기록 40개(피로 있음 20·없음 20) 평가 테스트 작성. 재현율 ≥ 80%, 거짓 신호율 ≤ 10%, 기록별 결과 표 출력 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueLabeledEvaluationTest.kt`, 데이터 `android/core/fixtures/src/test/resources/fatigue/labeled/`)
- [X] T062 [P] 2시간 기록 재생에서 5초 tick 평균 처리 시간(`MinutePaceSeries` 호출 포함)이 1ms 수준이고 최근 10분 창만 유지하는지 보는 성능 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/fatigue/FatigueEnginePerformanceTest.kt`)
- [X] T063 006 연동 확인 테스트 작성: 실제 006 `RunSessionReader`·`VoiceGuidance`·`MetronomeRequests`와 `FatigueSession`을 연결해 1Hz 샘플 → 5초 프레임 판정, 006 엔진이 `FatigueSignalSource.events`를 구독해 `RunPolicy.onExternalSignal`로 넘기는지, 처음 1km 과강도가 `pace.first_km_overload`로 재생되고 `triggerSignalId`가 로그에 남는지, 큐 순서(007 전환 다음, 006 페이스 안내 앞) 확인 (`android/app/src/test/kotlin/com/learnrun/app/fatigue/TrackingIntegrationTest.kt`). feature 모듈끼리 참조할 수 없어(plan 의존 규칙) 006·008을 함께 쓰는 연동 테스트는 app 모듈에 둔다. 실행은 `:app:testFakeDebugUnitTest`
- [X] T064 007·009 연동 확인 테스트 작성: 007이 `IntervalSegmentsReader.current`로 구간을 주고, 006 엔진을 거쳐 받은 `FATIGUE`·`OVERLOAD`를 007 정책이 id당 한 번 반영하는지, 009 `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 `FatigueFinalizer.finish(runId)`를 한 번 부르는지, 009 `RecommendationPolicy`가 저장된 `fatigueSignals`를 읽는지 (`android/app/src/test/kotlin/com/learnrun/app/fatigue/FatigueSignalFeedIntegrationTest.kt`). T063과 같은 이유로 app 모듈에 둔다
- [X] T065 quickstart 명령(`:core:domain:test`, `:feature:fatigue:testDebugUnitTest`, `:core:fixtures:test`, 라벨 평가)을 모두 돌리고 명령·실행 일시·통과/실패 수·quickstart 표와 다른 항목을 결과 기록 파일로 남기기 (`specs/008-fatigue-detection/verification.md`). 라벨 평가는 자료가 없어 SKIPPED로 기록했으며 SC-001 통과가 아니다. T061을 끝내면 라벨 평가를 다시 돌려 이 기록을 갱신한다

---

## Dependencies & Execution Order

### Phase 의존성

- **선행 spec**: 001 Setup·Foundational(모노레포, Room, `RunRepository`, `SampleRunGenerator`, `CoachPhraseRuleChecker`, `coach-rules.json`, 계약 1.1.0 `Tracking.segments`·`Tracking.fatigueEvaluation`)이 끝나야 Phase 1을 시작한다. Foundational의 `MinuteMetricWindows`(T017)는 009 Foundational `MinutePaceSeries`, `RecordFrameSource`(T016)는 006 `GapCalculator`가 있어야 한다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다.
- **US1(3)**: Foundational만 필요. MVP.
- **US2(4)**: 정책 테스트(T036)는 신호 목록을 직접 넣어 US1과 병렬로 시작할 수 있다. `FatigueSession`(T043)은 T032 이후. 실제 006 대신 T037 fake로 검증한다.
- **US3(5)**: Foundational 이후 시작 가능. T050은 T032, T051은 T043, T053은 T035 이후.
- **US4(6)**: 저장된 신호·`fatigueEvaluation`만 읽으므로 Foundational 이후 시작 가능. 문구 숫자 검증(T055)은 T034의 `later*` 확정이 필요하다.
- **Polish(7)**: 대상 User Story가 끝난 뒤. T063은 006, T064는 007·009 구현이 있어야 한다. T054의 실제 수신은 013 구현이 있어야 한다. T065는 마지막.

### 다른 spec·계약 의존

- 006: `RunSessionReader`(1Hz `samples`, `events`, `snapshot`), `LiveGap`, `GapCalculator`, `VoiceGuidance`(`Spoken`/`Skipped`, 처음 1km 과강도 대체), `MetronomeRequests`, 엔진의 `FatigueSignalSource.events` 구독과 `RunPolicy.onExternalSignal`, `Tracking.segments`의 `STOPPED_EXCLUDED` 기록, `voiceLogs` 작성. 그 전에는 T037 fake로 검증한다.
- 007: `IntervalSegmentsReader.current`, `events` 소비. 그 전에는 001 `INTERVAL` 샘플과 fake로 검증한다.
- 009: `MinutePaceSeries`(Foundational), `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 `FatigueFinalizer.finish(runId)`를 한 번 호출, `FatigueSectionMapper` 사용.
- 013: 실시간 심박(`WATCH_LIVE`), "워치만" 기록 전달, backfill 알림.
- 001 계약 1.1.0: `Tracking.segments`(멈춤·끊김·앱 공백), `Tracking.fatigueEvaluation`. `Pause.kind`에는 새 값을 요청하지 않는다.

### 009 작업을 기다리는 task

009 작업이 끝나기 전까지 008은 아래 task를 하지 않고, 나머지 task만 먼저 한다. 009 쪽 작업은 009 `tasks.md`에 이미 있다. 009 T007·T010은 2026-10-22에 `dev`에 들어와 첫 두 줄(T008·T017·T020)은 풀렸다.

| 008 task | 기다리는 009 task | 이유 |
| --- | --- | --- |
| T008, T017 `MinuteMetricWindows` | 009 T007·T010 `MinutePaceSeries` | 1분 창 페이스를 008에서 따로 계산하지 않고 009 공개 함수를 쓴다 |
| T020 이후 엔진·재생 테스트(T027·T028 등) | 009 T010 | 엔진이 `MinuteMetricWindows`로 창을 만든다 |
| T062 성능 테스트 | 009 T010 | 측정 범위에 `MinutePaceSeries` 호출이 들어간다 |
| T064 007·009 연동 확인 | 009 T041 `FinalizeRunResultUseCase`, T058 `RecommendationPolicy` | 009가 `FatigueFinalizer.finish`를 부르고 `fatigueSignals`를 읽는지 확인한다 |

### Story 안 순서

- 테스트 → 타입·모델 → detector·정책 → 엔진 연결 → feature 모듈 연결
- 같은 파일(`FatigueEngine.kt`, `FatigueSession.kt`, `FatigueFinalCalculator.kt`, `FatigueFinalizerImpl.kt`, `FatigueScenarios.kt`)을 고치는 task는 순서대로 한다.

---

## Parallel Example: Foundational

```text
동시에 시작:
T005 FatigueRuleSetTest.kt
T006 LiveFrameAssemblerTest.kt
T007 RecordFrameSourceTest.kt
T008 MinuteMetricWindowsTest.kt
T009 BaselineTrackerTest.kt
T010 PersistenceGateTest.kt
T011 FatigueContextLoaderTest.kt

테스트 작성 뒤 동시에 구현:
T013 FatigueInputs.kt
T014 FatigueContracts.kt
T015 input/LiveFrameAssembler.kt
T016 input/RecordFrameSource.kt
T017 window/MinuteMetricWindows.kt
T018 baseline/BaselineTracker.kt
T019 detect/PersistenceGate.kt
T021 core/data/fatigue FatigueEvaluationRepository.kt
T023 fixtures FatigueScenarios.kt
```

## Parallel Example: User Story 1

```text
T025 CadenceDropDetectorTest.kt, T026 PaceInstabilityDetectorTest.kt, T028 IntervalComparisonTest.kt, T029 FatigueFinalizerTest.kt 동시 작성
→ T030 CadenceDropDetector.kt, T031 PaceInstabilityDetector.kt 동시 구현
→ T032·T033 FatigueEngine 연결(순서대로)
→ T034 FatigueFinalCalculator → T035 FatigueFinalizerImpl
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup, Phase 2 Foundational
2. Phase 3 US1: 휴대폰 피로 신호 판정과 종료 처리 저장
3. **멈추고 검증**: quickstart US1 표 재생 테스트, SC-007 0건
4. 이 상태로 009 종료 처리가 `FatigueFinalizer.finish`를 부를 수 있다

### 점진 추가

1. US2 실시간 세션·코칭 → fake 006으로 안내·신호 이벤트·SC-002 검증(US1과 함께 P1 범위 완성)
2. US3 심박 → 워치 사용자 판정 정확도 보강, "워치만" 마감
3. US4 섹션 모델 → 009 결과 화면에 연결
4. Polish → 문구 검사·정확도 평가·실제 006/007/009/013 연동 확인·검증 기록
