Epic: S15P31E104-234

# Tasks: 러닝 시뮬레이터와 웹 조작 대시보드

**Input**: `specs/015-run-simulator/`의 spec.md, plan.md, research.md, data-model.md, contracts/(web-protocol.md, scenario-format.md), quickstart.md

**Prerequisites**: 001 Setup·Foundational, 006 엔진(`RunEngine`·`RunEngineRunner`·`RunEngineFactory`·`VoiceGuidanceQueue`·`RunRecovery`)이 dev에 있다. 007·008·013이 덜 됐으면 해당 기본 시나리오는 001 FR-021 샘플(SAMPLE)로 먼저 검증하고 통합 통과로 세지 않는다.

**Tests**: spec FR-009(자동 테스트 재사용)와 plan Testing에 따라 넣는다. core:simulator는 JUnit5 JVM 테스트, 엔진 결합은 `feature/tracking` 로컬 JVM 테스트(coroutines-test 가상 시간), 서버·명령은 `app` testDebug, 앱·웹 연결과 성능은 Polish의 실기기 검증에 둔다. 각 phase에서 테스트 task를 구현 task보다 앞에 둔다.

**Organization**: User Story별로 phase를 나눠 각 Story를 따로 구현·검증할 수 있게 했다. 대상은 Android 휴대폰 debug 빌드뿐이다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있음
- **[Story]**: User Story phase의 task만 `[US1]`처럼 표시
- 공통 접두어
  - sim: `android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/`
  - sim test: `android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/`
  - sim res: `android/core/simulator/src/main/resources/`
  - tracking: `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/`
  - app sim: `android/app/src/debug/kotlin/com/learnrun/app/simulator/`
  - app sim test: `android/app/src/testDebug/kotlin/com/learnrun/app/simulator/`
  - web: `android/app/src/debug/assets/simulator/`

---

## Phase 1: Setup (S15P31E104-235)

**Purpose**: 새 JVM 모듈, debug 전용 의존성, 동봉할 웹 라이브러리

- [x] T001 순수 Kotlin/JVM `:core:simulator` 모듈 생성과 `settings.gradle.kts` 등록. 의존은 `core:domain`, coroutines, kotlinx-serialization-json만 둔다 (android/core/simulator/build.gradle.kts, android/settings.gradle.kts)
- [x] T002 version catalog에 NanoHTTPD·nanohttpd-websocket 2.3.1 추가. app은 `debugImplementation`으로 `core:simulator`와 NanoHTTPD를, `feature:tracking`은 `testImplementation`으로 `core:simulator`를 참조한다 (android/gradle/libs.versions.toml, android/app/build.gradle.kts, android/feature/tracking/build.gradle.kts)
- [x] T003 새 의존성에 맞춰 `:core:simulator`·`:app`·`:feature:tracking`의 gradle.lockfile 갱신과 잠금 상태 클린 빌드 확인 (android/core/simulator/gradle.lockfile, android/app/gradle.lockfile, android/feature/tracking/gradle.lockfile)
- [x] T004 [P] Leaflet 1.9.4와 uPlot 1.6.32 파일·LICENSE를 동봉하고 버전·SHA-256·출처를 기록 (android/app/src/debug/assets/simulator/vendor/, android/app/src/debug/assets/simulator/vendor/VENDOR.md)

---

## Phase 2: Foundational (S15P31E104-236)

**Purpose**: 006 엔진에 시간·입력 공급 seam을 넣고, 모든 Story가 쓰는 시나리오·가상 시간·입력 생성 코어를 만든다. 006·008·013 규칙과 임계값은 바꾸지 않는다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

### 기존 코드 seam (006·013 경계)

- [x] T005 [P] 대기·timeout 포트 `RunWaiter`(가상/실제 공용 `delay`, `withTimeoutOrNull`)와 걸음·기압·배터리 입력 포트(`StepReadings`·`PressureReadings`·`BatteryLevels`, 각각 Flow와 available) 정의 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/TrackingInputs.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunWaiter.kt)
- [x] T006 [P] `RunEngineRunner` 대기 테스트: 가짜 `RunWaiter`로 tick·wake·종료 저장 재시도가 모두 포트를 거치는지, 실제 구현이면 기존 동작과 같은지 확인 (android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineRunnerWaiterTest.kt)
- [x] T007 `RunEngineRunner`의 tick·wake·종료 저장 재시도 대기를 `RunWaiter`로 바꾼다. 기본 바인딩은 기존 `delay`와 SystemClock (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngineRunner.kt)
- [x] T008 `VoiceGuidanceQueue`의 gather delay와 timeout을 `RunWaiter`로 바꾸고 기존 `VoiceGuidanceQueueTest` 통과 확인 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/audio/VoiceGuidanceQueue.kt)
- [x] T009 `RunEngineFactory`가 `StepCounterSource`·`BarometerSource`를 직접 받지 않고 T005 포트를 받게 바꾸고, 실제 구현 바인딩 추가 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngineFactory.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/di/TrackingModule.kt)
- [x] T010 `RunTrackingService`의 배터리 브로드캐스트를 `BatteryLevels` 포트로 받게 바꾼다. 경고 기준·안내 규칙은 그대로 둔다 (android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/service/RunTrackingService.kt)
- [x] T011 [P] 맞바람 판정 날씨 seam 테스트: 실행 중 바뀐 바람 입력이 다음 100m 구간부터 반영되고 기존 맞바람 테스트가 모두 통과 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/HeadwindWeatherInputTest.kt)
- [x] T012 `HeadwindDetector`·`RunEngine`이 생성 때 고정한 weather 대신 현재 날씨 입력을 받을 수 있게 seam 추가. 판정식·100m 집계·안내 규칙 유지 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/HeadwindDetector.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt)
- [x] T013 위치·시계·대기·걸음·기압·배터리·워치 바인딩을 소유 모듈의 debug/release 소스셋으로 나눈다. release는 실제 구현만, debug는 실행 준비 때 실제/가상 중 하나로 잠그는 전환형 입력 묶음(`SwitchableTrackingInputs`)을 바인딩한다 (android/core/data/src/release/, android/core/data/src/debug/, android/feature/tracking/src/release/, android/feature/tracking/src/debug/)
- [x] T014 [P] 전환형 입력 테스트: 가상 모드 동안 실제 소스 값이 0건 들어오고, 실행 종료 뒤 실제 모드가 정상 동작하며, 이전 실행의 늦은 콜백은 세대 식별자로 버린다 (android/feature/tracking/src/testDebug/kotlin/com/learnrun/feature/tracking/simulator/SwitchableTrackingInputsTest.kt)
- [x] T015 시뮬레이터 실행용 저장 공간 분리: 실행별 테스트 Room DB·설정·outbox namespace 선택과 동기화·네트워크 전송 차단 seam (android/core/data/src/main/kotlin/com/learnrun/core/data/di/DataModule.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/SimulatorStorage.kt)

### 시뮬레이터 코어 (core:simulator)

