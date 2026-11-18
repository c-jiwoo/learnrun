Epic: S15P31E104-166

# Tasks: 갤럭시 워치·Health Connect 연동

**Input**: `specs/013-galaxy-watch/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Tests**: 각 User Story의 Independent Test와 SC-001~SC-010을 자동 테스트와 실기기 검증으로 확인한다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 수정하며 선행 task 완료 뒤 병렬 진행 가능
- **[Story]**: spec.md의 User Story 번호

## Phase 1: Setup (S15P31E104-167)

**Purpose**: phone·wear에서 공식 Data Layer, Health Services, Health Connect와 테스트 도구를 사용할 기반을 만든다.

- [x] T001 Wear Data Layer·Health Services·Health Connect 공식 SDK를 version catalog와 phone adapter가 위치한 core:data 및 wear 모듈에 추가하고 현재 compileSdk 37과 호환되는 버전을 lock한다 (android/gradle/libs.versions.toml, android/core/data/build.gradle.kts, android/wear/build.gradle.kts, android/core/data/gradle.lockfile, android/wear/gradle.lockfile)
- [x] T002 [P] phone·wear manifest에 운동·심박·위치·Health Connect 권한과 서비스 선언을 추가하고 fakeDebug 테스트에서 실제 권한 없이 adapter를 교체할 수 있게 빌드 구성을 정리한다 (android/app/src/main/AndroidManifest.xml, android/wear/src/main/AndroidManifest.xml, android/app/build.gradle.kts, android/wear/build.gradle.kts, android/wear/src/main/kotlin/com/learnrun/wear/sensor/WearExerciseService.kt)

---

## Phase 2: Foundational - 워치 공용 계약 (S15P31E104-168)

**Purpose**: 005를 먼저 구현할 수 있는 상태·준비 전달 계약과 이후 Story가 공유할 versioned 프로토콜 기반을 제공한다.

**Independent Test**: 실제 워치 없이 상태 네 종류를 전환하고, 정상 `RunStartRequest`·`RunStartSnapshot` 전달의 동일 runId와 성공·실패를 Fake로 검증하면 통과한다.

- [x] T003 [P] `WatchStatus` 네 값과 `WatchStatusProvider.observe(): Flow<WatchStatus>`를 정의하고 프로필 연결 이력과 런타임 상태의 차이를 KDoc에 남긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchStatus.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchStatusProvider.kt)
- [x] T004 [P] `WatchPrepSender.send(request: RunStartRequest, snapshot: RunStartSnapshot): DomainResult<Unit>`를 정의하고 동일 runId, ID·snapshot 누락/불일치/시작일 불일치 차단, 013 자체 보완 금지, 성공 의미를 KDoc에 남긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchPrepSender.kt)
- [x] T005 [P] protocol version, capabilities, run command·ACK, 탈퇴 command·ACK, live packet, transfer envelope와 삭제 tombstone의 Android 비의존 공통 모델·validation을 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchCapabilities.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchProtocol.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchTransfer.kt)
- [x] T006 T003~T005 계약의 Fake 테스트를 먼저 작성해 초기 상태, 상태 전이, 전달 인자·순서, 동일 runId, 성공·실패, protocol validation을 검증한다 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/watch/FakeWatchContractsTest.kt)
- [x] T007 T006을 통과하도록 상태·준비 전달·Data Layer Fake와 공통 워치 시나리오를 구현한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/watch/FakeWatchStatusProvider.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/watch/FakeWatchPrepSender.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/watch/FakeWatchDataLayer.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/watch/WatchScenarios.kt)

**Checkpoint**: 005가 실제 워치 없이 방식 잠금과 WATCH 준비 전달을 구현할 수 있다.

---

## Phase 3: User Story 1 - 워치를 연결하고 연결 상태를 본다 (Priority: P1) 🎯 MVP (S15P31E104-169)

**Goal**: 지원 워치 앱 설치·권한·연결 상태를 설정과 005 시작 화면에서 확인하고 연결을 해제한다.

**Independent Test**: 미페어링부터 설치·권한 허용·연결·해제까지 상태가 순서대로 바뀌고, 프로필 연결 이력과 현재 상태가 구분되면 통과한다.

### Tests for User Story 1

- [x] T008 [P] [US1] 지원 모델, 앱 설치, 권한, 연결 단절을 조합한 `WatchStatus` 결정과 마지막 연결 워치 선택 테스트를 작성한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/watch/WatchConnectionTest.kt)
- [x] T009 [P] [US1] 설정 화면의 미페어링·권한 없음·연결됨·끊김 표시와 설치·권한·설정 이동 action Compose 테스트를 작성한다 (android/feature/foundation/src/test/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsScreenTest.kt)

### Implementation for User Story 1

- [x] T010 [US1] Data Layer node와 워치 capability를 관찰해 현재 상태를 만드는 phone 연결 adapter와 T008의 상태 결정 규칙을 구현한다. phone이 앱 설치·측정 권한·모델을 알 수 있도록 워치 앱의 capability 선언과 상태 발행을 함께 추가한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchConnection.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/PhoneWatchConnection.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchDataLayerClient.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchLinkStore.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/PhoneWatchConnectionTest.kt, android/wear/src/main/res/values/wear.xml, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearStatusPublisher.kt, android/wear/src/main/kotlin/com/learnrun/wear/WearMainActivity.kt)
- [x] T011 [US1] 워치 운동 권한과 phone Health Connect 권한을 별도로 읽고 연결·해제 시 `UserProfile.watchConnected`를 갱신하는 use case를 구현한다. 001 PATCH에 이 필드가 없으므로 openapi `ProfileFields`, android `ProfilePatch`·전송 DTO, 서버 PATCH 처리를 함께 확장한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchPermissionCoordinator.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/health/HealthConnectPermissionStore.kt, specs/001-foundation/contracts/openapi.yaml, android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/ProfileRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/AccountDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImpl.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/network/FakeFoundationApi.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/InMemoryProfileRepository.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchPermissionCoordinatorTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/health/HealthConnectPermissionStoreTest.kt, specs/001-foundation/data-model.md, server/src/main/java/com/learnrun/profile/ProfileService.java, server/src/test/java/com/learnrun/auth/AuthContractTest.java)
- [x] T050 [US1] Health Connect 권한 요청 전에 열리는 사용 목적 안내 화면을 추가하고 Android 13 이하 `ACTION_SHOW_PERMISSIONS_RATIONALE` activity와 Android 14 이상 `VIEW_PERMISSION_USAGE` activity-alias를 manifest에 선언한 뒤, 두 intent가 같은 화면을 여는지 테스트한다 (android/app/src/main/kotlin/com/learnrun/app/health/HealthPermissionRationaleActivity.kt, android/app/src/main/AndroidManifest.xml, android/app/src/androidTest/kotlin/com/learnrun/app/health/HealthPermissionRationaleTest.kt)
- [x] T012 [US1] 설정 화면과 DI를 연결하고 005가 같은 `WatchStatusProvider`를 구독하도록 app wiring 테스트를 추가한다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsScreen.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchModule.kt, android/app/src/androidTest/kotlin/com/learnrun/app/watch/WatchStatusWiringTest.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsViewModel.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchSettingsDestination.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchRemoteLauncher.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunTopBar.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunTag.kt)

**Checkpoint**: 워치 연결과 현재 상태 표시를 독립적으로 사용할 수 있다.

---

## Phase 4: User Story 2 - 달리는 동안 심박과 케이던스가 실시간으로 들어온다 (Priority: P1) (S15P31E104-170)

**Goal**: PHONE_WATCH 러닝의 시작·일시정지·재개·종료를 watch에 전달하고 심박·케이던스를 006에 실시간 공급한다.

**Independent Test**: 10분 표본에서 샘플 95%가 5초 안에 도착하고 phone 시간축과 2초 안에서 맞으며 케이던스 출처가 WATCH면 통과한다.

### Tests for User Story 2

- [x] T013 [P] [US2] command 중복 방지, 시작 ACK 10초 timeout, 단조 시각 offset, live packet 순서·중복·신뢰 표시와 심박 간격·최대 심박·zone 경계 테스트를 작성한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/watch/WatchLiveProtocolTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/watch/HeartRatePolicyTest.kt)
- [x] T014 [P] [US2] 기존 006 `WatchLiveData`에 보정된 샘플만 방출하고 fallback 뒤 늦은 샘플을 버리는 테스트를 작성한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchLiveDataSourceTest.kt)

### Implementation for User Story 2

- [x] T053 [US2] PHONE_WATCH 시작 명령의 선택적 최대 심박수 전송과 워치 심박 링 게이지를 연결하고 생년 미입력 기본값·구버전 호환·결측·신뢰 불가·만료·재시작·100% 상한 테스트를 추가한다. 프로토콜 minor는 1.1이며 395 디자인 및 358 상태 전환 수정과 통합 시 링·실패 안내를 각각 유지한다 (T017 변경) (S15P31E104-396)

- [x] T015 [P] [US2] watch에서 Health Services 운동 세션으로 심박·케이던스를 수집하고 비정상 심박을 `trusted=false`로 보존한다 (android/wear/src/main/kotlin/com/learnrun/wear/sensor/WearExerciseSensor.kt)
- [x] T016 [P] [US2] phone 명령과 시각 동기화 요청을 처리하고 commandSeq별 ACK를 보내는 watch message router를 구현한다 (android/wear/src/main/kotlin/com/learnrun/wear/connection/WearMessageRouter.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearClockSync.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchLiveProtocol.kt, android/wear/src/main/kotlin/com/learnrun/wear/sensor/WearExerciseSensor.kt)
- [x] T017 [US2] 실시간 packet을 Data Layer로 보내고 phone 단조 시각으로 보정해 기존 `WatchLiveData`를 구현하며, 비정상·드문 심박 표시와 프로필 나이 기반 최대 심박·zone 계산 정책을 적용한다 (android/wear/src/main/kotlin/com/learnrun/wear/connection/WearLiveSender.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchLiveDataSource.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/HeartRatePolicy.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchLiveProtocol.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchMessageCodec.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchMessageCodecTest.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearMessageListenerService.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/GmsWatchMessageChannel.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchDataLayerClient.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/GmsWearPhoneOutbox.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearWatchRuntime.kt, android/wear/src/main/kotlin/com/learnrun/wear/sensor/WearExerciseService.kt, android/wear/src/main/AndroidManifest.xml, android/wear/src/test/kotlin/com/learnrun/wear/connection/WearMessageRouterTest.kt, android/wear/build.gradle.kts)
- [x] T018 [US2] 006 세션 수명주기와 watch command를 연결하고, PHONE_WATCH 기록을 만들기 전에 워치 시작을 확인해 10초 안에 ACK가 없으면 PHONE으로 바꿔 시작하고 한 번 안내한다. 001 start 영역은 저장 뒤 바꿀 수 없으므로 006 `RunSessionControllerImpl.start`에 013 `WatchMeasurementStarter` 선택 주입과 스냅샷 `watchStartFailed` 안내를 추가한다. 일시정지·재개는 MANUAL만 전달한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchMeasurementStarter.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/PhoneWatchSessionBridge.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/PhoneWatchSessionBridgeTest.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/RunSessionState.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunSessionControllerImpl.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/di/TrackingModule.kt, specs/006-run-tracking-coach/contracts/run-session.md, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunViewModel.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt, android/app/src/test/kotlin/com/learnrun/app/watch/PhoneWatchStartFallbackTest.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchModule.kt)
- [x] T019 [US2] PHONE_WATCH 시작부터 001 심박·케이던스 저장까지 fake Data Layer 통합 테스트를 추가한다. CI에서 돌도록 instrumentation 대신 Robolectric으로 실제 006 controller·엔진·Room과 013 bridge를 잇고, T018 시작 확인 테스트와 준비 코드를 공유한다 (android/app/src/test/kotlin/com/learnrun/app/watch/PhoneWatchLiveRunTest.kt, android/app/src/test/kotlin/com/learnrun/app/watch/RunControllerHarness.kt)

**Checkpoint**: PHONE_WATCH 실시간 수집이 006과 독립적으로 연결된다.

### 공통 러닝 화면 확장 (2026-11-06)

- [x] T062 [US2] phone→watch 표시 snapshot 계약·직렬화·검증·구버전 호환 테스트를 추가한다 (T005·T017 변경) (S15P31E104-489)
- [x] T063 [US2] 활성 PHONE_WATCH의 최신 지표 전송·실패·재연결·종료를 처리한다 (T018 변경) (S15P31E104-489)
- [x] T064 [US2] 워치 표시의 run·순서·유효시간을 검증하고 센서 수집·재전송을 유지한다 (T016 변경) (S15P31E104-489)
- [x] T065 [US2] 공통 지표 배치·케이던스·목표 진행 링·휴대폰 조작 안내·Preview·테스트를 추가한다 (T041·T053 변경) (S15P31E104-489)

---

## Phase 5: User Story 3 - 끊긴 구간을 나중에 채운다 (Priority: P2) (S15P31E104-171)

**Goal**: 연결 단절 동안 watch 샘플을 보관·재전송하고 남은 심박 공백만 Health Connect로 채운다.

**Independent Test**: 3분 단절 표본을 재연결하면 중복 없이 watch 값이 채워지고, 남은 심박만 Health Connect 값으로 보충되면 통과한다.

### Tests for User Story 3

- [x] T020 [P] [US3] `(runId, seq)` 재전송 중복 제거, watch 우선 병합, Health Connect 심박 보충, 케이던스 미보충 테스트를 작성한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/watch/WatchSampleMergeTest.kt)
- [x] T021 [P] [US3] 종료 직후·10분 뒤·다음 앱 실행의 심박 공백 보충 coordinator 테스트를 작성한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchBackfillCoordinatorTest.kt)

### Implementation for User Story 3

- [x] T022 [P] [US3] watch 샘플 버퍼와 ACK 이후 삭제·재연결 재전송을 구현한다. phone이 받은 seq를 알리는 누적 packet ACK 메시지를 프로토콜과 직렬화에 더한다 (android/wear/src/main/kotlin/com/learnrun/wear/storage/BufferedWatchSampleStore.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearRetrySender.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchLiveProtocol.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchMessageCodec.kt)
- [x] T023 [P] [US3] 출처 우선순위와 심박 공백 계산을 순수 규칙으로 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchSampleMerge.kt)
- [x] T024 [US3] 종료된 기록에 심박 샘플을 보충할 수 있도록 001 `TrackingSupplement`·보충 그룹 계약과 Room·Fake·동기화 병합 구현을 확장하고 회귀 테스트를 추가한다. 심박 묶음은 늦게 들어오는 Health Connect 값을 위해 기존 표본을 두고 더하기만 하는 변경을 여러 번 받으며, 001 data-model과 서버 보충 검증도 함께 고친다 (specs/001-foundation/data-model.md, server/src/main/java/com/learnrun/run/SupplementGroup.java, server/src/main/java/com/learnrun/run/RunPayloadValidator.java, android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/RunRepository.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/RunRecord.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ConflictMerger.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/InMemoryRunRepository.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/repository/RunTrackingSupplementTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/sync/ConflictMergeAndRestoreTest.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/WatchSampleMerge.kt, server/src/test/java/com/learnrun/run/RunPayloadValidatorTest.java)
- [x] T025 [US3] Health Connect 심박 reader와 종료 기록 심박 보충 adapter를 구현하고, 보충을 저장한 뒤 008 `HeartRateBackfillNotifications.notifyStored`로 알린다 (android/core/data/src/main/kotlin/com/learnrun/core/data/health/HealthConnectHeartRateReader.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchBackfillCoordinator.kt)
- [x] T026 [US3] 종료 뒤 10분과 다음 앱 실행에 보충을 재시도하는 worker를 연결한다 (android/app/src/main/kotlin/com/learnrun/app/watch/WatchSyncWorker.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchModule.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchBackfillStartup.kt, android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt, android/app/src/test/kotlin/com/learnrun/app/watch/WatchBackfillStartupTest.kt)
- [x] T051 [US3] phone이 받은 워치 packet에 누적 ACK를 보내고, 실시간 기록에 들어가지 못한 재전송 샘플은 run별 시각 보정값으로 phone 시각에 맞춰 종료 기록 심박 보충(WATCH_RETRY)으로 넣는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchRetryCollector.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchClockStore.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchRetryCollectorTest.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchModule.kt)

**Checkpoint**: 연결이 끊겨도 가능한 심박 구간을 나중에 복구할 수 있다.

---

## Phase 6: User Story 4 - 워치가 잰 체중이 프로필과 추이에 들어간다 (Priority: P2) (S15P31E104-172)

**Goal**: Health Connect 체중을 중복 없이 가져와 001 현재 체중과 011 추이에 전달한다.

**Independent Test**: 어제·오늘 체중과 같은 날 직접 입력을 넣으면 원본 두 건이 추이에 남고 현재 체중은 직접 입력을 우선하면 통과한다.

### Tests for User Story 4

- [x] T027 [P] [US4] 원본 중복, 30~200kg 범위, 최신값, 같은 날 직접 입력 우선순위와 앱 실행 후 10초 이내 반영 테스트를 작성한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/health/HealthConnectWeightReaderTest.kt)

### Implementation for User Story 4

- [x] T028 [US4] 마지막 동기화 이후 Health Connect 체중을 읽고 originId로 중복을 제거하는 reader와 동기화 토큰 저장을 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/health/HealthConnectWeightReader.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/health/HealthConnectSyncStore.kt)
- [x] T029 [US4] 유효 체중을 011 `WeightRecordRepository.upsertFromHealthConnect`로 넘기는 coordinator를 구현한다. 같은 날 직접 입력 우선과 001 프로필 현재 체중 반영은 011 `CurrentWeightPolicy`가 하고 013은 프로필을 직접 patch하지 않는다(011 data-model 1절) (android/core/data/src/main/kotlin/com/learnrun/core/data/health/HealthWeightImportCoordinator.kt)
- [x] T030 [US4] 앱 시작 시 체중 동기화를 실행하고 권한 거절 상태를 설정 화면에 연결한다 (android/app/src/main/kotlin/com/learnrun/app/watch/HealthConnectStartupSync.kt, android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsScreen.kt)

**Checkpoint**: 체중 정보가 목표 축과 무관하게 프로필·추이로 들어간다.

---

## Phase 7: User Story 5 - 연결이 끊기거나 권한이 없어도 러닝은 계속된다 (Priority: P3) (S15P31E104-173)

**Goal**: watch 장애·권한 회수·앱 삭제가 phone 러닝을 중단시키지 않고 정확한 상태와 안내를 제공한다.

**Independent Test**: PHONE_WATCH 중 watch를 끄면 phone 기록이 계속되고 안내가 한 번만 나오며, 권한 거절·앱 삭제 상태가 올바르게 표시되면 통과한다.

### Tests for User Story 5

- [x] T031 [P] [US5] 연결 끊김 1회 안내, 심박 끊김 구간, 케이던스 공백, 권한 회수·앱 삭제·재설치 상태 전이 테스트를 작성한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchFailurePolicyTest.kt)

### Implementation for User Story 5

- [x] T032 [P] [US5] node·앱·운동 권한 변경을 관찰해 현재 상태를 즉시 갱신하고 재설치 뒤 권한을 다시 요구한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchAvailabilityObserver.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchPermissionCoordinator.kt)
- [x] T033 [US5] 006 세션을 종료하지 않고 연결 끊김을 한 번 알리며 채우지 못한 심박 구간과 빈 케이던스를 확정한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/PhoneWatchSessionBridge.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchBackfillCoordinator.kt)
- [x] T034 [US5] 설정에 끊긴 워치 "연결 다시 확인" action을 더한다. 설치·권한 action과 005 방식 선택의 권한·끊김 잠금과 "설정으로 가기"는 연결·실시간 Story에서 이미 만들어 있어 그대로 둔다. app androidTest에는 Compose 테스트 의존성이 없어 UI 검증은 feature/foundation의 Robolectric Compose 테스트로 한다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsScreen.kt, android/feature/foundation/src/test/kotlin/com/learnrun/feature/foundation/watch/WatchSettingsScreenTest.kt)

**Checkpoint**: watch 장애가 phone 러닝과 기존 기록을 손상시키지 않는다.

---

## Phase 8: User Story 6 - 워치만 차고 달린다 (Priority: P3) (S15P31E104-174)

**Goal**: phone에서 준비한 WATCH 러닝을 watch에서 기록·복구하고 같은 runId로 phone에 전달한다. 유효한 오늘의 준비가 없으면 시작을 막고 phone 재준비를 안내한다.

**Independent Test**: WATCH 400m×5바퀴를 연결 없이 기록한 뒤 재연결하면 거리 오차 ±3% 안의 한 기록이 같은 runId로 001에 저장되고 watch 원본은 ACK 뒤 삭제되면 통과한다.

### Tests for User Story 6

- [x] T035 [P] [US6] 준비 envelope의 mode·날짜·runId·snapshot 검증과 누락·불일치·시작일 불일치 차단, 013 자체 ID·snapshot 미생성 테스트를 작성한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/watch/WatchPrepValidationTest.kt)
- [x] T036 [P] [US6] 거리·split·자동 일시정지·신호 불량·목표 달성·강제 종료 복구 규칙의 watch 재생 테스트를 작성한다 (android/wear/src/test/kotlin/com/learnrun/wear/run/WearRunEngineTest.kt)
- [x] T037 [P] [US6] 완료 기록 순차 전송, 중복 수신, phone 저장 ACK 전 보존과 ACK 후 삭제 테스트를 작성한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchRecordTransferTest.kt)

### Implementation for User Story 6

- [x] T038 [US6] 준비 envelope 검증·원자 저장은 005 P8의 `WatchPrepReceiver`·`StoredWatchPrepStore`(core/data)를 그대로 쓰고, 유효한 오늘의 준비값과 WATCH GPS를 함께 확인하는 시작 gate를 구현하며, 준비값이 없거나 오래됐으면 휴대폰 재준비 안내와 함께 시작을 막는다 (android/wear/src/main/kotlin/com/learnrun/wear/run/WearRunController.kt)
- [x] T039 [US6] 006 순수 규칙을 재사용하는 watch 기록 엔진과 Health Services 위치·심박·케이던스 입력을 구현한다 (android/wear/src/main/kotlin/com/learnrun/wear/run/WearRunEngine.kt, android/wear/src/main/kotlin/com/learnrun/wear/sensor/WearExerciseSensor.kt)
- [x] T040 [US6] 체크포인트·강제 종료 복구·완료·전송 대기 상태를 영구 저장한다 (android/wear/src/main/kotlin/com/learnrun/wear/storage/StoredWatchRunStore.kt, android/wear/src/main/kotlin/com/learnrun/wear/run/WearRunRecovery.kt)
- [x] T041 [US6] 거리·남은 목표·페이스·심박 화면, 시작·일시정지·종료, 빠름·범위 안 진동을 구현한다 (android/wear/src/main/kotlin/com/learnrun/wear/ui/WearRunScreen.kt, android/wear/src/main/kotlin/com/learnrun/wear/ui/WearHaptics.kt)
- [x] T042 [US6] 완료 기록을 시작 순서대로 보내고 phone ACK 뒤 삭제하는 sender와 phone 수신기를 구현한다 (android/wear/src/main/kotlin/com/learnrun/wear/connection/WearRunTransferSender.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchRecordImporter.kt)
- [x] T043 [US6] phone에서 같은 runId로 001 시작·tracking·완료를 저장하고 004·008·009·012 후처리와 결과 화면 우선순위를 연결한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchRecordImporter.kt, android/app/src/main/kotlin/com/learnrun/app/watch/WatchResultCoordinator.kt)
- [x] T054 [P] [US6] 준비 전달 1.6.0 테스트를 쓴다(FR-022·FR-035·FR-036): `WatchPrepPayload`가 snapshot의 journeyId·journeyKind와 늘리기(`durationMs`+`distanceMeters`)·줄이기(`distanceMeters`+`targetTimeMs`) 목표를 그대로 왕복, journey 필드가 없는 이전 payload는 null로 읽음, 워치 저장 선택이 받은 여정 값을 보존하고 이미 출발한 기록의 시작 조건은 바꾸지 않음 (T035 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchPrepTransferTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/watch/StoredWatchPrepStoreTest.kt) (S15P31E104-484)
- [x] T055 [P] [US6] 워치 기록 엔진 여정별 테스트를 쓴다(FR-023·FR-024): 늘리기·버티기 시간은 006 연속 기준으로 완료, 버티기 거리는 `maxContinuousDistanceMeters`로 완료, 줄이기에는 연속 조건 없음, 늘리기는 남은 시간과 목표 거리까지 남은 거리를 함께 냄, 체크포인트·강제 종료 복구 뒤 연속 거리 유지 (T036 변경) (android/wear/src/test/kotlin/com/learnrun/wear/run/WearRunEngineTest.kt, android/wear/src/test/kotlin/com/learnrun/wear/run/WearJourneyRunEngineTest.kt, android/wear/src/test/kotlin/com/learnrun/wear/storage/StoredWatchRunStoreTest.kt) (S15P31E104-484)
- [x] T056 [P] [US6] 워치 러닝 화면 테스트를 쓴다(FR-024): 늘리기는 남은 시간과 목표 거리까지 남은 거리를 함께, 버티기 거리는 지금 구간 기준 남은 거리 (T041 변경) (android/wear/src/test/kotlin/com/learnrun/wear/ui/WearScreenPresentationTest.kt) (S15P31E104-484)
- [x] T057 [P] [US6] 기록 전송·저장 1.6.0 테스트를 쓴다(FR-026): 넘어온 기록의 시작 조건 journey 필드와 `maxContinuousDistanceMeters`가 휴대폰 001 기록에 그대로 저장되고, 늘리기 "워치만" 기록의 고정 시간 안 거리는 워치가 보내지 않고 휴대폰 009 종료 처리에서 한 번 계산됨(009 FR-042), 계산 전에는 "계산 중" (T037 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/watch/WatchRecordTransferTest.kt) (S15P31E104-484)
- [x] T058 [US6] `WatchPrepPayload`에 journeyId·journeyKind 직렬화·검증을 더한다. 001 T216 뒤에 한다 (T038 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchPrepPayload.kt) (S15P31E104-484)
- [x] T059 [US6] `WearRunEngine`이 006 T193의 여정별 연속·완료 규칙과 남은 값을 쓰고 체크포인트에 지금 연속 거리·최장 연속 거리를 저장·복원하며, `WearRunScreen`이 남은 시간과 남은 거리를 함께 그린다 (T039·T040·T041 변경) (android/wear/src/main/kotlin/com/learnrun/wear/run/WearRunEngine.kt, android/wear/src/main/kotlin/com/learnrun/wear/run/WearRunRecovery.kt, android/wear/src/main/kotlin/com/learnrun/wear/storage/StoredWatchRunStore.kt, android/wear/src/main/kotlin/com/learnrun/wear/ui/WearRunScreen.kt) (S15P31E104-484)
- [x] T060 [US6] 전송 기록(`StoredWatchRun`)과 `WatchRecordImporter`에 `maxContinuousDistanceMeters`를 더해 001 tracking으로 저장한다 (T042·T043 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/StoredWatchRun.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchRecordImporter.kt, android/wear/src/main/kotlin/com/learnrun/wear/connection/WearRunTransferSender.kt) (S15P31E104-484)
- [x] T061 [US6] `WearRunScreen`에 늘리기(남은 시간+목표 거리까지 남은 거리)·버티기 거리(지금 구간 기준 남은 거리)·줄이기 상태의 `@Preview`를 더한다 (FR-024) (T041 변경) (android/wear/src/main/kotlin/com/learnrun/wear/ui/WearScreenPreviews.kt) (S15P31E104-484)

**Checkpoint**: 모든 User Story가 명세 단위로 구현·검증 가능하다.

---

## Phase 9: Polish & Cross-Cutting Concerns (S15P31E104-175)

**Purpose**: protocol 호환성, 개인정보, 장시간 성능, 배터리와 실기기 성공 기준을 확인한다.

- [x] T044 [P] protocol version 불일치, 재전송 멱등성, 유효한 005 handoff와 무효 준비 차단, 001 저장 계약의 phone/wear 통합 테스트를 추가한다 (android/app/src/androidTest/kotlin/com/learnrun/app/watch/WatchProtocolContractTest.kt, android/wear/src/androidTest/kotlin/com/learnrun/wear/WatchProtocolContractTest.kt)
- [x] T045 [P] 6시간 live packet·여러 미전송 기록 재생에서 메모리 증가, 순서, 중복, 저장 지연을 측정한다 (android/app/src/androidTest/kotlin/com/learnrun/app/watch/WatchLongRunTest.kt)
- [x] T046 [P] 001 동의 snapshot 없이 심박·체중이 외부로 전달되지 않는지, 연결 해제는 과거 값을 보존하는지, 오프라인 탈퇴 요청이 ACK까지 유지·재전송되고 반복 수신에도 멱등 삭제되는지 검증한다 (android/app/src/androidTest/kotlin/com/learnrun/app/watch/WatchPrivacyTest.kt, android/wear/src/androidTest/kotlin/com/learnrun/wear/WatchAccountDeletionTest.kt)
- [x] T047 탈퇴 command를 run command와 분리하고 계정·건강정보를 포함하지 않는 phone tombstone 저장·재연결 재시도·ACK 제거와 watch 준비 정보·버퍼·미전송 기록 멱등 삭제를 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/watch/PendingWatchDeletionStore.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchAccountDeletionCoordinator.kt, android/wear/src/main/kotlin/com/learnrun/wear/storage/WearAccountDeletionHandler.kt)
- [ ] T048 갤럭시 워치4 이후 실기기로 연결 3분, PHONE_WATCH 지연·시각 오차, 3분 단절 복구, WATCH 400m×5바퀴, 60분 배터리, 전송 전 유실 0건을 측정한다 (specs/013-galaxy-watch/field-test-results.md)
- [x] T049 quickstart 전체 명령과 US1~US6 및 오프라인 탈퇴 시나리오를 실행하고 SC-001~SC-010 결과를 문서화한다 (specs/013-galaxy-watch/quickstart.md, specs/013-galaxy-watch/field-test-results.md)
- [x] T052 실기기 PHONE_WATCH 지연을 재도록 워치 송신·phone 수신 시점을 debug 빌드 logcat `WatchLatency` 태그로 남기고 수집·계산 방법을 적는다 (android/wear/src/main/kotlin/com/learnrun/wear/connection/WearLiveSender.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/watch/WatchLiveDataSource.kt, specs/013-galaxy-watch/field-test-results.md)

---

## 워치 자동 연결 (S15P31E104-597)

- [x] T066 [US1] 페어링된 지원 워치와 워치 앱이 있으면 사용자가 직접 끊지 않은 한 자동으로 연결로 본다. `WatchLinkStore`에 "사용자가 직접 끊음"(기본 false)을 더하고 연결 의도를 그 반대로 맞춘다. 설정 해제는 이 값을 참으로, 연결은 거짓으로 바꾼다. 로그인·재설치로 계정이 바뀌면 이 값을 거짓으로 두고 자동 연결한다. 러닝 시작 화면에서 워치 방식이 권한 때문에 잠기면 "설정으로 가기" 대신 그 자리에서 워치 앱을 열어 권한을 요청한다(FR-001·FR-003 개정, QA 5차 F57·F58) (`android/core/data/src/main/kotlin/com/learnrun/core/data/watch/`, `android/feature/prerun/`, `android/app/`, 관련 테스트) (S15P31E104-597)

## 워치 준비 취소 (S15P31E104-598)

- [x] T067 [US6] 휴대폰에서 워치 연결을 끊으면 워치에 보관된 "워치만" 준비값을 거두게 한다. `WatchPrepCancel`(프로토콜 1.3)과 Data Layer 코덱을 더하고, 휴대폰 `WatchPrepCanceller`가 연결 의도가 켜짐→꺼짐으로 바뀔 때 한 번 보내며, 워치 `WearRunController.cancelPrep`이 달리는 중이 아니면 준비값을 지우고 대기 화면으로 돌아간다(contracts/watch-prerun.md 2절, QA 5차 F62) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/watch/`, `android/core/data/src/main/kotlin/com/learnrun/core/data/watch/`, `android/wear/`, `android/app/`, 관련 테스트) (S15P31E104-598)

