Epic: S15P31E104-134

# Tasks: 러닝 중 — 기록·페이스 코칭·메트로놈

**Input**: `specs/006-run-tracking-coach/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, Room `runs`와 하위 표, `RunRepository`, outbox, `CoachPhraseRuleChecker`·`PhraseRegistry`, `core/fixtures` 샘플). 001 계약 1.1.0에서 쓰는 필드는 아래 Dependencies 절에 모았다.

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

## Phase 1: Setup (S15P31E104-153)

**Purpose**: `feature/tracking` 모듈과 위치 foreground service 선언. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [x] T001 version catalog에 `play-services-location`, `androidx.lifecycle:lifecycle-service` 추가 (android/gradle/libs.versions.toml)
- [x] T002 `feature/tracking` 모듈 생성과 `settings.gradle.kts` 등록, `core/domain`·`core/data`·`core/designsystem` 의존 추가 (android/feature/tracking/build.gradle.kts, android/settings.gradle.kts)
- [x] T003 매니페스트에 `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `ACTIVITY_RECOGNITION`, `WAKE_LOCK` 권한과 `RunTrackingService`(`foregroundServiceType="location"`) 선언. `ACCESS_BACKGROUND_LOCATION`은 넣지 않는다 (android/feature/tracking/src/main/AndroidManifest.xml)

---

## Phase 2: Foundational (S15P31E104-154)

**Purpose**: 모든 User Story와 003·007·008·013이 기다리는 공개 인터페이스, 규칙 설정, 로컬 저장, 공통 감지기, 음성 큐, 문구 키, fake 구현

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [x] T004 [P] 초안 값 묶음 `TrackingRuleConfig`(버전 `tracking-1`): 정확도 20m, 속도 상한 10m/s, 자동 일시정지 1.5km/h·5초/3km/h·3초, 중간 저장 10초, 페이스 판정 10초, 반복 60초, 케이던스 120~220·30%, 메트로놈 170, GAP 경사 ±0.25·수평 30m, 맞바람 100m·5m/s·3분, 배터리 15%, 일시정지 방치 알림 30분·자동 종료 60분, 밀린 페이스 상태 안내 7초, 측정 공백 20초 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingRuleConfig.kt)
- [x] T005 [P] 상태 타입 `RunSessionSnapshot`, `RunEvent`, `RunSample`, `LiveGap`, `Remaining`, `PauseKind`, `PaceState`, `TrackSegmentKind`(001 계약 1.1.0의 `SIGNAL_LOST`·`STOPPED_EXCLUDED`·`HEADWIND`·`APP_GAP`), `TrackingEndReason`(USER·GOAL·SAFETY_LIMIT·STOP·APP_EXIT·PERMISSION_REVOKED·LOCATION_OFF·START_FAILED) 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSessionState.kt)
- [x] T006 [P] `RunPolicy` 확장점(`initialRecord`·`initialState`·`onTick`·`onEvent`·`onExternalSignal`·`finalize`)과 `RecordSupplement`·`PolicyInput`·`PolicyState`·`PolicyDecision`(targetPace, paceCues, voice, finish, suggestFinish, view, wakeAtMovingMs, disableCues, state)·`PolicyResult`·`EngineTick` 타입 정의. 신호 타입은 001 `FatigueSignal`을 그대로 쓴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunPolicy.kt)
- [x] T007 [P] `RunSessionReader`(snapshot·events·samples)와 `RunSessionController`(start·pause·resume·finish·setMetronome·recover·observeRecovery), `RunStartRequest`, `RecoveryPrompt` 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSession.kt)
- [x] T008 [P] `VoiceGuidance`·`MetronomeRequests` 인터페이스와 `GuidanceRequest`·`GuidanceTicket`·`GuidanceResult`(Spoken·Skipped 사유 8종)·`MetronomeOutcome`·`MetronomeState` 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/VoiceGuidance.kt)
- [x] T009 [P] 재생 스트림 `TRACK_400M_5LAPS`, `TUNNEL_60S`, `SIGNAL_WAIT_30S`, `WEST_WIND_6MPS`, `SPRINT_THEN_EASY`, `SWAY_1MIN`, `CADENCE_LOW_40PCT`, `HILL_5PCT_1KM`, 6시간 생성 스트림 `LONG_RUN_6H`와 fake clock을 주는 `TrackReplaySource` 작성 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/TrackReplaySource.kt)
- [x] T010 [P] 003·007·008 독립 검증용 `FakeRunEngine`: `RunSessionReader`·`VoiceGuidance`·`MetronomeRequests` fake, 1초 tick과 `wakeAtMovingMs` 예약 tick, 일시정지 중 이동 시간 정지, `liveGap`·`policyTag`가 채워진 1Hz `RunSample`을 fake clock으로 재현 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/FakeRunEngine.kt)
- [x] T011 Room 엔티티 `RunSessionEntity`(`run_sessions`, 로컬 전용)와 `RunSessionDao` 작성. 구간은 001 1.1.0 `run_segments` 표에 쓴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunSessionDao.kt)
- [x] T012 001 Room database에 `run_sessions` 엔티티 등록과 migration 추가, 진행 중 세션 1개 제약 확인 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/)
- [x] T013 [P] 중간 저장 테스트: 추가분만 쓰는지, seq 중복 없음, 한 트랜잭션 실패 시 전부 롤백, 1회 쓰기 p95 50ms 이하 (android/core/data/src/test/kotlin/com/learnrun/core/data/tracking/RunCheckpointWriterTest.kt)
- [x] T014 `RunCheckpointWriter`: 지난 저장 뒤 추가된 경로 점·케이던스·심박·일시정지·구간·음성 로그와 `run_sessions` 상태를 `RunRepository.appendTracking`과 한 Room 트랜잭션으로 저장 (android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunCheckpointWriter.kt)
- [x] T015 [P] `MotionDetector` 테스트: 속도 3점 중앙값 1.5km/h 미만 5초 멈춤, 3km/h 3초 재개, 최근 5초 3보 이상이면 멈춤 아님, 걷기 4km/h 2분 멈춤 0회, 멈춤 지속 시간 누적 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MotionDetectorTest.kt)
- [x] T016 `MotionDetector` 구현: 멈춤·재개 판정과 멈춤 지속 시간을 내놓고 자동 일시정지 켜짐/꺼짐 처리는 호출하는 쪽에 맡긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MotionDetector.kt)
- [x] T017 [P] 음성 큐 테스트: 우선순위 0~4 순서, 같은 우선순위는 도착 순, INTERVAL만 `interruptLower` 허용, 페이스 상태 안내 7초 초과 `EXPIRED`·재생 직전 `isStillValid=false`면 `STALE`로 폐기, `split.km`은 버리지 않고 `refreshArgs` 값으로 재생, 007·008 요청은 006의 7초·재확인 규칙을 적용하지 않고 요청에 담긴 `expiresAfterMs`만 따름(null이면 만료 없음), `dedupeKey` 교체, 없는 phraseKey `UNKNOWN_PHRASE`, 세션 없음 `NO_SESSION`, `Spoken`만 로그 기록 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueueTest.kt)
- [x] T018 `VoiceGuidanceQueue`: 한 번에 한 문장, 우선순위·만료(null이면 없음)·재생 직전 `isStillValid`·`refreshArgs`·끊기 규칙, `GuidanceResult` 발행, `Spoken`을 001 `voiceLogs`용 버퍼에 추가 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueue.kt)
- [x] T019 `TtsVoiceOutput` 기본: 서비스 시작 때 TTS 초기화, `Locale.KOREAN` 확인, 없으면 `TTS_UNAVAILABLE`과 화면 1회 안내, `UtteranceProgressListener`로 시작·끝 통지 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/TtsVoiceOutput.kt)
- [x] T020 `ActiveRunSessionHolder`(@Singleton `StateFlow<RunSessionSnapshot?>`, `SharedFlow<RunEvent>` replay 0, `SharedFlow<RunSample>` buffer 120·넘치면 `SamplesDropped`) 작성 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/ActiveRunSessionHolder.kt)
- [x] T021 Hilt 모듈: `RunSessionReader`·`RunSessionController`·`VoiceGuidance`·`MetronomeRequests` 바인딩, `Map<RunPolicyKey, RunPolicy>` 선언과 `STAGE` 기본 정책 `@IntoMap` 등록, 008 `SharedFlow<FatigueSignal>` 주입 자리(008 구현 전에는 빈 Flow) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/di/TrackingModule.kt)
- [x] T022 [P] 문구 규칙 테스트: 006 phraseKey 전체를 숫자 인자 조합까지 `CoachPhraseRuleChecker`로 검사해 위반 0건, `PhraseRegistry`에 모두 등록됐는지 확인 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/TrackingPhraseRuleTest.kt)
- [x] T023 006 문구 키를 001 `PhraseRegistry`로 등록: `tracking.location_lost`, `pace.first_km`, `pace.first_km_overload`, `pace.fast`, `pace.in_range`, `pace.sway`, `split.km`, `goal.completed`, `cadence.unavailable`, `wind.headwind`, `battery.low`. `TrackingPhrases`를 `PhraseSource`로 만들고 `CoachPhraseSources.ALL`에 더해 `checkCoachPhrases` 검사 대상에 넣는다. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingPhrases.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/CoachPhraseSources.kt)

**Checkpoint**: 인터페이스·fake·문구 키가 준비돼 003·007·008이 006 엔진 없이 작업을 시작할 수 있다.

---

## Phase 3: User Story 1 - 화면이 꺼져도 러닝이 기록된다 (Priority: P1) 🎯 MVP (S15P31E104-155)

**Goal**: 시작 버튼부터 종료까지 화면이 꺼져도 위치·시간이 끊김 없이 기록되고, 종료하면 001 `RunRecord` tracking 영역이 확정돼 009로 넘어간다. 멈춤 감지와 1Hz 샘플(`liveGap` 포함)이 이 단계부터 나온다. 앱이 죽어도 이어 달리기와 003 측정 20초 규칙이 동작한다.

**Independent Test**: debug 메뉴 "샘플 목표로 시작"(005 없이)으로 `TRACK_400M_5LAPS`를 화면 끈 채 재생해 거리 2,000m ±3%, 1km split 2개, 경로·시간·거리가 저장되면 통과.

### Tests for User Story 1