- [x] T016 [P] 시나리오 파서 테스트: scenario-format 1.0.0 필수 필드, 종료 시각·종료 명령 누락, 같은 시각 order 중복, 겹치는 구간, 크기 상한, baseline 불일치가 항목별 오류로 거절된다 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/scenario/ScenarioParserTest.kt)
- [x] T017 `Scenario`·`VirtualRunner`·`VirtualCourse`·`ScheduledEvent`·`Expected` 직렬화 모델 정의 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/scenario/Scenario.kt)
- [x] T018 시나리오 파서·검증기 구현. 오류는 `{path, code, message}` 목록으로 반환하고 일부만 받아들이지 않는다 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/scenario/ScenarioParser.kt)
- [x] T019 [P] 가상 시간 진행기 테스트: 배속 1/10/60과 도중 전환에서 deadline 생략 0건, 일시정지 중 진행 0, 같은 시각 처리 순서(이벤트·명령 → 입력 채널 → tick/wake → 파생 처리) 고정 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/time/VirtualTimelineTest.kt)
- [x] T020 가상 시간 진행기 `VirtualTimeline`과 이를 따르는 `MonotonicClock`·`Clock`·`RunWaiter` 구현. 시나리오의 startedAt·zoneId·monotonicOrigin·bootCount를 고정한다 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/time/VirtualTimeline.kt)
- [x] T021 [P] simulator-1 GPS 오차 난수 구현과 테스트: `seed|channel|sampleIndex|component` SHA-256 counter, 누락 여부와 무관하게 같은 index는 같은 값, 반경이 지정 오차 이하 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/random/DeterministicNoise.kt, android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/random/DeterministicNoiseTest.kt)
- [x] T022 [P] 코스 보간 테스트: 거리→위치·고도 보간, 반열림 구간, 반복 코스 끝/시작 연결, 반복 끝에서 STOP (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/course/CourseTrackTest.kt)
- [x] T023 코스 보간 `CourseTrack` 구현 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/course/CourseTrack.kt)
- [x] T024 [P] 러너 모델 테스트: 체력 preset, 피로 곡선 선형 보간 뒤 유지, 항목별 override 우선과 해제 시 현재 곡선 복귀, RUN/WALK/STOP별 이동·걸음·심박, 소수 걸음 누적 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/runner/RunnerModelTest.kt)
- [x] T025 러너 모델 `RunnerModel` 구현 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/runner/RunnerModel.kt)
- [x] T026 [P] 이벤트 일정 테스트: 예약 이벤트 순서, 겹친 GPS·워치 끊김은 마지막 구간 끝에서 복구, 워치 연결 끊김은 측정 지속·방전은 측정 중단 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/event/EventScheduleTest.kt)
- [x] T027 이벤트 일정 `EventSchedule`과 입력 소스 상태(GPS 끊김 집합, 워치 연결·측정·배터리, 휴대폰 배터리) 구현 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/event/EventSchedule.kt)
- [x] T028 [P] 입력 생성기 테스트: 입력 간격마다 위치·걸음·기압·워치 `InputEnvelope` 생성, null 누락과 0 구분, 측정·도착 시각 분리, 같은 시나리오·seed면 입력 digest 동일 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/input/InputGeneratorTest.kt)
- [x] T029 입력 생성기 `InputGenerator` 구현 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/input/InputGenerator.kt)
- [x] T030 [P] 결과 비교기 테스트: 실행 ID·실제 시각 제외, 논리 runId 대응, 지정 정밀도, 첫 불일치의 가상 시각·JSON 경로·기대/실제 값 보고 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/result/ResultComparatorTest.kt)
- [x] T031 실행 로그 모델(append-only 이벤트, sequence, 입력 digest)과 결과 비교기 구현 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/result/ExecutionLog.kt, android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/result/ResultComparator.kt)

**Checkpoint**: seam과 시뮬레이터 코어가 JVM 테스트로 통과한다. 기존 006 테스트도 모두 통과한다.

---

## Phase 3: User Story 1 - 시나리오로 가상 러닝을 재생하고 웹에서 본다 (Priority: P1) 🎯 MVP (S15P31E104-237)

**Goal**: 앱에서 시나리오를 골라 1x·10x·60x로 재생·일시정지하고, PC 브라우저에서 지도·차트·상태·로그를 읽기 전용으로 본다. 같은 시나리오를 JVM 자동 테스트로 돌려 결과까지 100% 같게 비교한다.

**Independent Test**: 웹 조작이나 코스 편집 없이 30분 시나리오를 앱에서 재생한다. 배속별로 같은 가상 시각에 같은 입력이 공급되고 웹에 진행이 보이며, JVM 자동 테스트 10회 반복에서 기록·판정·코칭 결정까지 같으면 통과.

### Tests for User Story 1

- [x] T032 [US1] 엔진 결합 JVM harness: 한 `TestCoroutineScheduler`에 `VirtualTimeline`·`InputGenerator`·실제 `RunEngine`·`VoiceGuidanceQueue`(고정 완료 지연 가짜 출력)를 붙이고 같은 시각 처리 순서대로 drain한다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/SimulationHarness.kt)
- [x] T033 [P] [US1] 기본 시나리오 `normal-run.json`과 기대 결과 작성. 기대값은 006 규칙과 기존 fixture를 근거로 리뷰해 정한다 (android/core/simulator/src/main/resources/scenarios/normal-run.json)
- [x] T034 [P] [US1] 기본 시나리오 `pace-excursion.json`(빠름 확정·범위 복귀 코칭)과 기대 결과 (android/core/simulator/src/main/resources/scenarios/pace-excursion.json)
- [x] T035 [P] [US1] 기본 시나리오 `interval-run.json`(007 구간 전환)과 기대 결과. 007이 없으면 capabilities를 SAMPLE로 둔다 (android/core/simulator/src/main/resources/scenarios/interval-run.json)
- [x] T036 [P] [US1] 기본 시나리오 `late-fatigue.json`(후반 페이스 저하·심박 상승, 008 피로 결과)과 기대 결과. 008이 없으면 SAMPLE (android/core/simulator/src/main/resources/scenarios/late-fatigue.json)
- [x] T037 [US1] 재현성 테스트: T033~T036 시나리오를 각각 10회 실행해 공급 입력·기록·구간 전환·판정·코칭 결정 정규화 결과 100% 일치, 일부러 바꾼 fixture에서 첫 불일치 보고 확인 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ScenarioDeterminismTest.kt)
- [x] T038 [US1] 일시정지 테스트: 가상 10분에서 진행기를 멈췄다 재개해도 입력·예약·판정 대기 잔량이 그대로이고 결과가 멈추지 않은 실행과 같으며 Pause(MANUAL)가 생기지 않는다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/SimulatorPauseTest.kt)
- [x] T039 [P] [US1] 로컬 서버 접근 테스트: loopback 바인딩, 토큰 없는 조회·조작 거절, Host·Origin 검사, 새 세션이 이전 세션을 닫음, 끄면 토큰·소켓 폐기 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/server/SimulatorServerAuthTest.kt)
- [x] T040 [P] [US1] 관찰 스트림 테스트: snapshot 경계 S 이후 증분만 보내고, 재접속하면 1..S 누적 로그를 페이지로 재전송한 뒤 replay.complete, sequence 중복 제거 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/server/ObservationStreamTest.kt)

### Implementation for User Story 1

