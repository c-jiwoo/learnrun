# Tasks: 달리기 중 — 기록·페이스 코칭·메트로놈

**Input**: `specs/006-run-tracking-coach/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, Room `runs`와 하위 표, `RunRepository`, outbox, `CoachPhraseRuleChecker`, `core/fixtures` 샘플). 001 계약 1.1.0 보강은 아래 Dependencies 절에 모았다.

**Tests**: plan·quickstart가 정한 규칙 단위 테스트(JUnit5, fake clock, `TrackReplaySource` 재생), 엔진 coroutines-test, 서비스 instrumentation, Compose UI test를 넣는다. 각 phase에서 테스트 task를 구현 task보다 앞에 둔다. 실기기 현장 테스트는 Polish phase에 둔다.

**Organization**: User Story별로 phase를 나눠 각 Story를 따로 구현·검증할 수 있게 했다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있음
- **[Story]**: User Story phase의 task만 `[US1]`처럼 표시
- 경로 약어 없이 전체 경로를 쓴다. 공통 접두어는 아래와 같다.
  - domain: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/`
  - domain test: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/`
  - data: `android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/`
  - fixtures: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/`
  - feature: `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/`

---

## Phase 1: Setup

**Purpose**: `feature/tracking` 모듈과 위치 foreground service 선언. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [ ] T001 version catalog에 `play-services-location`, `androidx.lifecycle:lifecycle-service` 추가 (android/gradle/libs.versions.toml)
- [ ] T002 `feature/tracking` 모듈 생성과 `settings.gradle.kts` 등록, `core/domain`·`core/data`·`core/designsystem` 의존 추가 (android/feature/tracking/build.gradle.kts, android/settings.gradle.kts)
- [ ] T003 매니페스트에 `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `ACTIVITY_RECOGNITION`, `WAKE_LOCK` 권한과 `RunTrackingService`(`foregroundServiceType="location"`) 선언. `ACCESS_BACKGROUND_LOCATION`은 넣지 않는다 (android/feature/tracking/src/main/AndroidManifest.xml)

---

## Phase 2: Foundational

**Purpose**: 모든 User Story와 003·007·008·013이 기다리는 공개 인터페이스, 규칙 설정, 로컬 저장, 공통 감지기, 음성 큐, fake 구현

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [ ] T004 [P] 초안 값 묶음 `TrackingRuleConfig`(버전 `tracking-1`): 정확도 20m, 속도 상한 10m/s, 자동 일시정지 1.5km/h·5초/3km/h·3초, 중간 저장 10초, 페이스 판정 10초, 반복 60초, 케이던스 120~220·30%, 메트로놈 170, 맞바람 100m·5m/s·3분, 배터리 15%, 일시정지 방치 30분 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingRuleConfig.kt)
- [ ] T005 [P] 상태 타입 `RunSessionSnapshot`, `RunEvent`, `RunSample`, `Remaining`, `PauseKind`, `PaceState`, `TrackSegmentKind`, `TrackingEndReason`(USER·GOAL·SAFETY_LIMIT·STOP·APP_EXIT·PERMISSION_REVOKED·LOCATION_OFF·START_FAILED) 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSessionState.kt)
- [ ] T006 [P] `RunPolicy` 확장점과 `PolicyInput`·`PolicyState`·`PolicyDecision`(targetPace, paceCues, voice, finish, suggestFinish, view, wakeAtMovingMs, disableCues, state)·`PolicyResult`·`EngineTick`·`FatigueSignal` 입력 타입 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunPolicy.kt)
- [ ] T007 [P] `RunSessionReader`(snapshot·events·samples)와 `RunSessionController`(start·pause·resume·finish·setMetronome·recover·observeRecovery), `RunStartRequest`, `RecoveryPrompt` 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSession.kt)
- [ ] T008 [P] `VoiceGuidance`·`MetronomeRequests` 인터페이스와 `GuidanceRequest`·`GuidanceTicket`·`GuidanceResult`(Spoken·Skipped 사유 8종)·`MetronomeOutcome`·`MetronomeState` 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/VoiceGuidance.kt)
- [ ] T009 [P] 재생 스트림 `TRACK_400M_5LAPS`, `TUNNEL_60S`, `SIGNAL_WAIT_30S`, `WEST_WIND_6MPS`, `SPRINT_THEN_EASY`, `SWAY_1MIN`, `CADENCE_LOW_40PCT`와 fake clock을 주는 `TrackReplaySource` 작성 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/TrackReplaySource.kt)
- [ ] T010 [P] 003·007·008 독립 검증용 `FakeRunEngine`: `RunSessionReader`·`VoiceGuidance`·`MetronomeRequests` fake, 1초 tick과 `wakeAtMovingMs` 예약 tick, 일시정지 중 이동 시간 정지를 fake clock으로 재현 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/FakeRunEngine.kt)
- [ ] T011 Room 엔티티 `RunSessionEntity`(`run_sessions`, 로컬 전용)와 `RunTrackSegmentEntity`(`run_track_segments`, `(runId, seq)` unique), `RunSessionDao` 작성 (android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunSessionDao.kt)
- [ ] T012 001 Room database에 두 엔티티 등록과 migration 추가, 진행 중 세션 1개 제약 확인 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/)
- [ ] T013 [P] 중간 저장 테스트: 추가분만 쓰는지, seq 중복 없음, 한 트랜잭션 실패 시 전부 롤백, 1회 쓰기 p95 50ms 이하 (android/core/data/src/test/kotlin/com/learnrun/core/data/tracking/RunCheckpointWriterTest.kt)
- [ ] T014 `RunCheckpointWriter`: 지난 저장 뒤 추가된 경로 점·케이던스·심박·일시정지·구간·음성 로그와 `run_sessions` 상태를 `RunRepository.appendTracking`과 한 Room 트랜잭션으로 저장 (android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunCheckpointWriter.kt)
- [ ] T015 [P] `MotionDetector` 테스트: 속도 3점 중앙값 1.5km/h 미만 5초 멈춤, 3km/h 3초 재개, 최근 5초 3보 이상이면 멈춤 아님, 걷기 4km/h 2분 멈춤 0회, 멈춤 지속 시간 누적 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MotionDetectorTest.kt)
- [ ] T016 `MotionDetector` 구현: 멈춤·재개 판정과 멈춤 지속 시간을 내놓고 자동 일시정지 켜짐/꺼짐 처리는 호출하는 쪽에 맡긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MotionDetector.kt)
- [ ] T017 [P] 음성 큐 테스트: 우선순위 0~4 순서, 같은 우선순위는 도착 순, INTERVAL만 `interruptLower` 허용, 만료 요청 폐기, `dedupeKey` 교체, 없는 phraseKey `UNKNOWN_PHRASE`, 세션 없음 `NO_SESSION`, `Spoken`만 로그 기록 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueueTest.kt)
- [ ] T018 `VoiceGuidanceQueue`: 한 번에 한 문장, 우선순위·만료·끊기 규칙, `GuidanceResult` 발행, `Spoken`을 001 `voiceLogs`용 버퍼에 추가 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueue.kt)
- [ ] T019 `TtsVoiceOutput` 기본: 서비스 시작 때 TTS 초기화, `Locale.KOREAN` 확인, 없으면 `TTS_UNAVAILABLE`과 화면 1회 안내, `UtteranceProgressListener`로 시작·끝 통지 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/TtsVoiceOutput.kt)
- [ ] T020 `ActiveRunSessionHolder`(@Singleton `StateFlow<RunSessionSnapshot?>`, `SharedFlow<RunEvent>` replay 0, `SharedFlow<RunSample>` buffer 120·넘치면 `SamplesDropped`) 작성 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/ActiveRunSessionHolder.kt)
- [ ] T021 Hilt 모듈: `RunSessionReader`·`RunSessionController`·`VoiceGuidance`·`MetronomeRequests` 바인딩, `Map<RunPolicyKey, RunPolicy>` 선언과 `STAGE` 기본 정책 `@IntoMap` 등록 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/di/TrackingModule.kt)

**Checkpoint**: 인터페이스·fake가 준비돼 003·007·008이 006 엔진 없이 작업을 시작할 수 있다.

---

## Phase 3: User Story 1 - 화면이 꺼져도 달리기가 기록된다 (Priority: P1) 🎯 MVP

**Goal**: 시작 버튼부터 종료까지 화면이 꺼져도 위치·시간이 끊김 없이 기록되고, 종료하면 001 `RunRecord` tracking 영역이 확정돼 009로 넘어간다. 앱이 죽어도 이어 달리기와 003 측정 20초 규칙이 동작한다.

**Independent Test**: debug 메뉴 "샘플 목표로 시작"(005 없이)으로 `TRACK_400M_5LAPS`를 화면 끈 채 재생해 거리 2,000m ±3%, 1km split 2개, 경로·시간·거리가 저장되면 통과.

### Tests for User Story 1

- [ ] T022 [P] [US1] `LocationFilter` 테스트: `TRACK_400M_5LAPS` 거리 2,000m ±3%, `TUNNEL_60S`에서 `SIGNAL_LOSS` 1개·그 사이 거리 0, 시간 역전·10m/s 초과 점 버림, 정확도 20m 초과 점은 저장하되 거리 제외 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/LocationFilterTest.kt)
- [ ] T023 [P] [US1] `SplitCalculator`·`GapCalculator` 테스트: 1km 경계 선형 보간, 마지막 잔여 구간, Minetti 식 평지 값 일치, 경사 ±0.25 자르기, 고도 없으면 `gapSplits=[]` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/SplitAndGapCalculatorTest.kt)
- [ ] T024 [P] [US1] `ContinuousMovingTracker`·`CompletionEvaluator` 테스트: 20분 목표에 10분·휴식 5분·10분이면 최대 10분·미달, 25분 연속 뒤 휴식에도 달성 유지, 5km 축 5.01km 완료, 거리 축·측정·인터벌은 `maxContinuousMovingMs=null`, `SIGNAL_LOSS`는 연속 구간을 끊지 않음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/ContinuousAndCompletionTest.kt)
- [ ] T025 [P] [US1] `RunEngine` 테스트(fake clock·fake 위치): 기기 시각 +9시간 변경에도 경과 시간·점 순서 불변, 수동 일시정지 `Pause(MANUAL)`, 남은 시간(연속 구간 기준, 달성 뒤 0)·남은 거리, `goalCompletedAt` 한 번만 기록, 위치 서비스 꺼짐 시 `LOCATION_OFF` 종료, fake ASSESSMENT 정책의 `finish` 결정으로 확인 없이 종료 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineTest.kt)
- [ ] T026 [P] [US1] `RunRecovery` 테스트: 일반 달리기는 공백 길이와 관계없이 묻기, 측정 공백 15초는 이어서 측정·35초는 묻지 않고 `APP_EXIT`, 위치 권한 없음 `PERMISSION_REVOKED`, 24시간 무응답 `APP_EXIT`, boot count가 바뀌면 wall clock으로 공백 계산, 이어 가도 같은 runId·시작 조건 불변 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunRecoveryTest.kt)

### Implementation for User Story 1

- [ ] T027 [P] [US1] `LocationFilter`: 정확도·속도·시간 역전 게이트, 제자리 흔들림 억제, `SIGNAL_LOSS` 구간 열기(10초)·닫기(좋은 점 3개) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LocationFilter.kt)
- [ ] T028 [P] [US1] `SplitCalculator`와 `GapCalculator`(Minetti, 수평 30m 창, 기압 고도 우선) 작성. `GapCalculator`는 008·009가 같이 쓰도록 공개 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/SplitCalculator.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/GapCalculator.kt)
- [ ] T029 [P] [US1] `ContinuousMovingTracker`(수동·자동 일시정지·`STOPPED_EXCLUDED`·`APP_GAP`에서 구간 종료)와 `CompletionEvaluator`(시간 축·거리 축 완료, 인터벌·측정은 정책에 위임) 작성 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/ContinuousMovingTracker.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/CompletionEvaluator.kt)
- [ ] T030 [P] [US1] `FusedLocationSource`: `PRIORITY_HIGH_ACCURACY` 1초·`maxUpdateDelay 0`, 전용 `HandlerThread` looper, `LocationAvailability`와 `PROVIDERS_CHANGED_ACTION`으로 위치 꺼짐 감지 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/source/FusedLocationSource.kt)
- [ ] T031 [P] [US1] `BarometerSource`: `TYPE_PRESSURE`가 있으면 시작 GNSS 고도 기준 상대 고도 제공 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/source/BarometerSource.kt)
- [ ] T032 [US1] `RunEngine` 계산부: `elapsedRealtimeNanos` 기준 시간, 거리·이동 시간·현재 페이스(Doppler 5초 EMA)·평균 페이스, 상태 전이(PREPARING→RUNNING→PAUSED→FINISHING), 남은 시간·거리, 1초 snapshot 갱신 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T033 [US1] `RunEngine` 정책 연결: `RunPolicy` onTick·onEvent·finalize 호출, `wakeAtMovingMs` 예약 tick, `FatigueSignal` Flow를 받아 `onExternalSignal` 전달, `disableCues`·`suggestFinish`·`finish` 처리, 10초·사건 시 `RunCheckpointWriter` 호출 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T034 [US1] 종료 확정: `RunRepository.finish`로 tracking 영역(`endedAt`, splits, gapSplits, pauses, segments, `completed`, `goalCompletedAt`, `trackingEndReason`, `trackingRuleVersion`)을 쓰고 outbox 1건과 `requestSync(RUN_FINISHED)`. 001 계약 1.1.0의 `segments`·`completed`·`goalCompletedAt`·`trackingRuleVersion` 필드와 `trackingEndReason` 코드 목록 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T035 [US1] `RunSessionController` 구현: `StageRepository.prepareStart` → `RunRepository.start`(runId·시작 조건 고정) → FGS 시작, 진행 중 run이 있으면 `Validation`, FGS 시작 실패 시 `START_FAILED`·거리 0으로 닫기 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunSessionControllerImpl.kt)
- [ ] T036 [US1] `RunTrackingService`: `LifecycleService`, `ServiceCompat.startForeground(FOREGROUND_SERVICE_TYPE_LOCATION)`, `PARTIAL_WAKE_LOCK` 획득·해제, `START_NOT_STICKY`, 엔진 수명 관리 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunTrackingService.kt)
- [ ] T037 [US1] `RunNotification`: `IMPORTANCE_LOW` 채널 "달리기 기록", `setUsesChronometer`, 거리 10초 갱신, 일시정지·재개 action, 종료는 화면 열기, 알림 권한 없으면 시작 때 1회 안내 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunNotification.kt)
- [ ] T038 [US1] 위치 꺼짐·배터리 처리: 위치 꺼지면 기록 멈춤·`tracking.location_lost` 요청·`LOCATION_OFF` 저장, `ACTION_BATTERY_CHANGED`로 15% 미만 첫 진입 때 `battery.low` 1회 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunTrackingService.kt)
- [ ] T039 [US1] `RunRecovery`: 앱 실행 때 `run_sessions`의 RUNNING·PAUSED 행 확인, 공백 계산, 측정 20초 규칙, `APP_GAP` 구간 추가, `observeRecovery`·`recover` 처리 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunRecovery.kt)
- [ ] T040 [P] [US1] Compose UI 테스트: 시간 축은 남은 시간, 거리 축은 남은 거리를 가장 크게, 현재·평균 페이스·케이던스 표시, 종료 짧게 누르면 무시·1.5초 누르면 종료, "이어서 달릴까요?" 응답 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/ui/RunScreenTest.kt)
- [ ] T041 [US1] `RunViewModel`: snapshot 구독, 일시정지·재개·종료·복구 명령, 종료 뒤 009 결과 화면 이동 이벤트 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunViewModel.kt)
- [ ] T042 [US1] `RunScreen`: 큰 숫자 영역(달린 거리 + 남은 시간/거리), 보조 지표(현재·평균 페이스, 케이던스, 심박 자리), `stopped`·`signalLost` 표시, 1.5초 진행 링 종료 버튼, 정책 화면 slot(`policyView`), 복구 다이얼로그 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)
- [ ] T043 [US1] debug 메뉴 "샘플 목표로 시작"(`MAINTENANCE` 25분, 거리 축 5km, `FIRST_VALID` 측정)과 달리기 화면 → 009 결과 화면 내비게이션 연결 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/SampleRunStarter.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/)
- [ ] T044 [US1] instrumentation 테스트: GPX 재생 + 화면 끔 10분 뒤 알림 유지·기록 연속, 알림 일시정지·재개 action, `am force-stop` 뒤 복구 시 잃은 기록 10초 이내·같은 runId, 측정 모드 공백 15초/35초, 위치 권한 회수·위치 끔 종료 사유 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/service/RunTrackingServiceTest.kt)

**Checkpoint**: 기록·종료·복구가 동작하고 001 tracking 영역이 채워진다. 이 상태로 MVP 데모 가능.

---

## Phase 4: User Story 2 - 걸음 수와 케이던스를 잰다 (Priority: P1)

**Goal**: 휴대폰 걸음 센서 또는 워치 값으로 케이던스 시계열과 걸음 수를 기록하고, 비정상이면 "케이던스 무효"만 붙인다.

**Independent Test**: 10분 재생 뒤 케이던스 시계열·걸음 수가 있고, `CADENCE_LOW_40PCT`는 `cadenceValid=false`인데 범위 안 비율 입력·`completed`는 그대로면 통과.

### Tests for User Story 2

- [ ] T045 [P] [US2] `CadenceCalculator` 테스트: 최근 10초 걸음 증가분으로 5초마다 SPM, `CADENCE_LOW_40PCT` 무효, 일시정지·멈춤·신호 불량·워치 끊김 구간은 무효 계산에서 제외, 센서 없음이면 `cadenceValid=null` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/CadenceCalculatorTest.kt)
- [ ] T046 [P] [US2] 엔진 케이던스 테스트: 휴대폰+워치는 `source=WATCH`만 저장하고 워치 3분 끊김 구간은 비움, 휴대폰만·권한 없음은 `cadence.unavailable` 1회와 `cadenceSamples=[]`·`stepCount=null` (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineCadenceTest.kt)

### Implementation for User Story 2

- [ ] T047 [P] [US2] `CadenceCalculator`: SPM 계산, 120 미만·220 초과 시간 30% 이상이면 무효 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/CadenceCalculator.kt)
- [ ] T048 [P] [US2] `StepCounterSource`: `TYPE_STEP_COUNTER`를 `maxReportLatencyUs=0`으로 등록, 시작 값 기준점(`stepCounterBase`), 권한·센서 없음 상태 노출 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/source/StepCounterSource.kt)
- [ ] T049 [US2] 엔진에 케이던스·심박 입력 연결: 모드별 출처 고정(`PHONE`/`WATCH`), 013 `WatchLiveDataSource` Flow로 워치 케이던스·심박(최근 5초) 수신, 끊김 구간 비움. 013 구현 전에는 fake Flow로 검증 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T050 [US2] 종료 때 `cadenceValid`·`stepCount`·`cadenceSamples`·`heartRateSamples(WATCH_LIVE)` 저장. 001 계약 1.1.0의 `cadenceValid` 필드 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T051 [US2] 달리기 화면에 현재 케이던스와 휴대폰+워치일 때 심박 표시, 케이던스 없음 상태 표시 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)

**Checkpoint**: 케이던스 시계열과 무효 표시가 기록돼 008·메트로놈 입력이 준비된다.

---

## Phase 5: User Story 3 - 구간과 페이스를 음성으로 듣는다 (Priority: P1)

**Goal**: 1km 구간 안내, 느림·범위·빠름 게이지, 상태별 페이스 문구를 반복 간격 규칙과 001 코치 규칙에 맞게 재생하고 음악 소리를 잠깐 낮춘다.

**Independent Test**: 목표 7:00~7:30 샘플로 `SPRINT_THEN_EASY`, `SWAY_1MIN`, 빠름→범위 안 스트림을 재생해 상태별 문구가 순서대로 나오고 발화 수와 `voiceLogs` 수가 같으며 코치 규칙 위반이 0건이면 통과.

### Tests for User Story 3

- [ ] T052 [P] [US3] `PaceCoach` 테스트: 첫 1km FAST 확정 시 `pace.first_km` 1회, FAST 10초 → `pace.fast`, 범위 밖→IN_RANGE 10초 → `pace.in_range`, `SWAY_1MIN` → `pace.sway`, FAST 90초 유지 시 60초 간격 2회, SLOW는 음성 없음, `paceCues`에 없는 안내·목표 페이스 null이면 요청 0건, 상태 확정 후 같은 tick에 요청 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/PaceCoachTest.kt)
- [ ] T053 [P] [US3] 음성 연동 테스트: 1km 경계에서 `split.km` 한 문장, FR-039 기준 충족 때 `goal.completed` 1회, 거리 1km 미만에서 008 OVERLOAD 요청이 `pace.first_km_overload`로 바뀌고 `triggerSignalId` 유지, 007·008·006 요청을 같은 tick에 넣으면 전환 → 008 → 페이스 순서 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceIntegrationTest.kt)
- [ ] T054 [P] [US3] 문구 규칙 테스트: 006 phraseKey 전체를 숫자 인자 조합까지 `CoachPhraseRuleChecker`로 검사해 위반 0건 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/TrackingPhraseRuleTest.kt)

### Implementation for User Story 3

- [ ] T055 [P] [US3] 006 문구 키 추가: `tracking.location_lost`, `pace.first_km`, `pace.first_km_overload`, `pace.fast`, `pace.in_range`, `pace.sway`, `split.km`, `goal.completed`, `cadence.unavailable`, `wind.headwind`, `battery.low` (shared/coach/coach-rules.json)
- [ ] T056 [P] [US3] `PaceCoach`: 매초 SLOW·IN_RANGE·FAST 분류, 10초 확정, 처음 1km·흔들림(최근 60초 10초 평균 최댓값−최솟값 ≥ 범위 폭) 판정, phraseKey별 60초 반복 금지, 상태를 `paceCoachState`로 직렬화 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/PaceCoach.kt)
- [ ] T057 [US3] 엔진에 `PaceCoach`·1km 구간 안내·목표 달성 안내 연결, 정책의 `targetPace`·`paceCues`·`disableCues` 반영, `PaceStateConfirmed` 이벤트 발행 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T058 [US3] 큐에 처음 1km 과강도 대체 규칙 추가: 거리 1km 미만 + `source=FATIGUE` OVERLOAD 요청을 `pace.first_km_overload`로 바꿔 한 번 재생하고 원래 ticket에 결과 반환 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueue.kt)
- [ ] T059 [US3] `TtsVoiceOutput` 오디오 처리: 발화마다 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`·`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, `onDone`에서 포커스 반환, `MODE_IN_CALL`·포커스 실패면 `Skipped(IN_CALL/FOCUS_DENIED)`, 이어폰 없으면 스피커 재생 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/TtsVoiceOutput.kt)
- [ ] T060 [P] [US3] 음성 안내 켜기·끄기 DataStore(`voiceGuidanceEnabled`, 기본 true)와 설정 토글, 꺼져 있으면 `Skipped(VOICE_DISABLED)` (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/settings/VoiceGuidanceSettings.kt)
- [ ] T061 [P] [US3] `PaceGauge` 컴포저블(느림·목표 범위·빠름)과 달리기 화면 배치, 목표 페이스가 없으면 숨김 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/PaceGauge.kt)

**Checkpoint**: P1 Story 세 개가 모두 동작한다. 003·007·008이 실제 엔진과 음성 큐에 붙을 수 있다.

---

## Phase 6: User Story 4 - 메트로놈 비트에 발을 맞춘다 (Priority: P2)

**Goal**: 평소 케이던스로 메트로놈을 켜고 끄며, 음성 안내 동안 비트를 낮추고, 008 케이던스 하락 요청을 처리한다.

**Independent Test**: 최근 기록이 있는 샘플 사용자는 중앙값, 기록이 없거나 출처가 다른 기록만 있으면 170SPM으로 비트가 나고, 음성 중 gain이 0.3으로 내려가면 통과.

### Tests for User Story 4

- [ ] T062 [P] [US4] `MetronomeTarget` 테스트: 첫 측정 + 최근 5회 같은 출처·`cadenceValid=true` 기록의 중앙값의 중앙값, 기록 없음 170, 출처 다른 기록만 170, 120~220 자르기 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MetronomeTargetTest.kt)
- [ ] T063 [P] [US4] 메트로놈 테스트: 170SPM 비트 간격 352.9ms를 프레임 단위로 계산해 1시간 누적 드리프트 0, `requestOn` 결과 `TurnedOn`/`AlreadyOn`/`SuggestedOnly`(사용자가 끈 경우), TTS 시작·끝에 gain 0.3↔1.0 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/MetronomePlayerTest.kt)

### Implementation for User Story 4

- [ ] T064 [P] [US4] `MetronomeTarget`: 001 `runs`의 `cadenceSamples`·`cadenceValid`·`mode`로 목표 SPM 계산 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MetronomeTarget.kt)
- [ ] T065 [US4] `MetronomePlayer`: `AudioTrack` `MODE_STREAM` 48kHz mono PCM16 `PERFORMANCE_MODE_LOW_LATENCY`, 전용 스레드가 클릭·무음을 프레임 단위로 기록, `USAGE_ASSISTANCE_SONIFICATION`, 오디오 포커스 없음 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/MetronomePlayer.kt)
- [ ] T066 [US4] `MetronomeRequests` 구현과 `setMetronome`(끄면 `userTurnedOff=true`), TTS 진행 중 gain 낮추기 연결, `RunSession.metronome` 중간 저장 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/MetronomeController.kt)
- [ ] T067 [US4] 달리기 화면 메트로놈 켜기·끄기 버튼과 목표 SPM 표시, `SuggestedOnly`일 때 켜기 제안 카드 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)

**Checkpoint**: 메트로놈이 단독으로 동작하고 008 요청을 받을 수 있다.

---

## Phase 7: User Story 5 - 멈추면 자동으로 일시정지된다 (Priority: P2)

**Goal**: 자동 일시정지 켜짐이면 멈춤·재개를 자동 처리하고, 꺼짐이면 타이머는 계속 가되 멈춘 구간을 `STOPPED_EXCLUDED`로 남긴다.

**Independent Test**: `SIGNAL_WAIT_30S`를 켜짐/꺼짐으로 재생해 각각 `Pause(AUTO)` 1개·이동 시간 30초 감소·신호음 2회 / 경과 시간 계속·`STOPPED_EXCLUDED` 1개면 통과.

### Tests for User Story 5

- [ ] T068 [P] [US5] 엔진 자동 일시정지 테스트: `SIGNAL_WAIT_30S` 켜짐/꺼짐 결과, 걷기 4km/h 2분 일시정지 0회, 연속 구간이 멈춤에서 끊김, 일시정지 30분(fake clock) 뒤 종료 묻는 알림 1회, 003 측정은 설정과 관계없이 멈춤 지속 시간을 `EngineTick`으로 전달 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineAutoPauseTest.kt)

### Implementation for User Story 5

- [ ] T069 [P] [US5] 멈춤·재개 신호음: 80ms 클릭 정적 버퍼 `AudioTrack`, 음악 소리를 낮추지 않고 로그에 남기지 않음 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/PauseTonePlayer.kt)
- [ ] T070 [US5] 엔진에 `MotionDetector` 결과 연결: 켜짐이면 `PAUSED(AUTO)`·이동 시간·정책 타이머 정지, 꺼짐이면 `stopped` 플래그와 `STOPPED_EXCLUDED` 구간, `autoPauseEnabled`는 시작 때 005 값 복사 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [ ] T071 [US5] 일시정지 30분 지속 시 "달리기를 끝낼까요?" 알림 1회(`warnings.pauseLong`) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunNotification.kt)

**Checkpoint**: 자동 일시정지와 판정 제외 구간이 기록돼 008·009가 같은 멈춤 기준을 쓴다.

---

## Phase 8: User Story 6 - 맞바람 구간을 미리 듣는다 (Priority: P3)

**Goal**: 005가 받아 둔 풍향·풍속과 진행 방향을 비교해 강한 맞바람이면 한 번 안내하고 구간을 기록한다. 판정 범위는 바꾸지 않는다.

**Independent Test**: `WEST_WIND_6MPS`로 서쪽 100m 진행 시 안내 1회와 `HEADWIND` 구간, 동쪽이면 안내 없음·구간 닫힘, 날씨 없음이면 계산 안 하면 통과.

### Tests for User Story 6

- [ ] T072 [P] [US6] `HeadwindDetector` 테스트: 서풍 6m/s·서쪽 100m 진행이면 맞바람, 동쪽 전환 시 구간 닫힘, 4분 지속 시 3분 안 반복 없음·3분 뒤 1회, 날씨 빈 기록은 계산 안 함, 마지막 50m 이상 잔여 포함 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/HeadwindDetectorTest.kt)

### Implementation for User Story 6

- [ ] T073 [P] [US6] `HeadwindDetector`: 채택 점 100m 묶음 방위각, 직전 시간대 `WeatherHour` 풍향과 `ws·cos(windFrom − heading)` 5m/s 비교, 3분 반복 금지 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/HeadwindDetector.kt)
- [ ] T074 [US6] 엔진에 맞바람 연결: `HEADWIND` 구간(`headingDegrees`, `headwindMps`, `announced`) 저장, `wind.headwind` 요청, `HeadwindEntered/Left` 이벤트. 001 계약 1.1.0의 `segments` 필드 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)

**Checkpoint**: 모든 User Story가 독립적으로 동작한다.

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: 다른 spec과의 실제 연동, 에뮬레이터 보강 검증, quickstart 3절 실기기 현장 테스트

- [ ] T075 001 계약 1.1.0 반영 확인: tracking 영역 Room ↔ OpenAPI 매핑에 `segments`·`cadenceValid`·`completed`·`goalCompletedAt`·`trackingRuleVersion`이 들어가고, `SyncCoordinator`가 `endedAt == null`인 run의 tracking mutation을 보내지 않는지 계약 테스트 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/contract/TrackingOutputContractTest.kt)
- [ ] T076 실제 연동: 005 시작 버튼 → `RunSessionController.start`, 013 `WatchLiveDataSource` 실구현, 008 `FatigueSignal` Flow 실구현을 fake 대신 Hilt로 바인딩 (android/app/src/main/kotlin/com/learnrun/app/di/)
- [ ] T077 [P] 에뮬레이터 보강 검증: `dumpsys deviceidle force-idle` 10분 동안 위치 점 간격 1초 유지, `dumpsys battery set level 14`로 배터리 안내 1회, 동작 권한 거절 후 시작 시 케이던스 안내 1회, 측정 안전 상한 debug 1분으로 확인 없이 종료 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/service/RunTrackingEdgeCaseTest.kt)
- [ ] T078 현장 테스트 - 트랙 거리: 400m 트랙 5바퀴를 화면 끄고 주머니에 넣어 Galaxy·Pixel 각 1회, 2,000m ±3%와 1km split 2개 확인 후 결과 기록 (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T079 현장 테스트 - 화면 끔 장시간 달리기: 배터리 100%·최적화 제외 상태로 이어폰 음악을 켜고 60분 동안 화면을 한 번도 켜지 않고 달리기. 위치 점 최대 간격 10초 이하(신호 불량 제외), 기록 끊김 0건, `batterystats` 기준 배터리 소모 15% 이하 확인. 넘으면 정지 중 `PRIORITY_BALANCED_POWER_ACCURACY` 5초 전환 빌드로 다시 측정 (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T080 현장 테스트 - GPS 끊김: 지하보도·터널 100m 이상 통과. `SIGNAL_LOSS` 구간 생성, 거리 튐 없음, 지도 경로 끊김 확인 (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T081 [P] 현장 테스트 - 자동 일시정지·케이던스: 신호 대기 포함 도심 5km에서 대기마다 자동 일시정지, 신호 없는 5km에서 오작동 1회 이하, 동작 권한 허용 10회 중 9.5회 이상 `cadenceValid=true` (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T082 [P] 현장 테스트 - 오디오: 음악 재생 중 안내 시 음악·메트로놈 낮아졌다 복귀, 통화 중 `Skipped(IN_CALL)`·기록 계속·통화 뒤 재개, 이어폰 없으면 스피커, 170SPM 10분 녹음으로 비트 간격 ±5ms (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T083 사용자 테스트: 같은 사용자가 음성 켬/끔으로 각각 달려 범위 안 시간 비율 비교, 켬이 더 높은지 확인 (specs/006-run-tracking-coach/field-test-results.md)
- [ ] T084 [P] 출시 체크: Play Console 위치 foreground service 사용 신고(용도 설명·영상) 준비 항목 정리 (specs/006-run-tracking-coach/field-test-results.md)

---

## Dependencies & Execution Order

### Phase 의존성

- **001 선행**: 001 Setup·Foundational이 끝나야 Phase 1을 시작한다. `RunRepository.start/appendTracking/finish`, Room `runs` 하위 표, outbox·`SyncCoordinator`, `CoachPhraseRuleChecker`, `core/fixtures` 샘플(`MAINTENANCE`, `FIRST_VALID`)이 필요하다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나면 003·007·008도 `FakeRunEngine`으로 병렬 진행할 수 있다.
- **US1(3)** 이 엔진·서비스를 만들므로 US2~US6은 US1 뒤에 시작한다. US2~US6끼리는 대부분 `RunEngine.kt`를 같이 고쳐서, 엔진 연결 task(T049·T050·T057·T070·T074)는 순서대로 하고 domain 규칙·테스트 task는 병렬로 먼저 해 둔다.
- **Polish(9)** 는 원하는 Story가 끝난 뒤. 현장 테스트 T078~T083은 해당 Story(US1·US2·US3·US4·US5) 완료가 조건이다.

### 001 계약 1.1.0 요청 (contracts/run-record-output.md)

- `Tracking.segments`(`TrackSegment`), `cadenceValid`, `completed`, `goalCompletedAt`, `trackingRuleVersion` 선택 필드: T034, T050, T074, T075
- `trackingEndReason` 코드 목록(USER·GOAL·SAFETY_LIMIT·STOP·APP_EXIT·PERMISSION_REVOKED·LOCATION_OFF·START_FAILED): T034
- `SyncCoordinator`가 진행 중 run의 tracking mutation을 보류하는 규칙: T034, T075
- 001에 반영되기 전에는 Room 로컬 저장까지만 하고 서버 매핑·계약 테스트(T075)는 001 1.1.0 머지 뒤 진행한다.

### 다른 spec 연동

- 005: 시작 화면·자동 일시정지 설정·날씨 값. 그 전에는 T043 debug 시작으로 검증. 실제 연결은 T076.
- 013: `WatchLiveDataSource`. 그 전에는 fake Flow(T049). 실제 연결은 T076.
- 008: `FatigueSignal` Flow와 음성·메트로놈 요청. 그 전에는 테스트에서 fake 주입(T053, T063). 실제 연결은 T076.
- 003·007: `RunPolicy` 구현은 각 spec이 한다. 006은 `FakeRunEngine`(T010)과 정책 호출부(T033)를 제공한다.
- 009: 종료 뒤 결과 화면 경로(T043).

### Story 안 순서

- 테스트 → domain 규칙 → source·audio adapter → 엔진 연결 → 화면 순서
- 같은 파일(`RunEngine.kt`, `RunScreen.kt`, `RunTrackingService.kt`)을 고치는 task는 병렬로 하지 않는다.

---

## Parallel Example: User Story 1

```text
# 테스트를 먼저 같이 작성
T022 LocationFilterTest
T023 SplitAndGapCalculatorTest
T024 ContinuousAndCompletionTest
T025 RunEngineTest
T026 RunRecoveryTest