- [x] T024 [P] [US1] `LocationFilter` 테스트: `TRACK_400M_5LAPS` 거리 2,000m ±3%, `TUNNEL_60S`에서 `SIGNAL_LOST` 1개·그 사이 거리 0, 시간 역전·10m/s 초과 점 버림, 정확도 20m 초과 점은 저장하되 거리 제외 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/LocationFilterTest.kt)
- [x] T025 [P] [US1] `SplitCalculator`·`GapCalculator` 테스트: 1km 경계 선형 보간, 마지막 잔여 구간, Minetti 식 평지 값 일치, 경사 ±0.25 자르기, 수평 30m 미만이면 경사 계산 안 함, `HILL_5PCT_1KM`에서 `LiveGap`이 매초 나오고 같은 구간 split GAP와 같은 식, 고도 없으면 `liveGap=null`·`gapSplits=[]` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/gap/SplitAndGapCalculatorTest.kt)
- [x] T026 [P] [US1] `ContinuousMovingTracker`·`CompletionEvaluator` 테스트: 20분 목표에 10분·휴식 5분·10분이면 최대 10분·미달, 25분 연속 뒤 휴식에도 달성 유지, 5km 축 5.01km 완료, 거리 축·측정·인터벌은 `maxContinuousMovingMs=null`, `SIGNAL_LOST`는 연속 구간을 끊지 않음, 일반 러닝 `APP_GAP`은 연속 구간을 끊음, 측정 20초 이하 `APP_GAP`은 끊지 않지만 공백 시간은 연속 시간에 더하지 않음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/ContinuousAndCompletionTest.kt)
- [x] T027 [P] [US1] `RunEngine` 테스트(fake clock·fake 위치): 기기 시각 +9시간 변경에도 경과 시간·점 순서 불변, 수동 일시정지 `Pause(MANUAL)`, 남은 시간(연속 구간 기준, 달성 뒤 0)·남은 거리, `goalCompletedAt` 한 번만 기록, `SIGNAL_WAIT_30S`에서 `stopped` 플래그·`STOPPED_EXCLUDED` 구간 1개·`EngineTick` 멈춤 지속 시간 전달(003 측정 정책에도 같은 값), `RunSample`의 `liveGap`·`excludedReason`·`policyTag` 채움, 008 fake `SharedFlow<FatigueSignal>` 값이 `onExternalSignal`로 전달, 위치 서비스 꺼짐 시 `LOCATION_OFF` 종료, fake ASSESSMENT 정책의 `finish` 결정으로 확인 없이 종료 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineTest.kt)
- [x] T028 [P] [US1] `RunRecovery` 테스트: 일반 러닝은 공백 길이와 관계없이 묻기, 측정 공백 15초는 이어서 측정·35초는 묻지 않고 `APP_EXIT`, 공백은 `APP_GAP` 구간으로 남고 이동 시간·거리에 들어가지 않음, 위치 권한 없음 `PERMISSION_REVOKED`, 24시간 무응답 `APP_EXIT`, boot count가 바뀌면 wall clock으로 공백 계산, 이어 가도 같은 runId·시작 조건 불변 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunRecoveryTest.kt)
- [x] T029 [P] [US1] 시작 저장 테스트: fake INTERVAL 정책의 `initialRecord`가 돌려준 `RecordSupplement`가 run 생성과 같은 Room 트랜잭션에 저장, 보충 저장이 실패하면 run도 남지 않음, 정책이 null을 주면 run만 저장 (android/core/data/src/test/kotlin/com/learnrun/core/data/tracking/RunStartWriterTest.kt)
- [x] T030 [P] [US1] 종료 저장 실패 테스트(FR-004): `RunRepository.finish`가 실패하면 `run_sessions` 행이 FINISHING으로 남고 재시도, 앱을 다시 열면 `RunRecovery`가 묻지 않고 확정을 다시 시도, 재시도해도 outbox tracking mutation은 1건 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunFinishRetryTest.kt)

### Implementation for User Story 1