- [x] T078 [US1] 시나리오 계약 initialData에 004 기반 상태 `stage`(001 FoundationState + 004 StageLadder)를 넣고 profile을 001 ProfileView로 정한다. 실행 준비 때 복원 순서와 거절 조건을 적는다 (specs/015-run-simulator/contracts/scenario-format.md, specs/015-run-simulator/data-model.md, specs/015-run-simulator/research.md)
- [x] T079 [US1] 시나리오 parser가 initialData.stage·profile 형식을 검사하고, 기본 시나리오 4종에 profile·stage를 넣어 initialDataHash를 다시 계산한다 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/scenario/ScenarioParser.kt, android/core/simulator/src/main/resources/scenarios/)
- [x] T080 [US1] 실행 준비 때 테스트 저장 공간에 initialData(profile·foundation·ladders)를 기존 debug seed writer로 복원하고, 복원한 상태로 controller가 만든 시작 조건이 startCondition과 같은지 확인한다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/InitialDataSeeder.kt)
- [x] T041 [US1] 시뮬레이션 실행 세션: DISABLED→READY→PREPARING→PLAYING↔PAUSED→COMPLETED/STOPPED/FAILED 전이, 실행 준비 때 입력 모드·저장 공간 잠금, 실제 경과 시간×배속으로 진행 목표를 정하되 모든 deadline을 순서대로 처리 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt)
- [x] T042 [US1] 입력 다리: `InputGenerator` 출력을 `SwitchableTrackingInputs`의 가상 소스로 흘리고, 앱 run 시작 성공을 확인한 뒤 공급을 시작하며, 코스 구간의 바람 값을 T012 날씨 seam으로 공급하며(FR-022), 종료 시각에 저장된 종료 명령을 `RunSessionController`로 보내 결과 저장 완료를 확인 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorInputBridge.kt)
- [x] T043 [US1] 실행 로그 파일 저장: simulationId별 append-only 기록, 저장 공간 부족은 FAILED, 새 실행 때 이전 결과 보관 후 초기 데이터 복원 (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/ExecutionLogStore.kt)
- [x] T044 [US1] debug Hilt 모듈: 세션·입력 다리·저장소·서버 바인딩 (android/app/src/debug/kotlin/com/learnrun/app/simulator/di/SimulatorModule.kt)
- [x] T045 [US1] `docs/design/screens.md`에 015 debug 시뮬레이터 화면(Figma 노드 없음, 기존 debug 화면처럼 designsystem 컴포넌트만 사용)을 기록하고 필요한 토큰이 `DESIGN.md`에 있는지 확인 (docs/design/screens.md)
- [x] T046 [US1] 시뮬레이터 조작 화면과 debug 진입점: 시나리오 선택, 시작 전 가상 러너 체력 preset 선택과 기본값(평소 페이스·최대 심박·케이던스) 편집(FR-014), 실행 시작·중단, 1x·10x·60x, 일시정지·재개, 재생 상태와 러닝 상태 분리 표시, 웹 서버 켜기·끄기와 접속 토큰 표시. `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt, android/app/src/debug/AndroidManifest.xml)
- [x] T047 [US1] 로컬 서버: `127.0.0.1:18765` NanoHTTPD+WebSocket, 정적 assets 제공(경로 traversal 거절), `POST /session`(토큰 확인 후 세션 키), WS 첫 auth, 포트 충돌 오류 표시 (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorServer.kt)
- [x] T048 [US1] 관찰 스트림: snapshot·input.batch·engine.changed·run.event·coaching.decision·source.changed·execution.finished 발행, sequence·virtualAtMs·order 부여, 재접속 replay, `GET /executions/{id}/snapshot`·`/events` (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/ObservationStream.kt)
- [x] T049 [US1] 대시보드 shell: 토큰 입력과 세션 열기, WS 연결·재접속, snapshot 기준 상태와 누적 로그 복원, 미사용·SAMPLE 표시 (android/app/src/debug/assets/simulator/index.html, android/app/src/debug/assets/simulator/app.js)
- [x] T050 [P] [US1] 대시보드 지도: 코스·실제 위치·오차 위치·앱 기록 경로를 구분하고 GPS 공백은 잇지 않는다. OSM 타일 실패에도 경로는 보인다 (android/app/src/debug/assets/simulator/map.js)
- [x] T051 [P] [US1] 대시보드 차트: 가상 시간축의 페이스·심박, 공급 값과 앱 계산 값 범례 분리, null은 0이 아닌 공백 (android/app/src/debug/assets/simulator/charts.js)
- [x] T052 [P] [US1] 대시보드 상태·로그 패널: 시나리오·seed·재생 상태·배속·가상 경과 시간, 러닝·구간·인터벌·피로·워치 상태, 가상 시각순 누적 이벤트 로그 (android/app/src/debug/assets/simulator/status.js)

**Checkpoint**: US1만으로 앱 재생·배속·일시정지·웹 관찰·JVM 재현성 검증이 된다.

---

## Phase 4: User Story 2 - 웹에서 러너 상태를 바꾸고 장애를 재현한다 (Priority: P2) (S15P31E104-238)

**Goal**: 실행 중 웹에서 페이스·심박·케이던스·피로 곡선·걷기·멈춤을 바꾸고 GPS 끊김·워치 끊김·배터리 부족을 재현한다. 조작 이력을 시나리오로 내보내 JVM에서 다시 돌린다. 개발자가 강제 종료한 뒤 재실행하면 복구 선택 후 공급을 이어 간다.

**Independent Test**: 코스 편집 없이 준비된 시나리오를 앱에서 시작하고, 웹에서 상태 변경과 각 장애를 한 번씩 실행해 공급 값·앱 반응·로그를 확인한다. 저장한 조작 이력을 JVM으로 재생해 같은 결과가 나오면 통과.

### Tests for User Story 2

- [x] T053 [P] [US2] 기본 시나리오 `gps-outage.json`(fix 누락 중 실제 코스 이동 지속, 006 공백·복구)과 기대 결과 (android/core/simulator/src/main/resources/scenarios/gps-outage.json) (S15P31E104-261)
- [x] T054 [P] [US2] 기본 시나리오 `watch-reconnect.json`(휴대폰+워치, 연결 끊김 중 측정 지속·재전송, 013 출처·중복 처리)과 기대 결과. 013이 없으면 SAMPLE (android/core/simulator/src/main/resources/scenarios/watch-reconnect.json) (S15P31E104-261)
- [x] T055 [US2] T037 재현성 테스트에 T053·T054를 추가하고, 워치 공백을 휴대폰 케이던스로 메우는 사례 0건 확인 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ScenarioDeterminismTest.kt) (S15P31E104-261)
- [x] T056 [P] [US2] 실시간 조작 테스트: override·피로 곡선·movement 명령이 다음 입력 경계에 반영되고, 정지 중 명령은 QUEUED로 접수 순서대로 재개 직후 적용 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/control/RunnerControlTest.kt) (S15P31E104-261)
- [x] T057 [P] [US2] 명령 처리 테스트: 전체 검증 뒤 원자 적용, 상태·과거 시각·범위 오류 거절과 항목별 이유, 정지 중 QUEUED 후 재개 때 APPLIED, 실행 종료 때 미적용 요청 REJECTED, 비활성 기능은 FEATURE_UNAVAILABLE (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/server/CommandProcessorTest.kt) (S15P31E104-261)
- [x] T058 [P] [US2] 조작 이력 내보내기 테스트: 정지 중 여러 변경→재개→내보내기→JVM 재생에서 적용 가상 시각·값·순서 일치, 거절·미적용 명령 재생 0건 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/scenario/ScenarioExporterTest.kt) (S15P31E104-261)

### Implementation for User Story 2

- [x] T059 [US2] 러너 실시간 조작 `RunnerControl`: runner.override·runner.fatigue·runner.movement를 입력 경계에 적용하고 적용 시각·순서를 기록 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/control/RunnerControl.kt) (S15P31E104-261)
- [x] T060 [US2] 장애 입력 연결: source.outage·restore·battery를 `EventSchedule`에 즉시·예약으로 넣고, 입력 다리에서 GPS fix 중단, 워치 미전달 버퍼와 재연결 전달, 워치 방전 측정 중단, 휴대폰·워치 배터리 값을 `BatteryLevels`·워치 상태로 공급 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorInputBridge.kt) (S15P31E104-261)
- [x] T061 [US2] 명령 처리기: command.result 상태(QUEUED/APPLIED/REJECTED)와 오류 목록, requestId로 응답 짝짓기, 실행 종료 때 미적용 요청 REJECTED 마감 (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/CommandProcessor.kt) (S15P31E104-261)
- [x] T062 [US2] 웹 재생 제어 명령(playback.speed·pause·resume)을 세션에 연결. 정지 중에도 즉시 처리 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt) (S15P31E104-261)
- [x] T063 [US2] 조작 이력을 새 scenario revision으로 내보내기와 `GET /executions/{id}/export` (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/scenario/ScenarioExporter.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/server/ObservationStream.kt) (S15P31E104-261)
- [x] T064 [US2] 강제 종료 뒤 재실행 흐름: RECOVERY_WAIT에서 006 복구 선택을 기다리고, RESUME이면 새 simulationId로 시나리오 `recovery.resumeAtMs`부터 공급, FINISH면 공급하지 않음. 시뮬레이터 상태·checkpoint를 대신 복원하지 않는다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorRecovery.kt) (S15P31E104-261)
- [x] T065 [US2] 대시보드 조작 패널: 페이스·심박·케이던스 지정·자동 복귀, 피로 곡선, 달리기·걷기·멈춤, GPS·워치 끊김과 복구, 배터리, 배속·일시정지, 명령 결과와 거절 이유 표시, 연결이 끊긴 명령은 자동 재전송하지 않고 재접속 후 누적 로그에서 결과 확인 (android/app/src/debug/assets/simulator/controls.js) (S15P31E104-261)
- [x] T115 [P] [US2] 시뮬레이터 실행 중 휴대폰+워치 시나리오가 휴대폰 방식으로 바뀌지 않는지 보는 테스트: 가상 입력을 설치한 동안 워치 시작 확인이 PHONE_WATCH 그대로 시작을 허용하고, 설치 전·해제 뒤에는 실제 013 확인을 그대로 부른다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/SimulatorWatchStartTest.kt) (S15P31E104-368)
- [x] T116 [US2] debug 전환형 워치 시작 확인: `SwitchableTrackingInputs`가 설치된 동안만 013 `WatchStarter.confirm`을 가상 확인으로 대신하고 abort는 아무것도 하지 않는다. 평소에는 실제 013 구현을 그대로 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/watch/) (S15P31E104-368)
- [x] T117 [US2] 에뮬레이터에서 watch-reconnect를 앱으로 재생해 판정 PASS를 확인하고 quickstart 결과 기록의 SC-006·009를 갱신한다 (T054 변경) (specs/015-run-simulator/quickstart.md) (S15P31E104-368)

**Checkpoint**: US1·US2가 각각 독립적으로 동작한다.

---

## Phase 5: User Story 3 - 기본 코스와 GPX로 코스를 준비한다 (Priority: P3) (S15P31E104-239)

**Goal**: 다음 실행에 쓸 코스를 기본 코스 3종이나 GPX로 준비하고, 구간별 고도·바람·GPS 오차·끊김을 넣어 저장·불러오기 한다.

**Independent Test**: 실시간 조절 없이 기본 코스 선택과 GPX 불러오기로 각각 코스를 준비해 구간 설정을 넣어 저장한다. 다시 불러온 코스가 같고 재생 중 지정 구간에서 지정 입력이 공급되면 통과.

### Tests for User Story 3

- [x] T066 [P] [US3] 코스 검증 테스트: 점 2개 이상, 좌표 범위, 거리 재계산, 겹치는 구간·고도 경계 불일치 거절, 반복 코스 폐경로 조건, 오류는 항목별로 모두 보고 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/course/CourseValidatorTest.kt) (S15P31E104-262)
- [x] T067 [P] [US3] 코스 저장 테스트: 기본 코스·GPX 변환 코스를 구간 설정과 함께 저장·재로드했을 때 경로·구간·반복 100% 일치, 검증 실패·1MiB 초과 시 저장된 코스 유지, 실행 중 저장한 코스가 현재 실행에 반영되지 않음 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/storage/CourseStoreTest.kt) (S15P31E104-262)

### Implementation for User Story 3

- [x] T068 [P] [US3] 기본 코스 400m 트랙·5km 평지·언덕 코스 리소스 (android/core/simulator/src/main/resources/courses/track-400m.json, android/core/simulator/src/main/resources/courses/flat-5k.json, android/core/simulator/src/main/resources/courses/hill.json) (S15P31E104-262)
- [x] T069 [US3] 코스 검증기 `CourseValidator`와 구간 설정 정규화(고도 누락 0m 경고 포함) (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/course/CourseValidator.kt) (S15P31E104-262)
- [x] T070 [US3] 코스 저장소와 course.save 명령(WS 1MiB 이하, 원자 검증·교체) (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/CourseStore.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/server/CommandProcessor.kt) (S15P31E104-262)
- [x] T071 [P] [US3] 대시보드 GPX 가져오기: DOMParser로 trkseg·rte 후보 추출과 하나 선택, 시간 필드 무시, 외부 선언·잘못된 좌표·점 부족 거절, 고도 누락 경고, 코스 JSON으로 변환 (android/app/src/debug/assets/simulator/gpx.js) (S15P31E104-262)
- [x] T072 [US3] 대시보드 코스 패널: 기본 코스 선택, 경로·총거리·고도·반복 미리보기, 구간별 고도·풍향·풍속·GPS 오차·끊김 편집과 저장, 거절 이유 표시 (android/app/src/debug/assets/simulator/course.js) (S15P31E104-262)

**Checkpoint**: 세 Story가 모두 독립적으로 동작한다.

---

## Phase 6: Polish & Cross-Cutting Concerns (S15P31E104-240)

**Purpose**: 릴리스 제외 확인, 실기기 성능 측정, 문서 정리

- [x] T073 릴리스 누출 검사 task: `serverReleaseRuntimeClasspath`에 core:simulator·fixtures·NanoHTTPD가 없고, release APK의 DEX·assets·manifest에 시뮬레이터 패키지·Activity·scenarios·simulator assets가 없는지 확인하는 Gradle task를 추가하고 MR 전에 실행한다. 레포에 CI 설정이 아직 없으므로 CI 연결은 범위 밖이다 (android/app/build.gradle.kts) (S15P31E104-263)
- [x] T074 실기기 성능 측정: 30분 시나리오 60x가 결과 확인까지 1분 이내(SC-001), 배속별 웹 갱신 1초 이내·누적 이벤트 누락 0건(SC-003), 명령 종류별 20회 반영 1초 이내(SC-004)를 측정해 기록 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)
- [x] T075 접근 차단 실기기 확인: 서버를 켜지 않은 상태, 끈 뒤 기존 연결, 잘못된 토큰, 외부 Origin의 조회·조작 성공 0건, 테스트 기록의 운영 목록·outbox·서버 전송 0건 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)
- [x] T076 앱 재생 재현성 instrumentation test: 같은 시나리오를 1x·10x·60x로 각각 재생해 실행 로그의 공급 입력 digest가 모두 같은지 확인(FR-008·SC-002 앱 부분) (android/app/src/androidTestDebug/kotlin/com/learnrun/app/simulator/AppReplayInputDigestTest.kt) (S15P31E104-263)
- [x] T077 quickstart.md 전 절차를 실행하고 SC-001~009 결과(PASS/FAIL/미검증, SAMPLE 구분)를 결과 기록 절에 남긴다 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)
- [x] T120 앱 재생 진행기의 깨운 코루틴 상한(0.2초)과 입력 처리 상한(1초)을 나눠, 음성 안내 때 60x 웹 갱신이 1초 넘게 멈추지 않게 한다. T117 뒤 late-fatigue 60x 최대 간격이 1,049ms로 늘어 찾았다 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/time/VirtualTimeline.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt) (S15P31E104-369)
- [x] T118 SC-003의 1x 판정을 입력 주기(1초)+0.2초 기준으로 다시 기록한다 (T077 변경) (specs/015-run-simulator/quickstart.md) (S15P31E104-369)
- [x] T119 실기기에서 성능(SC-001·003·004)과 접근 차단(SC-008)을 다시 측정해 에뮬레이터 결과와 함께 기록한다 (T074·T075 변경) (specs/015-run-simulator/quickstart.md) (S15P31E104-369)

---

Phase 7~9는 2026-10-29 spec 갱신(US4·US5, FR-024 수정·FR-025~035, SC-010~014)으로 더했다. 태스크 ID는 이미 쓰인 T078~T080 다음인 T081부터 쓴다. 전제: S15P31E104-340(MR !310: 시뮬레이터 화면 세션 복원·본 앱 러닝 차단·러너 값 변경 표시·대시보드 재접속과 ping·닫힌 로그 쓰기 수정)이 dev에 머지돼 있다. fake flavor 반영 모드의 신뢰는 S15P31E104-342(가짜 서버 상태 저장)에 기댄다.

## Phase 7: User Story 4 - 현장 테스트에서 결과 판정과 연결을 바로 한다 (Priority: P2) (S15P31E104-348)

**Goal**: 실행이 끝나면 기대 결과를 항목별로 판정해 앱과 웹에 보이고, PC 명령 하나로 대시보드에 접속하며, 웹에서 시나리오를 골라 실행을 시작·중단한다.

**Independent Test**: 기본 시나리오 하나를 시나리오 값 그대로 끝까지 재생해 앱과 웹에 같은 판정이 나오는지, 러너 값을 바꾼 실행은 NOT_COMPARED가 나오는지 본다. `python scripts/simulator_connect.py` 한 번으로 토큰 입력 없이 대시보드가 열리고, 웹에서 시작한 실행이 앱에서 시작한 것과 같은 결과를 내면 통과.

### Tests for User Story 4

- [x] T081 [P] [US4] 결과 판정 테스트: 모두 통과면 PASSED, 하나라도 실패면 FAILED와 가장 이른 atMs의 firstMismatch, 중단 실행은 마지막 가상 시각 뒤 항목과 결과에 없는 path를 NOT_EVALUABLE로(실패로 세지 않음), comparison=DISABLED면 NOT_COMPARED와 reasons, assertions가 비면 NO_ASSERTIONS (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/judge/ExecutionJudgeTest.kt)
- [x] T082 [P] [US4] 판정 일치 테스트: harness로 기본 시나리오를 실행해 앱 경로(실행 로그·저장 기록에서 결과 JSON 조립)의 판정이 JVM 결과 JSON으로 `AssertionEvaluator`를 돌린 판정과 항목별로 100% 같다(SC-010) (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/judge/JudgementParityTest.kt)
- [x] T083 [P] [US4] 웹 실행 명령 테스트: `execution.start`는 READY·COMPLETED·STOPPED·FAILED에서만, 실행 중 INVALID_STATE, 로그인 전 NOT_SIGNED_IN, 본 앱 러닝 중 APP_RUN_ACTIVE, 모르는 이름 UNKNOWN_SCENARIO. 웹에서 시작한 실행은 storageMode=TEST·시나리오 러너 값이고 origin=WEB. `execution.stop`은 PLAYING·PAUSED에서만. 두 명령의 command.result는 누적 로그에 없고 보낸 소켓에만 온다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/server/ExecutionCommandTest.kt)
- [x] T084 [P] [US4] 서버 1.1.0 테스트: protocolVersion 1.1.0만 받고 1.0.0은 VERSION_UNSUPPORTED, `GET /scenarios` 목록, `GET /executions/{id}/judgement`는 판정 전 404 NOT_JUDGED·판정 뒤 ExecutionJudgement, 서버를 켜면 토큰 파일이 생기고 끄면 지워진다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/server/SimulatorServerAuthTest.kt)
- [x] T085 [P] [US4] 연결 스크립트 테스트: 가짜 adb로 기기 0·1·2대, 서버 꺼짐(토큰 파일 없음), 패키지 자동 선택(`com.learnrun.fake`·`com.learnrun`)과 `--package`, 열리는 주소가 `http://127.0.0.1:18765/#token=…`이고 표준 출력에 토큰이 없음 (scripts/tests/test_simulator_connect.py)