# 서로 다른 파일의 규칙·adapter를 같이 구현
T027 LocationFilter.kt
T028 SplitCalculator.kt, GapCalculator.kt
T029 ContinuousMovingTracker.kt, CompletionEvaluator.kt
T030 FusedLocationSource.kt
T031 BarometerSource.kt
```

## Parallel Example: Foundational

```text
T004 TrackingRuleConfig.kt
T005 RunSessionState.kt
T006 RunPolicy.kt
T007 RunSession.kt
T008 VoiceGuidance.kt
T009 TrackReplaySource.kt
T010 FakeRunEngine.kt
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1: 화면 끔 기록·종료·복구
3. 멈추고 검증: `TRACK_400M_5LAPS` 재생, instrumentation T044, 가능하면 현장 테스트 T078·T079를 먼저 돌려 기록 안정성을 확인한다.

### 점진 추가

1. US2 케이던스 → US3 음성 안내(여기까지 P1, 003·007·008 실제 연동 가능)
2. US4 메트로놈, US5 자동 일시정지(P2)
3. US6 맞바람(P3)
4. Polish: 001 1.1.0 계약 반영, 실제 연동, 현장 테스트

### 여러 명이 나눌 때

- Foundational 뒤 한 명은 US1 엔진·서비스, 다른 사람은 domain 규칙(T045·T047·T052·T056·T062·T064·T072·T073)과 테스트를 먼저 만든다. 엔진 연결은 US1이 끝난 뒤 순서대로 붙인다.