- [x] T031 [P] [US1] `LocationFilter`: 정확도·속도·시간 역전 게이트, 제자리 흔들림 억제, `SIGNAL_LOST` 구간 열기(10초)·닫기(좋은 점 3개) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LocationFilter.kt)
- [x] T032 [P] [US1] `SplitCalculator`와 `GapCalculator`(Minetti, 경사 ±0.25, 수평 30m 평활, 기압 고도 우선) 작성. `GapCalculator`는 006 소유 단일 계산식으로 공개하고, 달리는 중 `LiveGap`과 종료 때 잠정 `gapSplits`를 같은 식으로 낸다. 009는 DEM 고도로 같은 함수를 불러 확정값을 쓴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/SplitCalculator.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/gap/GapCalculator.kt)
- [x] T033 [P] [US1] `ContinuousMovingTracker`(수동·자동 일시정지·`STOPPED_EXCLUDED`·일반 러닝 `APP_GAP`에서 구간 종료, 측정 20초 이하 공백은 이어 세되 공백 시간 제외)와 `CompletionEvaluator`(시간 축·거리 축 완료, 인터벌·측정은 정책에 위임) 작성 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/ContinuousMovingTracker.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/CompletionEvaluator.kt)
- [x] T034 [P] [US1] `FusedLocationSource`: `PRIORITY_HIGH_ACCURACY` 1초·`maxUpdateDelay 0`, 호출 쪽이 넘긴 looper, `LocationAvailability`와 `PROVIDERS_CHANGED_ACTION`으로 위치 꺼짐 감지. 005 날씨 위치 조회와 같이 쓰도록 `core/data`에 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/location/FusedLocationSource.kt)
- [x] T035 [P] [US1] `BarometerSource`: `TYPE_PRESSURE`가 있으면 시작 GNSS 고도 기준 상대 고도 제공 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/source/BarometerSource.kt)
- [x] T036 [US1] `RunEngine` 계산부: `elapsedRealtimeNanos` 기준 시간, 거리·이동 시간·현재 페이스(Doppler 5초 EMA)·평균 페이스, 상태 전이(PREPARING→RUNNING→PAUSED→FINISHING), 남은 시간·거리, 1초 snapshot 갱신, 1Hz `RunSample`(`liveGap`, `excluded`, `excludedReason`, `policyTag`) 발행 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T037 [US1] 엔진에 `MotionDetector` 연결: 멈춤이면 `stopped` 플래그와 `STOPPED_EXCLUDED` 구간 열기·닫기, 멈춤 지속 시간을 `EngineTick`에 담아 정책에 전달(003 20초 멈춤 판정 입력), `StoppedExcludedStarted/Ended` 이벤트. 자동 일시정지 켜짐 처리는 스토리 5에서 붙인다 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T038 [US1] `RunEngine` 정책 연결: `RunPolicy` onTick·onEvent·finalize 호출, `wakeAtMovingMs` 예약 tick, 008이 공개한 `SharedFlow<FatigueSignal>`을 구독해 `onExternalSignal`로 전달, `disableCues`·`suggestFinish`·`finish` 처리, 10초·사건 시 `RunCheckpointWriter` 호출 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T039 [US1] 종료 확정: `RunRepository.finish`로 tracking 영역(`endedAt`, splits, 잠정 gapSplits, pauses, segments, `completed`, `goalCompletedAt`, `trackingEndReason`, `trackingRuleVersion`)을 쓰고 outbox 1건과 `requestSync(RUN_FINISHED)`. 저장이 실패하면 `run_sessions`를 FINISHING으로 남기고 재시도한다. 001 계약 1.1.0의 `segments`·`completed`·`goalCompletedAt`·`trackingRuleVersion` 필드와 `trackingEndReason` 코드 목록 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T040 [US1] `RunSessionController` 구현: `StageRepository.prepareStart` → `RunStartWriter`가 `RunRepository.start`(runId·시작 조건 고정)와 `RunPolicy.initialRecord(start)` 결과를 한 Room 트랜잭션으로 저장 → FGS 시작, 진행 중 run이 있으면 `Validation`, FGS 시작 실패 시 `START_FAILED`·거리 0으로 닫기 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunSessionControllerImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunStartWriter.kt)
- [x] T041 [US1] `RunTrackingService`: `LifecycleService`, `ServiceCompat.startForeground(FOREGROUND_SERVICE_TYPE_LOCATION)`, `PARTIAL_WAKE_LOCK` 획득·해제, `START_NOT_STICKY`, 위치 콜백 전용 `HandlerThread`, 엔진 수명 관리 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunTrackingService.kt)
- [x] T042 [US1] `RunNotification`: `IMPORTANCE_LOW` 채널 "러닝 기록", `setUsesChronometer`, 거리 10초 갱신, 일시정지·재개·"종료" action. "종료"는 실수 방지를 위해 러닝 화면을 열고 종료 버튼 길게 누르기를 안내한다. 알림 권한 없으면 시작 때 1회 안내 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunNotification.kt)
- [x] T043 [US1] 위치 꺼짐·배터리 처리: 위치 꺼지면 기록 멈춤·`tracking.location_lost` 요청·`LOCATION_OFF` 저장, `ACTION_BATTERY_CHANGED`로 15% 미만 첫 진입 때 `battery.low` 1회 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunTrackingService.kt)
- [x] T044 [US1] `RunRecovery`: 앱 실행 때 `run_sessions`의 RUNNING·PAUSED·FINISHING 행 확인, 공백 계산, 측정 20초 규칙, `APP_GAP` 구간 추가(이동 시간·거리 제외), FINISHING 행은 묻지 않고 종료 확정 재시도, `observeRecovery`·`recover` 처리 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunRecovery.kt)
- [x] T045 [P] [US1] Compose UI 테스트: 시간 축은 남은 시간, 거리 축은 남은 거리를 가장 크게, 현재·평균 페이스·케이던스 표시, 종료 짧게 누르면 무시·1.5초 누르면 종료, "이어서 달릴까요?" 응답 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/ui/RunScreenTest.kt → 에뮬레이터 없이 돌리려고 Robolectric `src/test/.../ui/RunScreenTest.kt`에 둠)
- [x] T046 [US1] `RunViewModel`: snapshot 구독, 일시정지·재개·종료·복구 명령, 종료 뒤 009 결과 화면 이동 이벤트 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunViewModel.kt)
- [x] T047 [US1] `RunScreen`: 큰 숫자 영역(달린 거리 + 남은 시간/거리), 보조 지표(현재·평균 페이스, 케이던스, 심박 자리), `stopped`·`signalLost` 표시, 1.5초 진행 링 종료 버튼, 정책 화면 slot(`policyView`), 복구 다이얼로그 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)
- [x] T048 [US1] debug 메뉴 "샘플 목표로 시작"(`MAINTENANCE` 25분, 거리 축 5km, `FIRST_VALID` 측정)과 러닝 화면 → 009 결과 화면 route 연결 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/SampleRunStarter.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T049 [US1] instrumentation 테스트: GPX 재생 + 화면 끔 10분 뒤 알림 유지·기록 연속, 알림 일시정지·재개 action, 알림 "종료" action이 러닝 화면을 열고 바로 끝내지 않음, `am force-stop` 뒤 복구 시 잃은 기록 10초 이내·같은 runId, 측정 모드 공백 15초/35초, 위치 권한 회수·위치 끔 종료 사유 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/service/RunTrackingServiceTest.kt) — 완료(2026-10-27, API 35 에뮬레이터 fakeDebug): 앱 Hilt 그래프와 계정 DB가 필요해 `android/app/src/androidTest/kotlin/com/learnrun/app/tracking/RunTrackingServiceTest.kt`로 옮겼다. 계정 DB는 `TrackingEntryPoint`로 직접 열고, 위치는 GPX 대신 `LONG_RUN_6H` 재생 점을 debug 015 입력 전환 지점에 1초마다 넣었다. 화면 끔 10분: 알림 계속 유지, 점 595개·최대 간격 1.0초. 알림 일시정지·재개 action 동작. 알림 "종료"는 MainActivity를 열고 run은 RUNNING 유지(debug 빌드에서 샘플 주입 화면이 열리던 버그를 S15P31E104-275로 고쳤다). 위치 끔은 LOCATION_OFF로 종료. 프로세스를 죽이는 시나리오는 instrumentation도 같이 죽어서 테스트 KDoc의 `am instrument` 두 단계로 돌렸다: `am force-stop` 뒤 같은 runId로 이어 달리기 질문, 잃은 기록 0초, 이어 가면 APP_GAP 구간. 측정 중 공백 15.3초는 질문, 35초는 묻지 않고 APP_EXIT. 위치 권한 회수(`pm reset-permissions`)는 다시 열 때 PERMISSION_REVOKED (S15P31E104-270)
- [x] T185 [US1] 제자리 흔들기 테스트를 먼저 쓴다: 2분 달린 뒤 3분 서 있고 걸음만 2보/초로 늘며 위치는 정확도 안에서 흔들리고 Doppler 속도는 1km/h 미만이면 멈춤으로 판정되고 그동안 거리·이동 시간이 늘지 않으며 현재 페이스가 없다. 1~1.5km/h로 걸음과 함께 아주 천천히 걸으면 멈춤이 아니다. 속도 정확도가 1m/s를 넘는 점은 현재 페이스 평균과 멈춤 판정에 쓰지 않는다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MotionDetectorTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/LocationFilterTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineStationaryShakeTest.kt) (T015·T024 변경) (S15P31E104-427)
- [x] T186 [US1] `MotionDetector` 걷기 보호는 속도 3점 중앙값이 1km/h 이상일 때만 적용한다. 그보다 느리면 걸음이 있어도 멈춤으로 센다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MotionDetector.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingRuleConfig.kt) (T016 변경) (S15P31E104-427)
- [x] T187 [US1] `LocationFilter` 제자리 흔들림 억제를 멈춤 상태뿐 아니라 Doppler 속도가 1.5km/h 미만일 때도 적용한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LocationFilter.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt) (T031 변경) (S15P31E104-427)
- [x] T188 [US1] `LocationFix`에 속도 정확도를 더하고 `FusedLocationSource`가 `speedAccuracyMetersPerSecond`를 채운다. 엔진은 정확도가 1m/s를 넘는 속도를 현재 페이스 평균과 멈춤 판정에 쓰지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingInputs.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/location/FusedLocationSource.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt) (T034 변경) (S15P31E104-427)
- [ ] T189 [US1] 실기기 확인: 제자리 흔들기 3분, 1km/h 안팎으로 아주 천천히 걷기, 보통 달리기에서 멈춤 판정·거리·현재 페이스를 기록한다 (specs/006-run-tracking-coach/field-test-results.md) (S15P31E104-427)
- [x] T234 [US1] 흔들 때 Doppler 속도가 1~3km/h로 나오는 경우의 테스트를 먼저 쓴다(2026-11-17 실기기 보고): 위치가 5m 안에 15초 머물면 속도·걸음이 있어도 멈춤이고 시작은 기준점을 잡은 시각, 5초 넘게 머물면 확정 전에도 흔들림으로 봄, 2km/h로 실제로 걸으면 멈춤 아님, 흔들어 3km/h를 넘어도 멈춘 자리를 5m 넘게 벗어나기 전에는 재개하지 않고 재개 시각을 앞당기지 않음, 걸음이 있어도 1.5km/h 미만 5초면 멈춤. 엔진에서는 2분 달린 뒤 3분 흔들 때 속도 1.1~3.6km/h 구간마다 15초 안에 멈추고 흔들림 거리 10m 이하·이동 시간 15초 이하·멈춘 뒤 현재 페이스 없음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MotionDetectorTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineStationaryShakeTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/HoldDistanceSafetyTest.kt) (T185 변경) (S15P31E104-427)
- [x] T235 [US1] `MotionDetector`에 위치 기준점을 더한다: 위치가 5m 안에 15초 머물면 멈춤, 재개는 멈춘 자리에서 5m를 넘게 벗어나야 하고 재개 시각은 멈춘 자리 2.5m 안에 마지막으로 있던 시각보다 앞서지 않음, 5초 넘게 머물면 `holdingStill`. 걷기 보호(걸음이 있으면 멈춤 아님)를 지우고 걸음은 재개에만 쓴다. 설정 `stationaryHoldMs`·`stationaryRadiusMeters`를 더하고 `walkingMinSteps`·`walkingMinSpeedKmh`를 지우며 규칙 버전을 `tracking-5`로 올린다(시뮬레이터 시나리오·서버 QA 기록 버전 포함) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MotionDetector.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingRuleConfig.kt, android/core/simulator/src/main/resources/scenarios/, server/src/main/java/com/learnrun/admin/users/QaRunFactory.java) (T186 변경) (S15P31E104-427)
- [x] T236 [US1] `RunEngine`이 멈춤 판정에 최신 위치(정확도 20m 이하)를 넘기고, `holdingStill`이면 `LocationFilter`가 멈춤처럼 흔들린 거리를 넣지 않게 한다 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LocationFilter.kt) (T187 변경) (S15P31E104-427)
- [x] T192 [P] [US1] 여정별 연속·완료 테스트를 쓴다(FR-038·FR-039, 2026-11-06): 늘리기(EXTEND)는 최대 연속 이동 시간이 고정 시간 이상이면 완료이고 목표 거리는 완료 조건이 아님, 줄이기(REDUCE)는 달린 거리 ≥ 목표 거리이고 연속 값은 null, 버티기(HOLD) 시간은 최대 연속 이동 시간, 버티기 거리는 가장 긴 연속 구간 거리(`maxContinuousDistanceMeters`)가 고정 거리 이상일 때 완료(1.2km 이동·멈춤·0.8km 이동이면 최장 1.2km), 걷기는 연속을 끊지 않고 직접 일시정지·멈춤만 끊음, journeyKind가 없는 1.6.0 전 run은 지금 축 규칙 그대로, 측정은 null (T026 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/ContinuousAndCompletionTest.kt) (S15P31E104-478)
- [x] T193 [US1] `ContinuousMovingTracker.forRun`·`CompletionEvaluator`가 시작 조건의 `journeyKind`로 규칙을 고르게 한다. 늘리기·버티기 시간은 연속 시간을, 버티기 거리는 연속 구간 거리와 `maxContinuousDistanceMeters`·지금 구간 기준 남은 거리를 세고, `targetDistance`는 늘리기의 목표 거리(출발부터 달린 거리 기준)도 돌려준다. journeyKind가 없으면 지금 축 규칙을 쓴다. 001 T216 뒤에 한다 (T033 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/ContinuousMovingTracker.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/CompletionEvaluator.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSessionState.kt) (S15P31E104-478)
- [x] T194 [P] [US1] `RunEngine` 여정별 테스트를 쓴다(FR-002): 늘리기는 남은 시간(지금 연속 구간 기준)과 목표 거리까지 남은 거리(출발부터, 채우면 0)를 함께 내고 `goalCompletedAt`은 고정 시간을 채운 시각, 버티기 시간은 멈춤이 감지되면 남은 시간이 고정값부터 다시 셈, 버티기 거리는 남은 거리를 지금 구간 기준으로 냄, 중간 저장·강제 종료 복구 뒤 지금 연속 거리·최장 연속 거리 유지, 종료 tracking에 `maxContinuousDistanceMeters` (T027 변경) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunRecoveryTest.kt) (S15P31E104-478)
- [x] T195 [US1] `RunEngine`·`RunRecovery`에 여정별 남은 값과 연속 거리를 붙인다: snapshot에 남은 시간·남은 거리를 함께 담고, `run_sessions` 체크포인트에 지금 연속 거리·최장 연속 거리를 저장·복원하며(Room 열과 entity 필드는 001 T218이 version 24에서 만들고 여기서는 version을 올리지 않는다), 종료 확정 때 `tracking.maxContinuousDistanceMeters`를 쓴다 (T036·T039·T044 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunSessions.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunRecovery.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/tracking/RunSessionDao.kt) (S15P31E104-478)
- [x] T196 [P] [US1] 러닝 화면 여정별 UI 테스트를 쓴다(FR-002·FR-040): 늘리기 "30분 동안 3.97km"는 남은 시간과 3.97km까지 남은 거리를 같은 크기로, 줄이기는 남은 거리만, 버티기 "쉬지 않고 12분"은 남은 시간을 크게 보임. 끝내기 확인은 늘리기 도전 "N분을 한 번에 채우고 그 안에 Xkm를 달려야 승급해요"·기록 유지 "N분을 한 번에 채워야 완료돼요"와 최고 연속 이동 시간·고정 시간·지금까지 거리·목표 거리, 버티기 "N분(Xkm)을 한 번에 이어 달려야 승급해요"·"…완료돼요"와 최고 연속 값·목표, 줄이기는 연속 문구·최고 연속 칸 없이 도전만 "이번 기록 도전으로는 승급하지 않아요". 직접 일시정지 안내 문장도 같은 규칙 (T045 변경) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/RunScreenTest.kt) (S15P31E104-478)
- [x] T197 [US1] `RunScreen`·`RunCards`·`RunViewModel`을 여정 종류별 큰 숫자 영역과 끝내기 확인·일시정지 안내 문구로 바꾸고 문구는 strings에 둔다 (T047 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunCards.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunViewModel.kt, android/feature/tracking/src/main/res/values/strings.xml) (S15P31E104-478)
- [x] T198 [US1] 구현 전에 `docs/design/screens.md`에서 러닝 화면 노드를 찾아 Figma와 대조하고, 여정 종류별 상태(늘리기·줄이기·버티기 시간·버티기 거리의 큰 숫자 영역, 끝내기 확인 세 가지)의 `@Preview`를 더한다. 시안과 다른 점은 `docs/design/screens.md`에 적는다 (FR-002·FR-040) (T047 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunCards.kt, docs/design/screens.md) (S15P31E104-478)

### 2026-11-10 남은 거리와 최종 판정 거리 구분(C3):