### Implementation for User Story 4

- [x] T086 [US4] `SimulationResultJson`과 그 입력 모델 `SimulationResult`(지금 testDebug `SimulationHarness.kt`)를 debug 소스셋으로 옮겨 앱과 JVM 테스트가 같은 결과 모델·JSON 생성기를 쓰게 한다. harness는 옮긴 모델을 만들고, 기존 testDebug 테스트가 그대로 통과해야 한다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulationResult.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulationResultJson.kt, android/app/src/testDebug/kotlin/com/learnrun/app/simulator/SimulationHarness.kt)
- [x] T087 [US4] 관찰 발행 확장: coaching.decision에 phraseKey, 새 이벤트 `execution.judged`, snapshot에 storageMode·startState·origin·comparison·judgement (web-protocol 8절) (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/ObservationPublisher.kt)
- [x] T088 [US4] 실행 시작 때 비교 여부 기록: 러너 값이 시나리오와 다르면 RUNNER_EDITED(바뀐 항목), 준비 코스를 쓰면 PREPARED_COURSE로 comparison=DISABLED를 실행에 남긴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt)
- [x] T089 [US4] `ExecutionJudge`: 실행 로그의 run.event·coaching.decision(REQUESTED)·fatigue.signal과, 실행 정리(`close`/`release`) 직전에 2초 제한으로 읽은 종료 확정 기록으로 결과 JSON을 조립해 `AssertionEvaluator`로 판정하고, 로그를 닫기 전에 `execution.judged`와 세션 상태에 남긴다. 기록을 못 읽으면 record 항목이 NOT_EVALUABLE이고, 판정 실패가 실행 상태·저장 공간 복귀를 바꾸지 않는다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/judge/ExecutionJudge.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt)
- [x] T090 [US4] `docs/design/screens.md`의 015 시뮬레이터 화면 항목에 판정 카드·웹 실행 요소를 적고 필요한 토큰이 `DESIGN.md`에 있는지 확인 (docs/design/screens.md)
- [x] T091 [US4] 앱 판정 카드: 판정 요약(PASSED/FAILED/PARTIAL/NOT_COMPARED/NO_ASSERTIONS), 항목별 결과, 최초 불일치(가상 시각·항목·기대·실제), NOT_COMPARED 이유와 바꾼 항목. 실행 전 비교 안 함 표시는 T108이 맡는다. `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt)
- [x] T092 [US4] 서버 1.1.0: protocolVersion 올림, `GET /scenarios`·`GET /executions/{id}/judgement`, 서버를 켠 동안 토큰을 `files/simulator/session-token`에 쓰고 끌 때 지운다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorServer.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/di/SimulatorModule.kt)
- [x] T093 [US4] `execution.start`·`execution.stop`: 서버 스레드에서 받아 앱 버튼과 같은 `SimulatorSession.start/stop`을 세션 스레드에서 부른다. 웹 시작은 TEST 저장 공간·시나리오 러너 값·origin=WEB. 거절 코드는 web-protocol 8절 (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorServer.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt)
- [x] T094 [P] [US4] 대시보드 1.1.0 연결: protocolVersion 1.1.0, 진입 주소의 `#token=`으로 세션을 열고 성공·실패와 관계없이 `history.replaceState`로 지운다 (android/app/src/debug/assets/simulator/app.js)
- [x] T095 [P] [US4] 대시보드 판정 패널: execution.judged·snapshot.judgement를 받아 요약·항목 표·최초 불일치를 보인다. 웹에서 다시 계산하지 않는다 (android/app/src/debug/assets/simulator/judgement.js, android/app/src/debug/assets/simulator/index.html)
- [x] T096 [P] [US4] 대시보드 실행 패널: `GET /scenarios`로 시나리오·배속을 고르고 실행 시작·중단, 거절 이유 표시. 저장 공간 선택·러너 편집은 넣지 않는다 (android/app/src/debug/assets/simulator/execution.js, android/app/src/debug/assets/simulator/index.html)
- [x] T097 [P] [US4] 연결 명령 `simulator_connect.py`(Python 3 표준 라이브러리): 기기 하나 확인 → `adb forward tcp:18765 tcp:18765` → `adb exec-out run-as <package> cat files/simulator/session-token` → 기본 브라우저로 `#token=` 주소 열기. 토큰은 출력하지 않고, 실패는 이유를 보이고 0이 아닌 코드로 끝낸다 (scripts/simulator_connect.py)

