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

## Phase 3: User Story 1 - 시나리오로 가상 달리기를 재생하고 웹에서 본다 (Priority: P1) 🎯 MVP (S15P31E104-237)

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
- [x] T046 [US1] 시뮬레이터 조작 화면과 debug 진입점: 시나리오 선택, 시작 전 가상 러너 체력 preset 선택과 기본값(평소 페이스·최대 심박·케이던스) 편집(FR-014), 실행 시작·중단, 1x·10x·60x, 일시정지·재개, 재생 상태와 달리기 상태 분리 표시, 웹 서버 켜기·끄기와 접속 토큰 표시. `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다 (android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorScreen.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/SimulatorActivity.kt, android/app/src/debug/AndroidManifest.xml)
- [x] T047 [US1] 로컬 서버: `127.0.0.1:18765` NanoHTTPD+WebSocket, 정적 assets 제공(경로 traversal 거절), `POST /session`(토큰 확인 후 세션 키), WS 첫 auth, 포트 충돌 오류 표시 (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/SimulatorServer.kt)
- [x] T048 [US1] 관찰 스트림: snapshot·input.batch·engine.changed·run.event·coaching.decision·source.changed·execution.finished 발행, sequence·virtualAtMs·order 부여, 재접속 replay, `GET /executions/{id}/snapshot`·`/events` (android/app/src/debug/kotlin/com/learnrun/app/simulator/server/ObservationStream.kt)
- [x] T049 [US1] 대시보드 shell: 토큰 입력과 세션 열기, WS 연결·재접속, snapshot 기준 상태와 누적 로그 복원, 미사용·SAMPLE 표시 (android/app/src/debug/assets/simulator/index.html, android/app/src/debug/assets/simulator/app.js)
- [x] T050 [P] [US1] 대시보드 지도: 코스·실제 위치·오차 위치·앱 기록 경로를 구분하고 GPS 공백은 잇지 않는다. OSM 타일 실패에도 경로는 보인다 (android/app/src/debug/assets/simulator/map.js)
- [x] T051 [P] [US1] 대시보드 차트: 가상 시간축의 페이스·심박, 공급 값과 앱 계산 값 범례 분리, null은 0이 아닌 공백 (android/app/src/debug/assets/simulator/charts.js)
- [x] T052 [P] [US1] 대시보드 상태·로그 패널: 시나리오·seed·재생 상태·배속·가상 경과 시간, 달리기·구간·인터벌·피로·워치 상태, 가상 시각순 누적 이벤트 로그 (android/app/src/debug/assets/simulator/status.js)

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

**Checkpoint**: US1·US2가 각각 독립적으로 동작한다.

---

## Phase 5: User Story 3 - 기본 코스와 GPX로 코스를 준비한다 (Priority: P3) (S15P31E104-239)

**Goal**: 다음 실행에 쓸 코스를 기본 코스 3종이나 GPX로 준비하고, 구간별 고도·바람·GPS 오차·끊김을 넣어 저장·불러오기 한다.

**Independent Test**: 실시간 조절 없이 기본 코스 선택과 GPX 불러오기로 각각 코스를 준비해 구간 설정을 넣어 저장한다. 다시 불러온 코스가 같고 재생 중 지정 구간에서 지정 입력이 공급되면 통과.

### Tests for User Story 3

- [ ] T066 [P] [US3] 코스 검증 테스트: 점 2개 이상, 좌표 범위, 거리 재계산, 겹치는 구간·고도 경계 불일치 거절, 반복 코스 폐경로 조건, 오류는 항목별로 모두 보고 (android/core/simulator/src/test/kotlin/com/learnrun/core/simulator/course/CourseValidatorTest.kt) (S15P31E104-262)
- [ ] T067 [P] [US3] 코스 저장 테스트: 기본 코스·GPX 변환 코스를 구간 설정과 함께 저장·재로드했을 때 경로·구간·반복 100% 일치, 검증 실패·1MiB 초과 시 저장된 코스 유지, 실행 중 저장한 코스가 현재 실행에 반영되지 않음 (android/app/src/testDebug/kotlin/com/learnrun/app/simulator/storage/CourseStoreTest.kt) (S15P31E104-262)

### Implementation for User Story 3

- [ ] T068 [P] [US3] 기본 코스 400m 트랙·5km 평지·언덕 코스 리소스 (android/core/simulator/src/main/resources/courses/track-400m.json, android/core/simulator/src/main/resources/courses/flat-5k.json, android/core/simulator/src/main/resources/courses/hill.json) (S15P31E104-262)
- [ ] T069 [US3] 코스 검증기 `CourseValidator`와 구간 설정 정규화(고도 누락 0m 경고 포함) (android/core/simulator/src/main/kotlin/com/learnrun/core/simulator/course/CourseValidator.kt) (S15P31E104-262)
- [ ] T070 [US3] 코스 저장소와 course.save 명령(WS 1MiB 이하, 원자 검증·교체) (android/app/src/debug/kotlin/com/learnrun/app/simulator/storage/CourseStore.kt, android/app/src/debug/kotlin/com/learnrun/app/simulator/server/CommandProcessor.kt) (S15P31E104-262)
- [ ] T071 [P] [US3] 대시보드 GPX 가져오기: DOMParser로 trkseg·rte 후보 추출과 하나 선택, 시간 필드 무시, 외부 선언·잘못된 좌표·점 부족 거절, 고도 누락 경고, 코스 JSON으로 변환 (android/app/src/debug/assets/simulator/gpx.js) (S15P31E104-262)
- [ ] T072 [US3] 대시보드 코스 패널: 기본 코스 선택, 경로·총거리·고도·반복 미리보기, 구간별 고도·풍향·풍속·GPS 오차·끊김 편집과 저장, 거절 이유 표시 (android/app/src/debug/assets/simulator/course.js) (S15P31E104-262)

**Checkpoint**: 세 Story가 모두 독립적으로 동작한다.

---

## Phase 6: Polish & Cross-Cutting Concerns (S15P31E104-240)

**Purpose**: 릴리스 제외 확인, 실기기 성능 측정, 문서 정리

- [ ] T073 릴리스 누출 검사 task: `serverReleaseRuntimeClasspath`에 core:simulator·fixtures·NanoHTTPD가 없고, release APK의 DEX·assets·manifest에 시뮬레이터 패키지·Activity·scenarios·simulator assets가 없는지 확인하는 Gradle task를 추가하고 MR 전에 실행한다. 레포에 CI 설정이 아직 없으므로 CI 연결은 범위 밖이다 (android/app/build.gradle.kts) (S15P31E104-263)
- [ ] T074 실기기 성능 측정: 30분 시나리오 60x가 결과 확인까지 1분 이내(SC-001), 배속별 웹 갱신 1초 이내·누적 이벤트 누락 0건(SC-003), 명령 종류별 20회 반영 1초 이내(SC-004)를 측정해 기록 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)
- [ ] T075 접근 차단 실기기 확인: 서버를 켜지 않은 상태, 끈 뒤 기존 연결, 잘못된 토큰, 외부 Origin의 조회·조작 성공 0건, 테스트 기록의 운영 목록·outbox·서버 전송 0건 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)
- [ ] T076 앱 재생 재현성 instrumentation test: 같은 시나리오를 1x·10x·60x로 각각 재생해 실행 로그의 공급 입력 digest가 모두 같은지 확인(FR-008·SC-002 앱 부분) (android/app/src/androidTestDebug/kotlin/com/learnrun/app/simulator/AppReplayInputDigestTest.kt) (S15P31E104-263)
- [ ] T077 quickstart.md 전 절차를 실행하고 SC-001~009 결과(PASS/FAIL/미검증, SAMPLE 구분)를 결과 기록 절에 남긴다 (specs/015-run-simulator/quickstart.md) (S15P31E104-263)

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: 바로 시작한다.
- **Foundational (Phase 2)**: Setup 뒤. 모든 User Story를 막는다. seam(T005~T015)과 코어(T016~T031)는 서로 독립이라 병렬로 할 수 있다.
- **US1 (Phase 3)**: Foundational 뒤. MVP다.
- **US2 (Phase 4)**: Foundational 뒤. 웹 명령은 US1의 서버(T047)·관찰 스트림(T048)·세션(T041) 위에 얹는다.
- **US3 (Phase 5)**: Foundational 뒤. 코스 명령은 US2의 명령 처리기(T061)를 쓴다. 코스 검증·리소스(T066, T068, T069)는 먼저 해도 된다.
- **Polish (Phase 6)**: 원하는 Story가 끝난 뒤.

### User Story Dependencies

- **US1 (P1)**: 다른 Story에 의존하지 않는다.
- **US2 (P2)**: US1의 서버·세션을 재사용한다. JVM 테스트(T053~T058)는 US1 구현 없이도 Foundational만으로 진행할 수 있다.
- **US3 (P3)**: 코스 검증·저장은 독립이고, 웹 업로드 경로만 US2 명령 처리기를 쓴다.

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

---

## Notes

- 015는 기존 기능의 입력만 흉내 낸다. 기대 결과에 맞추려고 006·007·008·009·013의 계산·판정·임계값을 고치지 않는다.
- 웹에서 달리기 시작·종료, 스테이지·인터벌 선택, 샘플 주입, 화면 이동, 강제 종료를 보내는 기능은 만들지 않는다(spec Clarifications).
- 앱 재생은 공급 입력만 동일성을 보장하고, 기록·판정·코칭까지의 100% 동일성은 JVM 자동 테스트에서 확인한다.