- [x] T199 [US1] 달리는 중 남은 거리는 실제 거리로 계산하고 최종 통과는 종료 뒤 009의 판정 거리로 정한다는 차이와 이유를 명세에 적는다. 기존 남은 거리 계산 규칙은 유지한다 (specs/006-run-tracking-coach/spec.md, specs/006-run-tracking-coach/tasks.md) (T194 변경) (S15P31E104-510)

### 2026-11-11 스테이지 러닝 목표 달성 시 자동 종료(C3)

- [x] T222 [US1] 스테이지 러닝 목표 달성 시 자동 종료·기록 저장·결과 이동을 구현하고 spec과 회귀 테스트를 맞춘다 (T027·T042·T047 변경) (android/feature/tracking/, specs/006-run-tracking-coach/) (S15P31E104-533)

범위: 기록 유지·기록 도전의 FR-038·FR-039 완료 조건을 따른다. 늘리기의 시간 완료와 거리 기반 통과를 구분하고, 종료 중복·화면 꺼짐·복구·저장 실패 재시도를 검증한다. 첫 측정·재측정은 기존 정책을 유지한다.

### 2026-11-12 멈춤·일시정지 때 남은 시간 초기화 제거와 버티기 쉬는 시간 제한(C3)

- [x] T224 [US1] 늘리기는 멈춤·일시정지 뒤 남은 시간을 이어 세고 버티기는 30초 쉬면 자동 종료한다는 규칙을 명세에 적는다(006 FR-038~040·FR-043·FR-044, 004 FR-011·FR-037, 013 FR-023) (T193 변경) (specs/) (S15P31E104-546)
- [x] T225 [P] [US1] `ContinuousMovingTracker`의 여정별 쉬는 규칙과 `HoldRestLimit` 단위 테스트를 쓴다(FR-038·FR-044): 늘리기는 멈춤·일시정지·앱 공백에서 끊지 않음, 버티기는 30초 이하 앱 공백만 이어 셈, 여정 없는 이전 시작 조건은 종전대로 끊음, 쉬는 시간 안내·남은 5초 숫자·30초 종료 순서 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/) (S15P31E104-546)
- [x] T226 [US1] `ContinuousMovingTracker`에 여정별 쉬는 규칙을 넣고 `HoldRestLimit`과 `TrackingRuleConfig`의 쉬는 시간 제한 30초·카운트다운 5초를 추가한다 (T193 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/) (S15P31E104-546)
- [x] T227 [P] [US1] `RunEngine` 테스트를 쓴다(FR-038·FR-044): 늘리기는 멈춤·일시정지 뒤 남은 시간이 이어지고, 버티기는 30초 안에 다시 달리면 이어 세며 30초가 지나면 멈춤은 `STOP`·일시정지는 `PAUSE_TIMEOUT`으로 끝나고 안내·숫자·진동 요청이 순서대로 나간다 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/) (S15P31E104-546)
- [x] T228 [US1] `RunEngine`에 쉬는 규칙과 버티기 자동 종료를 붙이고 음성 문구·휴대폰 진동·snapshot의 남은 쉬는 시간을 더한다 (T195 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/) (S15P31E104-546)
- [x] T229 [US1] 러닝 화면의 일시정지 안내·끝내기 확인 문구를 새 규칙에 맞추고 버티기에서 자동 종료까지 남은 초를 보여 준다. 상태별 `@Preview`와 UI 테스트를 맞춘다 (T197 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/, android/feature/tracking/src/main/res/values/strings.xml) (S15P31E104-546)
- [x] T230 [US1] "워치만" 엔진에 같은 쉬는 규칙을 적용하고 버티기 자동 종료와 진동 알림을 붙인다(013 FR-023) (android/wear/src/main/kotlin/com/learnrun/wear/run/, android/wear/src/test/kotlin/com/learnrun/wear/run/) (S15P31E104-546)
- [x] T231 [US1] 규칙 버전·시뮬레이터 시나리오 기준을 확인하고 단위·UI 테스트와 빌드, 에뮬레이터 재생 결과를 기록한다 (specs/006-run-tracking-coach/verification.md) (S15P31E104-546)

### 2026-11-17 늘리기 러닝 화면은 남은 시간만(C3)

- [x] T237 [P] [US1] 러닝 화면 UI 테스트를 고친다(FR-002): 늘리기는 남은 시간만 크게 보이고 남은 거리와 이어 달린 시간 진행 막대는 없으며, 버티기 시간 고정은 지금처럼 이어 달린 시간 막대가 보인다 (T196 변경) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/RunScreenTest.kt) (S15P31E104-685)
- [x] T238 [US1] `RunScreen`의 남은 값 카드에서 늘리기일 때 남은 거리와 이어 달린 시간 진행 막대를 빼고 미리보기를 맞춘다 (T197 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/feature/tracking/src/debug/kotlin/com/learnrun/feature/tracking/ui/RunJourneyPreviews.kt) (S15P31E104-685)
- [x] T239 [US1] 휴대폰+워치의 워치 러닝 화면에서 늘리기 남은 거리 줄을 뺀다. 시간 축이면 워치 표시 값에 남은 거리를 넣지 않고 거리 축은 그대로 둔다 (013 T061 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/PhoneWatchDisplayPublisher.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/PhoneWatchDisplayPublisherTest.kt) (S15P31E104-685)

### 2026-11-17 목표 달성 자동 종료를 설정으로 끄기(C3)

- [x] T240 [US1] 목표 달성 자동 종료를 설정에서 끌 수 있다는 규칙을 명세에 적는다(006 FR-025·FR-002·FR-044·Edge Cases·US3 AS10·research·data-model, 001 FR-027 설정 그룹, 009 FR-003, 010 FR-005, 화면 문서) (T222 변경) (specs/, docs/design/screens.md) (S15P31E104-689)
- [x] T241 [P] [US1] 자동 종료 꺼짐 테스트를 쓴다: `StageRunPolicy`가 꺼짐이면 `GOAL`로 끝내지 않고 정책 상태로 설정을 저장·복원하며 옛 상태(null·깨진 값)는 켜짐으로 본다. 엔진은 꺼진 러닝이 목표 뒤에도 기록을 이어 가고 목표 안내 문구가 다르다. 복구는 꺼진 러닝을 `GOAL`로 닫지 않고 이어 달리기를 묻는다 (T222 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/StageRunPolicyTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/GoalAutoFinishTest.kt, android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunRecoveryTest.kt) (S15P31E104-689)
- [x] T242 [US1] 자동 종료 설정을 기기 DataStore(`GoalAutoFinishSettings`, 기본 켜짐)에 두고 스테이지 러닝 시작 때 `StagePolicyInput`으로 정책에 넣는다. `StageRunPolicy`는 설정을 상태에 저장하고 꺼짐이면 `GOAL`로 끝내지 않는다. 복구는 켜짐일 때만 `GOAL`로 닫고, 꺼진 러닝의 목표 안내는 "목표를 달성했어요, 끝낼 때까지 기록해요"다 (T222 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/) (S15P31E104-689)
- [x] T243 [P] [US1] 화면 테스트를 쓴다: 꺼진 러닝이 목표를 채우면 목표 도달 카드가 뜨고 "계속 달리기"로 닫히며 켜진 러닝에는 카드가 없다. 설정 메인의 자동 종료 스위치가 저장값을 보이고 바꾼다 (T222 변경) (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/RunScreenTest.kt, android/app/src/test/) (S15P31E104-689)
- [x] T244 [US1] 목표 도달 카드(228:2)와 "계속 달리기"·"길게 눌러 끝내고 결과 보기"를 꺼진 러닝에만 되살리고, 설정 "목표·러닝"의 음성 안내 다음에 "목표 달성 시 자동 종료" 스위치를 둔다. 상태별 `@Preview`를 맞춘다 (T222 변경) (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/, android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-689)

결과 값 정리: 자동 종료를 끄고 목표 뒤에 더 달린 구간이 코칭 값(구간 페이스 변동·다음에 고칠 점·추천·AI 입력)에 섞이지 않게 한다. 최대 연속값·총거리·성장 그래프는 실제로 달린 값 그대로 둔다.

- [x] T245 [P] [US1] 목표 시점 자르기 테스트를 쓴다: 꺼진 러닝이 목표 뒤 30초 넘게 더 달리면 009 구간 페이스 변동·다음에 고칠 점·추천 입력이 목표 시점까지의 split·피로 신호만 쓰고, 켜진 러닝(`GOAL` 종료)과 목표 직후 끝난 러닝은 지금 결과와 같다 (009 FR-003 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/) (S15P31E104-690)
- [x] T246 [US1] `GoalCut`을 core/domain에 두고 `ReportJudgementEngine`의 구간 페이스 변동·고칠 점·힌트·추천과 체감 강도 뒤 추천 갱신이 목표 시점까지 자른 기록을 쓰게 한다 (009 FR-003 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/) (S15P31E104-690)
- [x] T247 [US1] 서버 AI 입력 요약(`FeedbackInputAssembler`)이 같은 규칙으로 구간 GAP 페이스·케이던스·피로 신호를 목표 시점까지로 자르고 앱과 같은 예제로 테스트한다 (010 FR-005 변경) (server/src/main/java/com/learnrun/feedback/input/, server/src/test/java/com/learnrun/feedback/input/) (S15P31E104-690)

**Checkpoint**: 기록·멈춤 감지·종료·복구가 동작하고 001 tracking 영역이 채워진다. 이 상태로 MVP 데모 가능.

---

## Phase 4: User Story 2 - 걸음 수와 케이던스를 잰다 (Priority: P1) (S15P31E104-156)

**Goal**: 휴대폰 걸음 센서 또는 워치 값으로 케이던스 시계열과 걸음 수를 기록하고, 비정상이면 "케이던스 무효"만 붙인다. 케이던스를 못 재면 시작 때 한 번 알린다.

**Independent Test**: 10분 재생 뒤 케이던스 시계열·걸음 수가 있고, `CADENCE_LOW_40PCT`는 `cadenceValid=false`인데 범위 안 비율 입력·`completed`는 그대로면 통과.

### Tests for User Story 2

- [x] T050 [P] [US2] `CadenceCalculator` 테스트: 최근 10초 걸음 증가분으로 5초마다 SPM, `CADENCE_LOW_40PCT` 무효, 일시정지·멈춤·신호 불량·워치 끊김 구간은 무효 계산에서 제외, 센서 없음이면 `cadenceValid=null` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/CadenceCalculatorTest.kt)
- [x] T051 [P] [US2] 엔진 케이던스 테스트: 휴대폰+워치는 `source=WATCH`만 저장하고 워치 3분 끊김 구간은 비움, 휴대폰만·권한 없음·센서 없음은 `cadence.unavailable` 1회와 `warnings.noCadence=true`·`cadenceSamples=[]`·`stepCount=null`, 복구 뒤 다시 알리지 않음 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineCadenceTest.kt)