**Checkpoint**: US4만으로 현장에서 판정 확인·접속·웹 실행이 된다. US1~US3 동작은 그대로다.

---

## Phase 8: User Story 5 - 시뮬레이터 기록을 본 앱에 반영한다 (Priority: P3) (S15P31E104-349)

**Goal**: 실행 전에 저장 공간을 "본 앱에 반영"으로 고르면 백업 뒤 운영 계정에 기록하고, 본 앱 기록·결과·스테이지·연속 기록에서 확인한 뒤 되돌린다. 측정 전 계정에서 첫 측정 시나리오로 첫 측정 이후 흐름까지 이어 본다.

**Independent Test**: 측정 전 계정에서 first-assessment를 "본 앱에 반영 + 지금 계정 상태"로 실행해 본 앱 첫 측정 결과와 다음 화면이 이어지고, normal-run 반영 기록이 오늘 날짜로 보인 뒤 되돌리기로 계정 DB가 백업과 같아지면 통과.

### Tests for User Story 5

- [x] T098 [P] [US5] 시각 이동 테스트: startedAt' = T − endAtMs, monotonicOrigin' = elapsedRealtime(T) − endAtMs와 음수면 거절, bootCount는 기기 값. SCENARIO 시작 상태에서 initialData의 시각이 같은 Δ만큼 옮겨지고 localDate·belongingWeek가 zoneId로 다시 계산되며 events·expected의 atMs와 원본 시나리오는 그대로 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/scenario/ScenarioClockShiftTest.kt)
- [x] T099 [P] [US5] 백업·되돌리기 테스트: 계정 DB·-wal·-shm과 backup.json 생성, 되돌린 뒤 DB 내용이 백업과 같음, Room 스키마 버전이 다르면 거절, 계정마다 하나이고 덮어쓰기는 확인 플래그가 있어야 함, 시뮬레이터 실행·본 앱 러닝 중 거절, 복사 도중 실패하면 원래 파일 유지, 되돌린 뒤 `UserDatabaseProvider.current`가 새 DB로 다시 나옴 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/storage/OperationalBackupTest.kt)
- [x] T100 [P] [US5] 반영 모드 세션 테스트: REFLECT는 테스트 저장 공간에 들어가지 않고 전송을 막지 않음, 백업이 seed보다 먼저, 백업 실패면 시작 안 함, SCENARIO는 옮긴 initialData 복원·시작 조건 비교·판정, CURRENT_ACCOUNT는 seed·시작 조건 비교를 건너뛰고 comparison=DISABLED(CURRENT_ACCOUNT), server flavor는 전송 확인 없으면 거절, 백업 뒤 단계 실패는 FAILED이고 자동으로 되돌리지 않음, 같은 시나리오를 SCENARIO로 두 번 반영해도 기록·측정이 새 ID로 따로 쌓이고 기존 러닝 기록은 지워지지 않음 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ReflectModeSessionTest.kt)
- [x] T101 [P] [US5] 첫 측정 시나리오 테스트: first-assessment.json이 파서를 통과하고, 측정 전 상태에서 harness로 실행하면 003 규칙의 유효 측정과 기대 결과를 만족한다. 기본 6종 집계에는 들어가지 않는다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/BuiltInScenarioTest.kt)