## Dependencies & Execution Order

### Phase 의존성

- Setup → Foundational → User Story 순서다.
- 005는 Foundational T003~T007 완료 뒤 실제 워치 없이 먼저 진행할 수 있다.
- US1 연결 상태는 US2·US3·US5의 실제 adapter보다 먼저 필요하다.
- US2 실시간 경로 뒤 US3 재전송·보충을 붙인다.
- US4 체중은 Foundational과 Health Connect setup 뒤 US2·US3과 병렬 가능하다.
- US5는 US1·US2·US3의 실패 경로를 완성한다.
- US6은 Foundational 준비 계약과 US1 연결 adapter를 사용하지만 기록 엔진·UI 테스트는 US2~US5와 병렬 준비할 수 있다.
- Polish는 대상 Story 완료 뒤 실행한다.

### 다른 spec 연동

- **001**: `StartRequest`, `RunStartSnapshot`, `RunRepository`, 심박·케이던스·보충 저장, 프로필·동의 계약을 재사용한다.
- **004**: 선택 가능 범위와 snapshot의 사다리·스테이지·소속 주를 사용한다.
- **005**: WATCH `runId` 사전 발급, 방식 선택, 준비 전달과 시작 gate를 소유한다. PHONE_WATCH ID는 013 시작 확인 단계가 확정하고 006이 같은 ID로 시작 조건을 준비한다.
- **006**: `WatchLiveData`, 위치·거리·split·자동 일시정지 규칙과 phone 세션을 사용한다.
- 2026-11-06 자동 일시정지 제거(S15P31E104-459): T036·위 006 항목의 자동 일시정지 규칙은 멈춤(판정 제외) 규칙으로 바뀌었고, 준비 값(`WatchPrepPayload`)의 `autoPause`는 지웠다. 체크박스는 당시 완료 기록이다.
- **007**: WATCH 인터벌을 금지한다.
- **008·009·011·012**: 완료 뒤 피로·결과·체중 추이·연속 기록을 소비한다. 미구현이면 port/Fake로 검증하고 각 spec 병합 뒤 wiring을 확인한다.

### 병렬 작업

```text
Foundational: T003 WatchStatus | T004 WatchPrepSender | T005 protocol 모델
US2: T013 protocol 테스트 | T014 source 테스트 | T015 센서 adapter
US3: T020 merge 테스트 | T021 coordinator 테스트
US6: T035 준비 검증 | T036 엔진 재생 | T037 전송 테스트
```

## Implementation Strategy

### 005 선행 범위

1. Setup 중 공용 모듈에 필요한 부분을 확인한다.
2. Foundational T003~T007을 완료한다.
3. 005가 Fake로 방식 잠금과 WATCH 전달을 구현할 수 있는지 확인한다.

### MVP

1. Setup + Foundational
2. US1 연결·상태
3. US2 PHONE_WATCH 실시간 수집
4. US3 연결 끊김 복구

### 점진 추가

1. US4 Health Connect 체중
2. US5 실패·권한 경로
3. US6 WATCH 단독 기록
4. Polish 실기기·배터리·개인정보 검증