### Implementation for User Story 2

- [x] T052 [P] [US2] `CadenceCalculator`: SPM 계산, 120 미만·220 초과 시간 30% 이상이면 무효 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/CadenceCalculator.kt)
- [x] T053 [P] [US2] `StepCounterSource`: `TYPE_STEP_COUNTER`를 `maxReportLatencyUs=0`으로 등록, 시작 값 기준점(`stepCounterBase`), 권한·센서 없음 상태 노출 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/source/StepCounterSource.kt)
- [x] T054 [US2] 엔진에 케이던스·심박 입력 연결: 모드별 출처 고정(`PHONE`/`WATCH`), 013 `WatchLiveDataSource` Flow로 워치 케이던스·심박(최근 5초) 수신, 끊김 구간 비움. 013 구현 전에는 fake Flow로 검증 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T055 [US2] 케이던스 미기록 안내(FR-014, 001 스토리 2 시나리오 5): 휴대폰만인데 동작·피트니스 권한이 없거나 걸음 센서가 없으면 시작 때 `cadence.unavailable`을 한 번 요청하고 화면에 한 번 표시, `warnings.noCadence`로 중복 방지 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T056 [US2] 종료 때 `cadenceValid`·`stepCount`·`cadenceSamples`·`heartRateSamples(WATCH_LIVE)` 저장. 001 계약 1.1.0의 `cadenceValid` 필드 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T057 [US2] 러닝 화면에 현재 케이던스와 휴대폰+워치일 때 심박 표시, 케이던스 없음 상태 표시 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)

- [x] T221 [US2] "휴대폰+워치" 러닝에서도 걸음 수 누적을 휴대폰 걸음 센서로 세어 저장한다. 케이던스 출처·계산은 워치 값만 쓰고, 휴대폰 센서·권한이 없으면 걸음 수는 비운다. 이어 달리기 기준점 복원과 엔진 테스트로 확인한다 (`android/feature/tracking/`) (T054·T056 변경) (S15P31E104-519)

**Checkpoint**: 케이던스 시계열과 무효 표시가 기록돼 008·메트로놈 입력이 준비된다.

---

## Phase 5: User Story 3 - 구간과 페이스를 음성으로 듣는다 (Priority: P1) (S15P31E104-157)

**Goal**: 1km 구간 안내, 느림·범위·빠름 게이지, 상태별 페이스 문구를 반복 간격 규칙과 001 코치 규칙에 맞게 재생하고 음악 소리를 잠깐 낮춘다.

**Independent Test**: 목표 7:00~7:30 샘플로 `SPRINT_THEN_EASY`, `SWAY_1MIN`, 빠름→범위 안 스트림을 재생해 상태별 문구가 순서대로 나오고 발화 수와 `voiceLogs` 수가 같으며 코치 규칙 위반이 0건이면 통과.

### Tests for User Story 3

- [x] T058 [P] [US3] `PaceCoach` 테스트: 첫 1km FAST 확정 시 `pace.first_km` 1회, FAST 10초 → `pace.fast`, 범위 밖→IN_RANGE 10초 → `pace.in_range`, `SWAY_1MIN` → `pace.sway`, FAST 90초 유지 시 60초 간격 2회, SLOW는 음성 없음, `goalCompletedAt` 뒤 `pace.*` 요청 0건, 요청에 7초 만료와 상태 재확인(`isStillValid`) 포함, `paceCues`에 없는 안내·목표 페이스 null이면 요청 0건, 판정 확정 후 같은 tick에 요청 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/PaceCoachTest.kt)
- [x] T059 [P] [US3] 음성 연동 테스트: 1km 경계에서 `split.km` 한 문장, FR-039 기준 충족 때 `goal.completed` 1회, 거리 1km 미만에서 008의 `fatigue.overload` 요청이 `pace.first_km_overload`로 바뀌고 `triggerSignalId` 유지, 1km 이후에는 그대로 재생, 007·008·006 요청을 같은 tick에 넣으면 전환 → 008 → 페이스 순서 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceIntegrationTest.kt)

### Implementation for User Story 3

- [x] T060 [P] [US3] `PaceCoach`: 매초 SLOW·IN_RANGE·FAST 분류, 10초 확정, 처음 1km·흔들림(최근 60초 안 10초 평균 페이스가 범위 폭 이상 오른 뒤 다시 범위 폭 이상 내리거나 그 반대, 즉 범위 폭 이상 움직임이 방향을 바꿔 두 번 이상 나옴) 판정, phraseKey별 60초 반복 금지, 상태를 `paceCoachState`로 직렬화 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/PaceCoach.kt)
- [x] T061 [US3] 엔진에 `PaceCoach`·1km 구간 안내(`refreshArgs`로 재생 직전 남은 값)·목표 달성 안내 연결, 목표 달성(`goalCompletedAt`) 뒤 페이스 상태·1km 구간 안내 중단(008·배터리·위치 안내는 유지), 정책의 `targetPace`·`paceCues`·`disableCues` 반영, `PaceStateConfirmed` 이벤트 발행 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T062 [US3] 큐에 처음 1km 과강도 대체 규칙 추가: 거리 1km 미만 + `source=FATIGUE`·`phraseKey=fatigue.overload` 요청을 `pace.first_km_overload`로 바꿔 한 번 재생하고 원래 ticket에 결과 반환 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueue.kt)
- [x] T063 [US3] `TtsVoiceOutput` 오디오 처리: 발화마다 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`·`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, `onDone`에서 포커스 반환, `MODE_IN_CALL`·포커스 실패면 `Skipped(IN_CALL/FOCUS_DENIED)`, 이어폰 없으면 스피커 재생, 달리는 중 이어폰이 끊기면(`ACTION_AUDIO_BECOMING_NOISY`·BT 해제) 다음 발화부터 스피커로 이어서 재생하고 다시 연결되면 이어폰으로 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/TtsVoiceOutput.kt)
- [x] T064 [P] [US3] 음성 안내 켜기·끄기 DataStore(`voiceGuidanceEnabled`, 기본 true)와 설정 토글, 꺼져 있으면 `Skipped(VOICE_DISABLED)` (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/settings/VoiceGuidanceSettings.kt)
- [x] T065 [P] [US3] `PaceGauge` 컴포저블(느림·목표 범위·빠름)과 러닝 화면 배치, 목표 페이스가 없으면 숨김 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/PaceGauge.kt)

- [x] T190 [US3] 코칭 음소거(FR-041): 러닝 화면 음소거 키를 엔진까지 연결해 켜면 페이스 상태 안내만 내지 않고, 이어 달리기에도 유지한다. 1km 구간·목표 달성·007·008·배터리·위치 안내는 그대로 (T060·T061 변경) (S15P31E104-436)
- [x] T191 [US3] 이탈·복귀 안내(FR-018·FR-020): 느린 쪽 경계 여유 5초, 이탈 15초 확정 "목표 페이스로 돌아가요", 복귀 "다시 목표 페이스예요", 도달·이탈·복귀는 60초 반복 금지 대신 최소 20초 간격. 처음 3분·목표 달성 뒤·008 안내 뒤 60초·인터벌에는 이탈 안내 없음. 규칙 버전 tracking-2 (T058·T060 변경) (S15P31E104-436)

- [x] T232 [US3] 첫 3분 느림 안내 억제 제거, 페이스 교정 우선·범위 안 흔들림, 빠름·느림 60초 재안내, 실제 발화 기준 공통 20초 간격과 생략 재시도, 피로 신호 중 가속 억제, 공백 뒤 상태·흔들림 창 재확인을 구현한다. 엔진 runner에 재생 결과를 연결하고 워치 진동·복원·구간/절반/종료 안내 회귀를 검증한다. 규칙 버전 tracking-4와 내장 시나리오 기준을 맞추고 DB·API 저장 구조는 유지한다 (T058·T060·T061·T191 변경) (S15P31E104-544)

- [x] T217 [US3] 삼성 TTS 한국어 음성1을 우선 연결하고 거부·미설치·음성 부재·연결 실패 시 기기 기본 TTS로 전환한다. 오디오 포커스·중단·종료 처리를 유지하고 이미 시작한 문장은 중복 재생하지 않는다 (T019·T063 변경) (S15P31E104-514)
- [x] T218 [US3] 삼성 우선 선택·기본 엔진 전환·발화 중 실패·중단의 회귀 테스트와 오프라인 실기기 재생을 검증하고 호환성 제약을 문서화한다. 2026-11-11: 관련 단위 테스트 25개 통과, 삼성 음성1·Google 기본 엔진 전환 오프라인 DONE, 중단 INTERRUPTED. Supertonic 기본 엔진은 전환 후 절전 정지로 완료 실패하므로 research 11절에 제한 기록 (T019·T063 변경) (S15P31E104-514)

- [x] T219 [US3] MR !509 리뷰 반영: 삼성 Binder 요청을 IO에서 순서대로 보내고 stop·shutdown의 로컬 완료는 즉시 처리한다. bind 실패·예외 때도 연결을 해제하고 정지한 Binder·콜백 매핑을 자동 검증한다. Robolectric 테스트 8개 통과 (T217·T218 변경) (S15P31E104-514)
- [x] T220 [US3] MR !509 리뷰 반영: 삼성 발화 실패와 한국어 음성 준비 실패를 구분해 기본 엔진이 준비됐으면 음성 없음 안내를 켜지 않도록 수정·검증한다. 수정 전 실패 재현, 수정 후 표시 회귀 테스트 3개·전체 관련 테스트 36개 통과, tracking lint·serverDebug APK 빌드 성공 (T217·T218 변경) (S15P31E104-514)

- [ ] T223 [US3] 목표 절반 안내·마지막 10초 카운트다운(FR-043): 완료 판정 값의 50%를 처음 넘으면 절반 안내 한 번, 시간 고정 러닝은 남은 연속 시간 10~1초에 숫자만 읽고 그 순간에 맞춰 엔진을 깨운다. 멈춤·일시정지·복구 처리, 지난 숫자 버림, 카운트다운 13초 전부터 다른 006 코칭 안내 보류, 숫자 문구만 해요체 검사 예외. 엔진·문구·검사기 회귀 테스트 포함, 실기기 발화 간격과 목표 달성 안내 확인, 533 자동 종료 연동은 533 반영 뒤 확인 (T059·T061·T063 변경) (S15P31E104-534)

**Checkpoint**: P1 Story 세 개가 모두 동작한다. 003·007·008이 실제 엔진과 음성 큐에 붙을 수 있다.

---

## Phase 6: User Story 4 - 메트로놈 비트에 발을 맞춘다 (Priority: P2) (S15P31E104-158)

**Goal**: 평소 케이던스로 메트로놈을 켜고 끄며, 음성 안내 동안 비트를 낮추고, 008 케이던스 하락 요청을 처리한다.