### Implementation for User Story 5

- [x] T102 [US5] `ScenarioClockShift`: 시나리오 사본의 clock과 initialData 시각을 Δ만큼 옮기고 날짜 파생 값을 다시 계산한다. 원본은 바꾸지 않는다 (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/scenario/ScenarioClockShift.kt)
- [x] T103 [US5] `OperationalBackup`: 계정 DB를 닫고 파일과 backup.json(계정·시각·실행·앱 버전·Room 스키마 버전)을 `files/simulator/backups/<userId>/`에 복사, 되돌리기는 임시 사본으로 바꾼 뒤 다시 연다. 추가 백업 대상 파일을 받을 수 있게 둔다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/OperationalBackup.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/di/SimulatorModule.kt)
- [x] T104 [US5] 반영 모드 실행 준비: storageMode·startState 잠금, data-model 8절 순서(본 앱 러닝·실행 확인 → server 전송 확인 → 백업 덮어쓰기 확인 → 백업 → SCENARIO면 옮긴 initialData 복원 → 가상 입력 → 앱 run 시작), REFLECT는 `SimulatorStorage.enter`를 건너뛴다. SCENARIO면 initialData의 기록·측정·사다리·예약 ID를 실행마다 새 ID로 바꾸고 참조 ID를 같은 대응표로 맞춰 복원한다(research §14) (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/InitialDataSeeder.kt)
- [x] T105 [US5] "지금 계정 상태" 시작 요청: 시나리오 kind에 맞는 앱의 기존 시작 준비 경로로 요청을 만든다. ASSESSMENT는 003 측정 계획, MAINTENANCE·CHALLENGE·INTERVAL은 004/005 오늘 계획과 체크인(시나리오 initialData.checkIn, 없으면 통증 없음·피로 3) (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorStart.kt)
- [x] T106 [P] [US5] 첫 측정 시나리오 리소스 `first-assessment.json`: kind=ASSESSMENT, profile만 있고 stage=null, 편한 페이스로 003 최소 측정 시간을 넘긴 뒤 종료. 기대 결과는 003 규칙과 기존 fixture로 리뷰해 정한다 (android/core/simulator/src/main/resources/scenarios/first-assessment.json)
- [x] T107 [US5] `docs/design/screens.md`의 015 시뮬레이터 화면 항목에 저장 공간·시작 상태 선택, 확인 다이얼로그, 되돌리기 요소를 적는다 (docs/design/screens.md)
- [x] T108 [US5] 시뮬레이터 화면 반영 모드 UI: 저장 공간(테스트/본 앱에 반영)·시작 상태 선택, server flavor 전송 확인·백업 덮어쓰기·되돌리기 확인(`LearnRunDialog`, 백업 시각과 server면 서버 기록이 남는다는 안내), 실행 중 저장 공간 표시, 되돌리기 버튼과 결과, 실행 전에 비교하지 않을 이유(러너 값 변경·준비 코스 사용·지금 계정 상태)를 모두 표시. `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt)
- [x] T109 [P] [US5] 대시보드 상태 카드에 storageMode(REFLECT는 경고 색)·startState·origin 표시 (android/app/src/debug/assets/simulator/status.js)
- [x] T110 [US5] S15P31E104-342 머지 뒤: fake flavor 가짜 서버 상태 파일을 `OperationalBackup`의 추가 백업 대상으로 등록하고 함께 되돌린다. 머지 전에는 반영 모드 화면에 "사용 중 앱을 재시작하지 않는다" 안내를 둔다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/OperationalBackup.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/di/SimulatorModule.kt)
- [x] T113 [P] [US5] 반영 모드 복구 테스트: REFLECT 실행 중 강제 종료를 흉내 낸 뒤 recover하면 테스트 저장 공간에 들어가지 않고 운영 DB에서 RECOVERY_WAIT, marker의 옮긴 clock으로 재개하며 백업이 남아 있다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ReflectModeSessionTest.kt)
- [x] T114 [US5] 복구 marker에 storageMode·startState·옮긴 clock을 저장하고, REFLECT 복구는 `storage.enter` 없이 운영 DB에서 진행한다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorRecovery.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt)
- [x] T121 [P] [US5] 기록 도전·목표 페이스 맞춤 테스트: 도전 시작 조건, 도전 불가 거절, 대상 밖(TEST·SCENARIO·측정·인터벌) 제외, 맞춘 페이스 로그 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ReflectModeSessionTest.kt) (T100 변경) (S15P31E104-401)
- [x] T122 [US5] `RunOptions`에 달리기 종류 선택(기록 유지·기록 도전)과 목표 페이스 맞춤을 더하고, CURRENT_ACCOUNT 시작에서 record kind를 고른 종류로 바꿔 004 시작 준비 경로로 요청을 만든다. 목표 페이스 맞춤이면 가상 입력을 설치하기 전에 오늘 계획에서 고른 종류의 목표 페이스 범위를 읽어 러너 평소 페이스를 가운데 값으로 바꾸고 실행 로그에 남긴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorStart.kt) (T104·T105 변경) (S15P31E104-401)
- [x] T123 [US5] 시뮬레이터 화면: 반영 모드·지금 계정 상태이고 시나리오가 기록 유지일 때 달리기 종류(기록 유지·기록 도전) 선택과 "목표 페이스에 맞춤" 토글을 보이고, 실행 중에는 고른 종류와 맞춘 페이스를 표시한다. `docs/design/screens.md`의 015 시뮬레이터 항목도 고친다. `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt, docs/design/screens.md) (T107·T108 변경) (S15P31E104-401)
- [x] T125 [P] [US5] 시뮬레이터 DEM 대체 테스트: 가상 입력이 설치된 동안 DEM 조회는 Unavailable이고 실제 저장소를 부르지 않으며, 설치 전·해제 뒤에는 실제 저장소 결과를 그대로 돌려준다. 세션은 종료 기록에 GAP가 저장될 때까지(상한 안에서) 가상 입력을 걷지 않는다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/SimulatorElevationTest.kt, android/app/src/testDebug/kotlin/com/learnrun/app/simulator/ReflectModeSessionTest.kt) (S15P31E104-401)
- [x] T126 [US5] debug `@ElevationLookupOverride` 바인딩으로 가상 입력이 설치된 동안 DEM 조회를 Unavailable로 대신하고, `SimulatorSession`은 Finished 뒤 009 결과 확정(`PendingReportFinalizer`)을 직접 시작하고 종료 기록에 GAP 보충이 생길 때까지 기다린 다음 판정하고 가상 입력을 걷는다. 결과 확정은 결과 화면·앱 시작 때만 돌아 시뮬레이터 실행 중에는 저절로 시작되지 않는다(FR-038) (android/app/src/debug/kotlin/com/learnrun/app/simulator/di/SimulatorElevationModule.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/SimulatorSession.kt) (S15P31E104-401)
- [x] T124 [US5] 실기기 serverDebug에서 스테이지가 있는 테스트 계정으로 normal-run을 "본 앱에 반영 + 지금 계정 상태 + 기록 도전 + 목표 페이스에 맞춤"으로 실행해 본 앱 기록 도전 통과와 스테이지 상승을 확인하고, quickstart 8절에 이 절차와 결과(SC-015), 2026-11-02 serverDebug 반영 확인 결과(8절 7번)를 적는다 (specs/015-run-simulator/quickstart.md) (T112 변경) (S15P31E104-401)

- [x] T127 [US5] 결과별 시나리오 묶음 10종과 "지금 계정 상태"의 목표 대비 길이·페이스 맞춤(FR-039) (T105·T122 변경) (android/core/simulator/, android/app/src/debug/kotlin/com/learnrun/app/simulator/, specs/015-run-simulator/) (S15P31E104-500)
- [x] T128 [P] [US5] 결과별 시나리오 테스트: 10종이 파서를 통과하고 harness의 시나리오 초기 상태로 돌리면 각자 기대한 판정·고칠 점·추천(더 높은 단계 안내 포함)이 나온다. 지금 계정 상태에서 목표 30분·목표 페이스 범위가 달라도 종료 시각과 페이스가 비율대로 바뀌고 로그에 남는다 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/, android/core/simulator/src/test/) (S15P31E104-500)
- [x] T129 [US5] 시나리오 리소스 10종(10분 목표, 통과 계열 12분)과 시나리오 `outcome` 비율 필드(목표 대비 길이, 목표 페이스 범위 대비 페이스·흔들림), 파서·내보내기 반영. T128 통과 (android/core/simulator/src/main/) (S15P31E104-500)
- [x] T130 [US5] 지금 계정 상태 시작에서 비율을 이번 러닝 목표·목표 페이스 범위에 적용해 종료 시각·FINISH 이벤트·러너 페이스를 다시 정하고 화면·실행 로그에 남긴다. 시뮬레이터 목록에 10종을 보인다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/) (S15P31E104-500)