**Independent Test**: 최근 기록이 있는 샘플 사용자는 중앙값, 기록이 없거나 출처가 다른 기록만 있으면 170SPM으로 비트가 나고, 음성 중 gain이 0.3으로 내려가면 통과.

### Tests for User Story 4

- [x] T066 [P] [US4] `MetronomeTarget` 테스트: 첫 측정 + 최근 5회 같은 출처·`cadenceValid=true` 기록의 중앙값의 중앙값, 기록 없음 170, 출처 다른 기록만 170, 120~220 자르기 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/MetronomeTargetTest.kt)
- [x] T067 [P] [US4] 메트로놈 테스트: 170SPM 비트 간격 352.9ms를 프레임 단위로 계산해 1시간 누적 드리프트 0, `requestOn` 결과 `TurnedOn`/`AlreadyOn`/`SuggestedOnly`(사용자가 끈 경우), TTS 시작·끝에 gain 0.3↔1.0 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/audio/MetronomePlayerTest.kt)

### Implementation for User Story 4

- [x] T068 [P] [US4] `MetronomeTarget`: 001 `runs`의 `cadenceSamples`·`cadenceValid`·`mode`로 목표 SPM 계산 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/MetronomeTarget.kt)
- [x] T069 [US4] `MetronomePlayer`: `AudioTrack` `MODE_STREAM` 48kHz mono PCM16 `PERFORMANCE_MODE_LOW_LATENCY`, 전용 스레드가 클릭·무음을 프레임 단위로 기록, `USAGE_ASSISTANCE_SONIFICATION`(T090에서 `USAGE_MEDIA`로 변경), 오디오 포커스 없음 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/MetronomePlayer.kt)
- [x] T070 [US4] `MetronomeRequests` 구현과 `setMetronome`(끄면 `userTurnedOff=true`), TTS 진행 중 gain 낮추기 연결, `RunSession.metronome` 중간 저장 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/MetronomeController.kt)
- [x] T071 [US4] 러닝 화면 메트로놈 켜기·끄기 버튼과 목표 SPM 표시, `SuggestedOnly`일 때 켜기 제안 카드 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt)
- [x] T090 [US4] 메트로놈을 `USAGE_MEDIA`로 바꾸고 `STREAM_MUSIC` 연결을 회귀 테스트한다. 오디오 포커스 미요청·TTS 중 gain 0.3 및 종료 후 1.0 복원을 유지한다. 실기기 음성 출력은 후속 QA로 구분한다 (T069 변경) (S15P31E104-413)
- [ ] T091 [US4] 실기기 확보 후 시스템 효과음 음소거·미디어 음량 켜짐에서 비트 출력, 미디어 음량 0에서 무음, 코칭 중 감쇠·복원, 외부 음악 동시 재생과 통화·이어폰 연결 변경을 확인한다. 실제 결과만 기록한다 (T087 변경) (S15P31E104-413)

**Checkpoint**: 메트로놈이 단독으로 동작하고 008 요청을 받을 수 있다.

---

## Phase 7: User Story 5 - 멈추면 자동으로 일시정지된다 (Priority: P2) (S15P31E104-159)

**Goal**: 멈춤 감지(스토리 1에서 연결)에 자동 일시정지 켜기/끄기를 더한다. 켜짐이면 멈춤·재개를 자동 처리하고, 꺼짐이면 타이머는 계속 가되 멈춘 구간을 `STOPPED_EXCLUDED`로 남긴다.

**Independent Test**: `SIGNAL_WAIT_30S`를 켜짐/꺼짐으로 재생해 각각 `Pause(AUTO)` 1개·이동 시간 30초 감소·신호음 2회 / 경과 시간 계속·`STOPPED_EXCLUDED` 1개면 통과.

### Tests for User Story 5

- [x] T072 [P] [US5] 엔진 자동 일시정지 테스트: `SIGNAL_WAIT_30S` 켜짐이면 `Pause(AUTO)` 1개·`STOPPED_EXCLUDED` 없음·신호음 2회, 꺼짐이면 `STOPPED_EXCLUDED` 1개, 걷기 4km/h 2분 일시정지 0회, 연속 구간이 멈춤에서 끊김, 일시정지 30분(fake clock) 뒤 종료 묻는 알림 1회, 30분 더 무반응이면 `PAUSE_TIMEOUT` 자동 종료·`endedAt`=일시정지 시작 시각·그 일시정지는 `pauses`에 없음, 003 측정은 켜짐이어도 일시정지하지 않음 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineAutoPauseTest.kt)

### Implementation for User Story 5

- [x] T073 [P] [US5] 멈춤·재개 신호음: 80ms 클릭 정적 버퍼 `AudioTrack`, 음악 소리를 낮추지 않고 로그에 남기지 않음 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/PauseTonePlayer.kt)
- [x] T074 [US5] 자동 일시정지 켜짐 처리: `autoPauseEnabled`는 시작 조건 `RunStart.autoPause`(001 계약 1.1.0) 값을 복사하고, 켜짐이면 멈춤 판정을 `PAUSED(AUTO)`로 바꿔 이동 시간·정책 타이머를 멈추고 신호음, 재개 판정에 자동 재개. 꺼짐이면 기존 `STOPPED_EXCLUDED` 동작 유지 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T075 [US5] 일시정지 30분 지속 시 "러닝을 끝낼까요?" 알림 1회(`warnings.pauseLong`), 그 뒤 30분 더 무반응이면 엔진이 `finish(PAUSE_TIMEOUT)`으로 자동 종료하고 `endedAt`을 일시정지 시작 시각으로 둔다. 기록의 종료 사유는 001 개정 전까지 `USER` (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunNotification.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)

**Checkpoint**: 자동 일시정지와 판정 제외 구간이 기록돼 008·009가 같은 멈춤 기준을 쓴다.

- 2026-11-06 자동 일시정지 제거(S15P31E104-459): T072~T074의 `Pause(AUTO)`·`autoPauseEnabled`·신호음(`PauseTonePlayer`)은 지웠고 `RunEngineAutoPauseTest`도 없다. 멈춤은 `STOPPED_EXCLUDED`로만 남고 T075의 방치 알림·자동 종료는 직접 일시정지에 그대로 적용된다. 위 체크박스는 당시 완료 기록이다.

---

## Phase 8: User Story 6 - 맞바람 구간을 미리 듣는다 (Priority: P3) (S15P31E104-160)

**Goal**: 005가 받아 둔 풍향·풍속과 진행 방향을 비교해 강한 맞바람이면 한 번 안내하고 구간을 기록한다. 판정 범위는 바꾸지 않는다.

**Independent Test**: `WEST_WIND_6MPS`로 서쪽 100m 진행 시 안내 1회와 `HEADWIND` 구간, 동쪽이면 안내 없음·구간 닫힘, 날씨 없음이면 계산 안 하면 통과.

### Tests for User Story 6

- [x] T076 [P] [US6] `HeadwindDetector` 테스트: 서풍 6m/s·서쪽 100m 진행이면 맞바람, 동쪽 전환 시 구간 닫힘, 4분 지속 시 3분 안 반복 없음·3분 뒤 1회, 날씨 빈 기록은 계산 안 함, 마지막 50m 이상 잔여 포함 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/HeadwindDetectorTest.kt)

### Implementation for User Story 6

- [x] T077 [P] [US6] `HeadwindDetector`: 채택 점 100m 묶음 방위각, 직전 시간대 `WeatherHour` 풍향과 `ws·cos(windFrom − heading)` 5m/s 비교, 3분 반복 금지 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/HeadwindDetector.kt)
- [x] T078 [US6] 엔진에 맞바람 연결: `HEADWIND` 구간(`headingDegrees`, `headwindMps`, `announced`) 저장, `wind.headwind` 요청, `HeadwindEntered/Left` 이벤트. 001 계약 1.1.0의 `segments` 필드 필요 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)

**Checkpoint**: 모든 User Story가 독립적으로 동작한다.

---

## Phase 9: Polish & Cross-Cutting Concerns (S15P31E104-161)

**Purpose**: 다른 spec과의 연동 확인, 장시간 기록 검증, 에뮬레이터 보강 검증, quickstart 3절 실기기 현장 테스트