2026-11-11 동의 직후 반영 실행의 AI 리포트(C3):

- [x] T131 [US5] 반영 모드 가상 시작 시각을 계정의 가장 늦은 유효 동의 + 1초보다 앞에 두지 않아, 동의 직후 실행해도 AI 리포트가 `CONSENT_AGREED_AFTER_START`로 빠지지 않게 한다 (T102 변경) (android/core/simulator/, android/app/src/debug/.../simulator/) (S15P31E104-530)

**Checkpoint**: 테스트 저장 공간 기본값은 그대로이고, 반영 모드는 백업·되돌리기와 함께 본 앱 화면에서 확인된다.

---

## Phase 9: Polish (US4·US5) (S15P31E104-350)

**Purpose**: 새 기능의 릴리스 제외와 실기기 확인. Phase 6의 미완료 T074~T077과는 따로 한다.

- [x] T111 T073 누출 검사 task가 새 클래스(judge·OperationalBackup·ScenarioClockShift)와 first-assessment.json·새 assets를 release에서 잡는지 확인하고, 빠지면 검사 대상에 넣는다 (android/app/build.gradle.kts)
- [x] T112 quickstart 7·8절을 실기기·에뮬레이터에서 실행하고 SC-010~014 결과(PASS/FAIL/미검증)와 반영 모드 실행의 저장 공간·시작 상태·Δ를 결과 기록 절에 남긴다 (specs/015-run-simulator/quickstart.md)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 바로 시작한다.
- **Foundational (Phase 2)**: Setup 뒤. 모든 User Story를 막는다. seam(T005~T015)과 코어(T016~T031)는 서로 독립이라 병렬로 할 수 있다.
- **US1 (Phase 3)**: Foundational 뒤. MVP다.
- **US2 (Phase 4)**: Foundational 뒤. 웹 명령은 US1의 서버(T047)·관찰 스트림(T048)·세션(T041) 위에 얹는다.
- **US3 (Phase 5)**: Foundational 뒤. 코스 명령은 US2의 명령 처리기(T061)를 쓴다. 코스 검증·리소스(T066, T068, T069)는 먼저 해도 된다.
- **Polish (Phase 6)**: 원하는 Story가 끝난 뒤.
- **US4 (Phase 7)**: US1~US3과 S15P31E104-340 머지 뒤. 판정은 US1 세션·관찰 스트림, 웹 실행은 US2 명령 처리 위에 얹는다.
- **US5 (Phase 8)**: US4 뒤. 반영 실행의 판정에 T089 `ExecutionJudge`를 쓴다. T113·T114는 T104 뒤(뒤늦게 더한 ID라 번호가 Phase 9 뒤에 있다). T110은 S15P31E104-342 머지 뒤.
- **Polish (Phase 9)**: US4·US5가 끝난 뒤.

### User Story Dependencies

- **US1 (P1)**: 다른 Story에 의존하지 않는다.
- **US2 (P2)**: US1의 서버·세션을 재사용한다. JVM 테스트(T053~T058)는 US1 구현 없이도 Foundational만으로 진행할 수 있다.
- **US3 (P3)**: 코스 검증·저장은 독립이고, 웹 업로드 경로만 US2 명령 처리기를 쓴다.
- **US4 (P2)**: 판정(T081·T082·T086~T089·T091·T095)과 연결 명령(T085·T092 토큰 파일·T094·T097), 웹 실행(T083·T093·T096)은 서로 독립이라 나눠 진행할 수 있다.
- **US5 (P3)**: 시각 이동(T098·T102)과 백업(T099·T103)은 독립이다. 세션(T100·T104·T105)이 둘을 묶는다. 웹은 상태 표시(T109)만 한다.

### Within Each User Story

- 테스트 task를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- core:simulator 모델 → 앱 연결(세션·입력 다리) → 서버 → 웹 순서로 간다.
- 체크박스 하나를 끝내면 바로 커밋하고 `[x]`로 바꾼다.

### Parallel Opportunities

- T004는 Setup의 다른 task와 병렬
- Foundational의 seam 테스트(T006, T011, T014)와 코어 테스트(T016, T019, T021, T022, T024, T026, T028, T030)는 서로 병렬
- US1의 시나리오 리소스 T033~T036, 서버 테스트 T039·T040, 웹 화면 T050~T052는 병렬
- US2의 T053·T054·T056·T057·T058은 병렬
- US3의 T066·T067·T068·T071은 병렬
- US4의 테스트 T081~T085, 웹 T094~T096, 스크립트 T097은 병렬
- US5의 테스트 T098~T101·T113, 리소스 T106, 웹 T109는 병렬

---

## Parallel Example: User Story 1

```text
# 시나리오 리소스를 함께 작성
Task: "normal-run.json (android/core/simulator/src/main/resources/scenarios/normal-run.json)"
Task: "pace-excursion.json (android/core/simulator/src/main/resources/scenarios/pace-excursion.json)"
Task: "interval-run.json (android/core/simulator/src/main/resources/scenarios/interval-run.json)"
Task: "late-fatigue.json (android/core/simulator/src/main/resources/scenarios/late-fatigue.json)"

# 서버가 생긴 뒤 웹 화면을 함께 작성
Task: "대시보드 지도 (android/app/src/debug/assets/simulator/map.js)"
Task: "대시보드 차트 (android/app/src/debug/assets/simulator/charts.js)"
Task: "대시보드 상태·로그 (android/app/src/debug/assets/simulator/status.js)"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1 Setup
2. Phase 2 Foundational (모든 Story를 막는다)
3. Phase 3 US1
4. **멈추고 검증**: JVM 재현성 테스트와 앱 재생·웹 관찰을 확인한다.

### Incremental Delivery

1. Setup + Foundational → seam과 코어 준비
2. US1 → 재생·관찰·자동 테스트 (MVP)
3. US2 → 러너 조작·장애·복구
4. US3 → 기본 코스·GPX·구간 설정
5. US4 → 결과 판정·연결 명령·웹 실행 (현장 테스트 비용을 먼저 줄인다)
6. US5 → 본 앱 반영 모드·백업/되돌리기·첫 측정 시나리오

---

## Notes

- 015는 기존 기능의 입력만 흉내 낸다. 기대 결과에 맞추려고 006·007·008·009·013의 계산·판정·임계값을 고치지 않는다.
- 웹에서 스테이지·인터벌 선택, 샘플 주입, 화면 이동, 강제 종료를 보내는 기능은 만들지 않는다(spec Clarifications). 웹의 시뮬레이터 실행 시작·중단은 US4(T093)에서 하며 반영 모드·되돌리기는 웹에 없다.
- 앱 재생은 공급 입력만 동일성을 보장하고, 기록·판정·코칭까지의 100% 동일성은 JVM 자동 테스트에서 확인한다. US4의 앱 판정은 그 실행의 결과를 보여 줄 뿐 동일성 범위를 넓히지 않는다.
- 반영 모드는 운영 계정 데이터를 바꾼다. 테스트는 테스트 계정·테스트 기기에서만 하고, 되돌리기는 기기 안 데이터만 대상으로 한다.