- [x] T079 001 계약 1.1.0 반영 확인: tracking 영역 Room ↔ OpenAPI 매핑에 `segments`(`SIGNAL_LOST`·`STOPPED_EXCLUDED`·`HEADWIND`·`APP_GAP`)·`cadenceValid`·`completed`·`goalCompletedAt`·`trackingRuleVersion`이 들어가고, `SyncCoordinator`가 `endedAt == null`인 run의 tracking mutation을 보내지 않는지 계약 테스트 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/contract/TrackingOutputContractTest.kt → feature 모듈은 core:data를 볼 수 없어 `android/core/data/src/test/kotlin/com/learnrun/core/data/tracking/TrackingOutputContractTest.kt`에 둠)
- [x] T080 연동 확인 테스트: 005 시작 버튼(005 `PreRunStartRequestFactory`가 만든 `RunStartRequest`)이 `RunSessionController.start`로 들어와 run이 생성되는지, 013 `WatchLiveDataSource`와 008 `SharedFlow<FatigueSignal>` 실구현이 Hilt에서 fake 대신 주입되는지 확인. 연결 코드는 005·008·013이 만든다 (android/app/src/androidTest/kotlin/com/learnrun/app/tracking/TrackingWiringTest.kt) — 완료(2026-10-27, API 35 에뮬레이터 fakeDebug): 실제 앱 그래프를 `TrackingEntryPoint`(app main)로 꺼내 controller 싱글턴·정책 3종, 008 `FatigueSignalFeed.events`, 013 `WatchLiveDataSource`(debug는 015 전환형 안쪽)·`WatchMeasurementStarter` 주입을 확인하고, 005 `PreRunStartRequestFactory` 요청으로 실제 controller·FGS를 띄워 Room에 진행 중 run이 생기는 것을 봤다. 준비 화면 ViewModel·`StartRun` 경로는 JVM `StartRunIntegrationTest`가 본다 (S15P31E104-271)
- [x] T081 [P] 에뮬레이터 보강 검증: `dumpsys deviceidle force-idle` 10분 동안 위치 점 간격 1초 유지, `dumpsys battery set level 14`로 배터리 안내 1회, 동작 권한 거절 후 시작 시 케이던스 안내 1회, 측정 안전 상한 debug 1분으로 확인 없이 종료 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/service/RunTrackingEdgeCaseTest.kt) — 완료(2026-10-27, API 35 에뮬레이터 fakeDebug): 앱 Hilt 그래프가 필요해 `android/app/src/androidTest/kotlin/com/learnrun/app/tracking/RunTrackingEdgeCaseTest.kt`로 옮겼다. 실제 FusedLocation에 GPS test provider로 1초마다 위치를 넣고 `deviceidle force-idle` 10분 동안 점 593개·최대 간격 1.0초(세 번 중 첫 실행 한 번만 562개·최대 9.0초였고 다시 나오지 않았다. 실기기 T084에서 다시 본다). `dumpsys battery set level` 14→13→9에서 `battery.low` 1회. 이 에뮬레이터는 걸음 센서가 없어 동작 권한 거절과 같은 조건으로 시작 때 `cadence.unavailable` 1회, 일시정지·재개 뒤 다시 없음. 측정 안전 상한을 1분으로 줄인 측정이 확인 없이 SAFETY_LIMIT(60.1초)로 끝남. 검증 중 시작 안내가 첫 snapshot 전에 요청돼 음성 큐에서 버려지는 버그를 찾아 S15P31E104-274로 고쳤다 (S15P31E104-271)
- [x] T082 [P] 장시간 기록 테스트: `LONG_RUN_6H`(21,600점)를 fake clock으로 재생해 엔진 힙 사용이 상한(초안 64MB) 안에서 늘지 않고, 중간 저장 1회 쓰기 p95 50ms 유지, 종료 확정 뒤 Room 증가량과 outbox payload 크기를 기록 (android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/engine/LongRunReplayTest.kt → android/app/src/androidTest/kotlin/com/learnrun/app/tracking/LongRunRoomTest.kt) — 일부 완료(2026-10-20): 엔진 힙(6시간 증가 약 4MB, 테스트 상한 16MB)·추가분 저장(중간 저장 횟수와 점 이어 붙이기 정확 일치)은 JVM 재생 테스트 `src/test/.../engine/LongRunReplayTest.kt`로 확인했다. Room 1회 쓰기 p95·증가량·outbox payload는 001 appendTracking 전체 다시 쓰기 문제(다른 spec 연동)가 풀린 뒤 기기에서 잰다. 완료(2026-10-28): 001 증분 저장(S15P31E104-296) 뒤 에뮬레이터(learnrun35, API 35) 실제 파일 DB에서 app androidTest `LongRunRoomTest`로 쟀다. 10초마다 10점씩 2,160회 저장 p50 7ms·p95 23ms·최대 55ms, 첫 1시간 p95 32ms·마지막 1시간 p95 8ms로 누적 점 수에 비례하지 않는다. 종료 확정 1.3초, Room 증가량 약 12.7MB, 종료 tracking outbox payload 3.4MB. payload가 CursorWindow(2MB)를 넘어 그 행을 읽으면 SQLiteBlobTooBigException이 난다(다른 spec 연동 001 항목) (S15P31E104-271)
- [x] T083 현장 테스트 - 트랙 거리: 400m 트랙 5바퀴를 화면 끄고 주머니에 넣어 Galaxy·Pixel 각 1회, 2,000m ±3%와 1km split 2개 확인 후 결과 기록 (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다 (S15P31E104-271)
- [x] T084 현장 테스트 - 화면 끔 장시간 러닝: 배터리 100%·최적화 제외 상태로 이어폰 음악을 켜고 60분 동안 화면을 한 번도 켜지 않고 달리기. 위치 점 최대 간격 10초 이하(신호 불량 제외), 기록 끊김 0건, `batterystats` 기준 배터리 소모 15% 이하 확인. 넘으면 정지 중 `PRIORITY_BALANCED_POWER_ACCURACY` 5초 전환 빌드로 다시 측정 (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다 (S15P31E104-271)
- [x] T085 현장 테스트 - GPS 끊김: 지하보도·터널 100m 이상 통과. `SIGNAL_LOST` 구간 생성, 거리 튐 없음, 지도 경로 끊김 확인 (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다 (S15P31E104-271)
- [x] T086 [P] 현장 테스트 - 자동 일시정지·케이던스: 신호 대기 포함 도심 5km에서 대기마다 자동 일시정지, 신호 없는 5km에서 오작동 1회 이하, 동작 권한 허용 러닝 20회 중 19회 이상(95%) `cadenceValid=true` (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다 (S15P31E104-271)
- [x] T087 [P] 현장 테스트 - 오디오: 음악 재생 중 안내 시 음악·메트로놈 낮아졌다 복귀, 통화 중 `Skipped(IN_CALL)`·기록 계속·통화 뒤 재개, 이어폰 없으면 스피커, 달리는 중 BT 이어폰 끊으면 스피커로 이어서·다시 연결하면 이어폰으로, 170SPM 10분 녹음으로 비트 간격 ±5ms (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다. Android 15 화면 밖 오디오 포커스 거절 여부도 그때 같이 본다 (S15P31E104-271)
- [x] T088 사용자 테스트: 같은 사용자가 음성 켬/끔으로 각각 달려 범위 안 시간 비율 비교, 켬이 더 높은지 확인 (specs/006-run-tracking-coach/field-test-results.md) — 미실시 완료(2026-10-28 사용자 결정): 실기기를 들고 밖에서 달리거나 사람이 직접 해야 하는 테스트라 로컬 에뮬레이터로 할 수 없다. 결과표는 field-test-results.md에 빈칸으로 남겨 두고, 실기기 테스트 때 채운다 (S15P31E104-271)
- [x] T089 [P] 출시 체크: Play Console 위치 foreground service 사용 신고(용도 설명·영상) 준비 항목 정리 (specs/006-run-tracking-coach/field-test-results.md)

---

## 일찍 끝낼 때 안내 바로잡기 (S15P31E104-575)

- [x] T233 [US1] 종료 확인 카드는 이동 3분(009 FR-006) 미만이면 저장하지 않는다고 말하고, 종료 키를 짧게 누르면 "길게 눌러 끝내요"를 잠깐 띄운다. 화면·컴포넌트 테스트 포함 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunCards.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunControlButton.kt)

## Dependencies & Execution Order

### 종료 sync 누락 보완 — S15P31E104-328

- T039의 기존 구현 버그다. 일반 종료·재시도·복구가 공유하는 `RunCheckpointWriter.finish`에서 종료 tracking·outbox 저장 성공 후 `RUN_FINISHED`를 요청한다. 이미 저장된 종료를 복구하는 경우도 재요청한다. 저장 실패에는 요청하지 않고 짧은 기록 hold는 유지한다.
- 회귀 검증은 `RunFinishSyncTest`의 저장 순서·실패 후 재시도·이미 종료된 복구·유효하지 않은 종료 값·hold 유지 5개다. 실제 서버 전송과 결과 화면 AI 노출은 010 T070에서 이어서 확인한다.
- 2026-10-28 검증 완료: `:core:data:testFakeDebugUnitTest --tests '*RunFinishSyncTest'` 5개 통과, `:app:hiltJavaCompileFakeDebug`·`:app:compileFakeDebugUnitTestKotlin` 및 변경 Kotlin 파일 범위 ktlintCheck 통과. 전체 테스트·APK 빌드·실제 서버 전송은 실행하지 않았다.

### Phase 의존성

- **001 선행**: 001 Setup·Foundational이 끝나야 Phase 1을 시작한다. `RunRepository.start/appendTracking/finish`, Room `runs` 하위 표, outbox·`SyncCoordinator`, `CoachPhraseRuleChecker`·`PhraseRegistry`, `core/fixtures` 샘플(`MAINTENANCE`, `FIRST_VALID`)이 필요하다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나면 003·007·008도 `FakeRunEngine`으로 병렬 진행할 수 있다.
- **US1(3)** 이 엔진·서비스·멈춤 감지를 만들므로 US2~US6은 US1 뒤에 시작한다. US2~US6끼리는 대부분 `RunEngine.kt`를 같이 고쳐서, 엔진 연결 task(T054·T055·T056·T061·T074·T078)는 순서대로 하고 domain 규칙·테스트 task는 병렬로 먼저 해 둔다.
- **Polish(9)** 는 원하는 Story가 끝난 뒤. 현장 테스트 T083~T088은 해당 Story(US1·US2·US3·US4·US5) 완료가 조건이다.

### 001 계약 1.1.0에서 쓰는 것 (contracts/run-record-output.md)

- `Tracking.segments`(`SIGNAL_LOST`·`STOPPED_EXCLUDED`·`HEADWIND`·`APP_GAP`), `cadenceValid`, `completed`, `goalCompletedAt`, `trackingRuleVersion`: T039, T056, T078, T079. `segments`를 쓰는 곳은 006 하나다.
- `trackingEndReason` 코드 목록(USER·GOAL·SAFETY_LIMIT·STOP·APP_EXIT·PERMISSION_REVOKED·LOCATION_OFF·START_FAILED): T039
- `RunStart.autoPause`: T074(2026-11-06 자동 일시정지 제거로 지웠다)
- `SyncCoordinator`가 진행 중 run의 tracking mutation을 보류하는 규칙: T039, T079
- 001 1.1.0이 머지되기 전에는 Room 로컬 저장까지만 하고 서버 매핑·계약 테스트(T079)는 머지 뒤 진행한다.

### 다른 spec 연동

- 005: 시작 버튼 연결은 005가 맡는다(`PreRunStartRequestFactory` → `RunSessionController.start`). 자동 일시정지 설정·날씨 값도 005 시작 조건으로 들어온다. 그 전에는 T048 debug 시작으로 검증하고, 연결 뒤 T080으로 확인한다. `FusedLocationSource`(T034)는 005와 같이 쓴다.
- 013: `WatchLiveDataSource`. 그 전에는 fake Flow(T054). 실제 주입은 T080에서 확인.
- 008: `SharedFlow<FatigueSignal>` 공개, `fatigue.*` 음성 요청과 메트로놈 요청, `RunSessionReader.samples`(1Hz) 어댑터는 008이 만든다. 그 전에는 테스트에서 fake 주입(T027, T059, T067). 실제 주입은 T080에서 확인.
- 003·007: `RunPolicy` 구현은 각 spec이 한다. 006은 `FakeRunEngine`(T010), 정책 호출부(T038), 시작 저장(`initialRecord`, T040)을 제공한다.
- 009: 종료 뒤 결과 화면 route(T048). `gapSplits` 확정값은 009가 DEM 고도로 `GapCalculator`(T032)를 불러 덮어쓴다.
- **001 (2026-10-20 clarify 후속)**: 일시정지 방치 자동 종료(FR-032)에 맞는 `TrackingEndReason`이 없다. 001에 `PAUSE_TIMEOUT` 추가를 요청하고, 그 전까지 기록에는 `USER`로 남긴다(T075). → 2026-10-28 001 담당자 허락을 받아 001 T184(S15P31E104-300)로 계약 1.2.0에 `PAUSE_TIMEOUT`을 더하고 006 `FinishReason.PAUSE_TIMEOUT`을 그 값으로 남기게 했다.
- **009 (2026-10-20 clarify 후속)**: 목표 달성 뒤 계속 달린 기록은 `goalCompletedAt`까지만 통과를 판정한다(006 FR-025). 009 FR-003의 판정 구간을 이 값에 맞춘다. → 2026-10-28 009 담당자 허락을 받아 009 T093(S15P31E104-301)로 반영했다.
- **007·008 (2026-10-20 clarify 후속)**: 006은 007 전환·008 안내를 자기 7초·재확인 기준으로 버리지 않고 요청에 담긴 `expiresAfterMs`만 따른다. 008 계약(신호 판정 뒤 10초)은 바뀌지 않는다.

- **001 (2026-10-20 구현 중 발견) 빌드 규칙**: 루트 `build.gradle.kts`가 feature 모듈의 `core:data` 의존을 막는다. 그래서 006은 T002의 `core:data` 의존 대신 `core:domain/tracking`의 port(`RunSessionStore` 등)로 저장·위치를 받고, `core:data`가 구현해 Hilt로 넘긴다(T014·T034·T040).
- **001 (2026-10-20 구현 중 발견) 중간 저장 성능**: 001 `RunRepositoryImpl.appendTracking`은 저장할 때마다 경로 점·케이던스 등 하위 표를 모두 지우고 다시 넣고, tracking outbox 행을 새로 쓴다. in-memory DB에서도 30분 이후 1회 저장 p95가 50~85ms라 T013의 50ms와 T082(6시간)를 맞추지 못한다. 001에 진행 중 run의 증분 추가(새 seq만 insert)와 진행 중 tracking outbox 생략을 요청한다. 그 전까지 T013 성능 단언은 `@Ignore`로 두고(2026-10-20 WSL·Robolectric 측정 p95 146~247ms, 누적 점 수에 비례해 늘어남), 006 쪽은 저장마다 새 seq만 넘기는지를 단위 테스트로 막는다. 50ms 단언은 001 증분 저장이 들어간 뒤 실기기 T082에서 한다. → 2026-10-28 001 담당자 허락을 받아 S15P31E104-296으로 고쳤다. 진행 중 저장은 patch에 든 seq만 쓰고, tracking outbox는 처음 한 번만 만들어 두었다가 종료 때 채운다. T013 성능 단언을 다시 켰고 T082를 에뮬레이터에서 쟀다.
- **001 (2026-10-20 구현 중 발견) Room 버전**: 002가 version 2(onboarding_progress), 005가 version 3(prerun_drafts·weather_cache)을 먼저 써서 006 `run_sessions`는 version 4(auto migration 3→4)다. 다른 spec이 표를 더하면 5부터 쓴다.
- **001·007 (2026-10-20 구현 중 발견) 시작 보충값**: 001 `TrackingPatch`에 `intervalSummary`가 없어 `RecordSupplement`는 계획 `intervals`만 담는다. 007이 시작 때 구성 정보를 같이 남기려면 001 patch 필드가 필요하다. → 2026-10-28 확인: 001 `TrackingPatch.intervalSummary`가 이미 들어가 007이 쓰고 있다.
- **001 (2026-10-20 구현 중 발견) 타입 재사용**: T005의 `PauseKind`·`TrackSegmentKind`·`TrackingEndReason`은 001 계약 1.1.0에 이미 있어(`core/domain/model/run`) 006이 새로 만들지 않고 그대로 쓴다.

- **008 (2026-10-20 구현 중 발견) 샘플 버림**: `RunSessionReader.samples`가 넘칠 때 오래된 샘플이 아니라 그동안 들어온 새 샘플을 버리고, 다시 받을 수 있게 되면 `SamplesDropped(개수)`를 낸다(contracts/run-session.md 고침). 008 어댑터는 이 이벤트를 받으면 그 구간을 실시간 판정에서 빼면 된다. → 2026-10-28 확인: 008 `LiveFrameAssembler`가 `SamplesDropped`를 처리한다.
- **001 (2026-10-20 구현 중 발견) 테스트 의존**: 006 규칙 테스트가 `core/domain/src/test`에서 재생 스트림을 쓰도록 `core/domain/build.gradle.kts`에 `testImplementation(project(":core:fixtures"))` 한 줄을 더했다.

- **013 (2026-10-20 구현 중 발견) 워치 실시간 값 port**: 006은 `core/domain/tracking/TrackingInputs.kt`에 `WatchLiveData.samples(runId): Flow<WatchLiveSample(elapsedRealtimeNanos, cadenceSpm, heartRateBpm, trusted)>`를 두고 Hilt `@BindsOptionalOf`로 받는다. 013 `WatchLiveDataSource`가 이 port를 구현해 provide하면 휴대폰+워치 러닝의 케이던스·심박이 기록된다. 그 전에는 빈 Flow다. → 2026-10-28 확인: 013 `WatchLiveDataSource`가 구현하고 T080에서 주입을 확인했다.
- **003·007 (2026-10-20 구현 중 발견) 정책 등록 key**: Dagger map key를 순수 Kotlin인 core:domain에 둘 수 없어 `Map<String, RunPolicy>`에 `@IntoMap @StringKey("ASSESSMENT")`·`@StringKey("INTERVAL")`처럼 `RunPolicyKey` 이름으로 등록한다(feature/tracking `TrackingModule`). 003 정책이 등록되기 전에는 측정 시작이 Validation(NOT_ALLOWED, "policy")이다. → 2026-10-28 확인: 003 `ASSESSMENT`·007 `INTERVAL` 정책이 등록돼 있고 T080에서 확인했다.

- **001 (2026-10-27 T049·T081에서 발견) 계정 DB 닫기 순서**: `UserDatabaseProvider.delete()`·`lock()`이 `current`를 null로 바꾸기 전에 DB를 닫는다. 그래서 `observeAccount`로 구독 중인 쿼리(`SyncCoordinatorImpl.observeStatus`의 `OutboxDao.observeCount`, `RunDao.observeAggregate`)가 닫힌 pool을 만나 앱이 죽는다(`IllegalStateException: connection pool has been closed`, `SQLException 21`). 테스트는 화면을 닫고 3초 기다린 뒤 지워 피했다. 로그아웃·탈퇴 때도 같은 race가 날 수 있어 001에 "Flow를 먼저 내리고 닫기"를 요청한다. → 2026-10-28 확인: dev 67b66088(011 U6, 2026-10-27)이 잠금·삭제 때 `current`를 먼저 비우고 닫힌 DB의 조회 실패를 삼키게 고쳤다. 006 테스트의 3초 대기를 빼고 T049·T080·T082 계측 테스트 8개를 에뮬레이터에서 3번 돌려 앱이 죽지 않는 것을 확인했다. 001 Bug S15P31E104-297은 코드 변경 없이 이 수정으로 닫는다.
- **012 (2026-10-27 T049에서 발견) 알림 진입 화면**: `core/data` `ReminderNotifications`도 `getLaunchIntentForPackage`로 앱을 열어 debug 빌드에서 샘플 주입 화면(`SampleInjectorActivity`)이 열린다. 006은 S15P31E104-275에서 앱 기본 taskAffinity의 launcher를 고르게 고쳤다. 012도 같은 방식으로 고치면 된다. → 2026-10-28 dev 04ff752f(014 P7 T072)가 debug manifest의 MainActivity에만 INFO category를 붙여, `getLaunchIntentForPackage`를 쓰는 006·012·014 알림이 모두 본 앱을 연다. taskAffinity 방식은 fakeDebug의 기록 확인 화면(`RecordsDebugActivity`, 기본 taskAffinity)을 골라 T049가 실패해서 S15P31E104-275도 INFO 방식으로 되돌렸다. 012·014 Bug S15P31E104-298·299는 코드 변경 없이 이 수정으로 닫는다.
- **오디오 포커스 (2026-10-27 T081에서 확인)**: Android 15 이상은 앱이 화면에 없고 FGS가 막 뜬 때 오디오 포커스를 거절한다(`AS.HardeningEnforcer`). 시작 버튼은 화면에서 누르므로 시작 안내는 영향이 없고, 화면 밖 달리는 중 안내(배터리 등)는 재생됐다. 실기기 T087에서 화면 끈 채 안내가 `FOCUS_DENIED`로 빠지지 않는지 함께 본다. T087은 2026-10-28 미실시로 완료 처리해 실기기 테스트 때 본다.

- **001 (2026-10-28 T082에서 발견) 긴 기록의 tracking outbox 행**: 6시간 기록의 종료 tracking payload가 3.4MB라 Android CursorWindow(2MB)를 넘는다. 그 행을 Room으로 읽으면(`OutboxDao.listByEntity`·전송 대상 조회) `SQLiteBlobTooBigException`이 나서 약 3시간 넘는 기록은 서버로 보내지 못하고 그 계정 동기화가 막힐 수 있다. 001에 payload를 나눠 저장하거나 보낼 때 run 표에서 다시 만드는 방식을 요청한다. 001 Bug S15P31E104-304로 올렸다.

### Story 안 순서

- 테스트 → domain 규칙 → source·audio adapter → 엔진 연결 → 화면 순서
- 같은 파일(`RunEngine.kt`, `RunScreen.kt`, `RunTrackingService.kt`)을 고치는 task는 병렬로 하지 않는다.

---

## Parallel Example: User Story 1

```text
# 테스트를 먼저 같이 작성
T024 LocationFilterTest
T025 SplitAndGapCalculatorTest
T026 ContinuousAndCompletionTest
T027 RunEngineTest
T028 RunRecoveryTest
T029 RunStartWriterTest
T030 RunFinishRetryTest

# 서로 다른 파일의 규칙·adapter를 같이 구현
T031 LocationFilter.kt
T032 SplitCalculator.kt, gap/GapCalculator.kt
T033 ContinuousMovingTracker.kt, CompletionEvaluator.kt
T034 FusedLocationSource.kt
T035 BarometerSource.kt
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
2. Phase 3 US1: 화면 끔 기록·멈춤 감지·종료·복구
3. 멈추고 검증: `TRACK_400M_5LAPS` 재생, instrumentation T049, 가능하면 현장 테스트 T083·T084를 먼저 돌려 기록 안정성을 확인한다.

### 점진 추가

1. US2 케이던스 → US3 음성 안내(여기까지 P1, 003·007·008 실제 연동 가능)
2. US4 메트로놈, US5 자동 일시정지(P2)
3. US6 맞바람(P3)
4. Polish: 001 1.1.0 계약 반영 확인, 연동 확인, 장시간 기록, 현장 테스트

### 여러 명이 나눌 때

- Foundational 뒤 한 명은 US1 엔진·서비스, 다른 사람은 domain 규칙(T050·T052·T058·T060·T066·T068·T076·T077)과 테스트를 먼저 만든다. 엔진 연결은 US1이 끝난 뒤 순서대로 붙인다.
