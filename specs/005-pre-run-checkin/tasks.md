# Tasks: 달리기 전 준비 — 체크인·GPS·날씨

**Input**: `specs/005-pre-run-checkin/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 FOUNDATION의 Setup·Foundational phase(모노레포, version catalog, Room DB, 001 `UserProfile`·`CheckIn`·`RunRecord`·`PermissionState`, `ProfileRepository`·`PermissionStateProvider`·`RunRepository`, `shared/coach/coach-rules.json`·`CoachPhraseRuleChecker`, 설정 화면 뼈대, debug 메뉴, 서버 공통 패키지)

**Tests**: plan·quickstart에 정한 순수 규칙 단위 테스트(`GpsReadinessEvaluator`, `WeatherFreshnessPolicy`, `PreRunValidator`, `RunModePolicy`), FakeLocationSource 기반 GPS 상태 전이 테스트, Compose UI test(접힘·펼침·잠금·권한 카드), 서버 WireMock·계약 테스트를 넣는다. SC-002(GPS 잡힘 전 출발 0건)·SC-005(안내 한 번)·SC-007(날씨 실패로 시작이 막힌 사례 0건)은 자동 테스트로 확인한다. 각 phase에서 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶어 스토리마다 따로 구현·검증할 수 있게 했다. 004·003·006·013이 없어도 `core/fixtures`의 fake와 004 샘플 시나리오로 검증하고, 실제 연동은 Polish에서 한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task만 `[US1]`~`[US5]`를 붙인다
- 경로는 plan.md의 Project Structure를 따른다. 자주 쓰는 루트는 아래와 같다.
  - domain: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/`
  - data: `android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/`, `android/core/data/src/main/kotlin/com/learnrun/core/data/weather/`
  - feature: `android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/`
  - server: `server/src/main/kotlin/com/learnrun/weather/`

---

## Phase 1: Setup

**Purpose**: 005 기능 모듈과 서버 패키지 자리를 만든다. 저장소 전체 초기화는 001이 끝냈다는 전제다.

- [ ] T001 `android/feature/prerun` 모듈을 만들고 `android/settings.gradle.kts`에 등록한다. `core:domain`·`core:data`·`core:designsystem`·`feature:stage`(004 `RunSelectionPanel`) 의존성을 001 convention plugin으로 붙인다 (android/feature/prerun/build.gradle.kts, android/settings.gradle.kts)
- [ ] T002 [P] version catalog에 `play-services-location`을 추가하고 `core:data`에 의존성을 건다 (android/gradle/libs.versions.toml, android/core/data/build.gradle.kts)
- [ ] T003 [P] 서버 `weather` 패키지 뼈대와 `learnrun.weather.kma.*` 설정 키(서비스 키는 환경 변수)를 만든다 (server/src/main/kotlin/com/learnrun/weather/, server/src/main/resources/application.yaml)

---

## Phase 2: Foundational

**Purpose**: 모든 User Story가 기다리는 초안 값, 모델, 준비 상태 저장소, 화면 뼈대, 다른 spec의 fake

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [ ] T004 초안 값을 `PreRunConfig`에 모은다(GPS 20m·fix 나이 5초·이탈 유예 10초, 60초, 체크인 30분, 날씨 1시간·3시간·10km, 타임아웃 5초) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunConfig.kt)
- [ ] T005 [P] `PainArea` 8개 코드와 표시 순서, 001 `CheckIn.painArea` 임시 직렬화(`KNEE,CALF`) 함수를 만든다(FR-010, research §9·§11) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PainArea.kt)
- [ ] T006 [P] 모델 `PreRunDraft`, `PreRunState`, `GpsStatus`, `RunModeLock`, `PreRunHandoff`, `WindForecast`를 data-model §1~§4와 prerun-handoff §3대로 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/model/)
- [ ] T007 [P] `PreRunDraftRepository` 테스트를 먼저 쓴다: 사용자당 한 행, 체크인 완료 29분 뒤 유지·31분 뒤 읽을 때 삭제, 체크인 전 draft와 측정 draft는 화면을 떠나면 삭제, 전달 성공 뒤 삭제(FR-009, US1-6) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/PreRunDraftRepositoryTest.kt)
- [ ] T008 [P] Room 엔티티·DAO `PreRunDraftEntity`, `WeatherCacheEntity`를 만든다(로컬 전용, 서버 미동기화) (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/room/)
- [ ] T009 005 표 Room migration을 작성하고 001 Room database에 엔티티·migration을 등록한다. 계정 잠금은 001 로그아웃 규칙을 따른다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/room/PreRunMigrations.kt)
- [ ] T010 `PreRunDraftRepositoryImpl`을 구현한다(Clock 주입, 30분 만료) (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/PreRunDraftRepositoryImpl.kt)
- [ ] T011 [P] 다른 spec의 fake를 만든다: 004 `TodayRunPlan` 소스(004 샘플 시나리오 사용), 003 측정 안내, 013 `WatchStatusProvider`, 006 `RunLauncher`, 013 `WatchPrepSender`, `FakeLocationSource`(정확도·지연·권한·위치 서비스 조작) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/prerun/)
- [ ] T012 [P] 005 코치 문구(통증 안내, 강풍 안내, 첫 구간 튐 안내, GPS 찾는 중·잡힘·하늘이 보이는 곳, 방식 잠금 3종, 케이던스 안내, 워치에서 시작, 날씨 실패)를 키로 추가하고 `CoachPhraseRuleChecker`를 통과시킨다 (shared/coach/coach-rules.json)
- [ ] T013 `PreRunRoute.stage()`·`PreRunRoute.assessment(type)`와 `PreRunScreen`·`PreRunViewModel` 뼈대(섹션 자리, `ObservePreRunState` 골격)를 만들고 001 내비게이션에 등록한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunRoute.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)

**Checkpoint**: 빈 시작 화면을 열 수 있고 draft가 Room에 저장·만료된다

---

## Phase 3: User Story 1 - 오늘의 달리기를 확인하고 체크인한다 (Priority: P1) 🎯 MVP

**Goal**: 시작 화면에서 오늘의 달리기 종류·목표·페이스·이번 주 몇 번째인지 보여 주고, 종류·단계를 고르고, 통증·피로도 체크인을 받아 이번 달리기 기록에 넘긴다. 측정 모드는 체크인 없이 003 안내 카드를 위에 둔다.

**Independent Test**: 001 스테이지 상태 샘플(004 `STAGE_WEEK_3X_FRESH`)로 시작 화면을 열어 오늘의 달리기와 목표가 보이고, 체크인 두 문항을 답하면 001 체크인으로 handoff에 들어가는지 확인. 004·006 없이 fake만으로 검증한다

### Tests for User Story 1

- [ ] T014 [P] [US1] `PreRunValidator` 테스트: 통증·피로도 중 하나라도 없으면 진행 불가, 통증 있음·부위 없음·피로도 3이면 진행 가능, 통증 없음으로 바꾸면 부위 비움, 측정 모드는 필수 조건 미적용(FR-005, FR-006, Edge Cases) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/PreRunValidatorTest.kt)
- [ ] T015 [P] [US1] `BuildHandoff` 테스트: 스테이지 handoff에 checkIn·selection·resolvedTarget·planVersion이 들어가고 painArea가 정해진 순서로 직렬화, 측정 handoff는 `selection = null`·`checkIn = null`, 현재 6단계에서 5단계 유지 선택 시 selected=5·current=6(US1-8, FR-032, prerun-handoff 불변식) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/BuildHandoffTest.kt)
- [ ] T016 [P] [US1] Compose UI test: 종류·목표·페이스·"이번 주 n번째"가 첫 화면에 보임, 통증 있음이면 부위 목록이 펼쳐지고 복수 선택, 통증 안내는 이 준비에서 한 번만, 피로도 없이 다음을 누르면 안내 후 막힘, 측정 모드는 맨 위 안내 카드·체크인과 종류 선택 없음(US1-1~5·7, SC-005) (android/feature/prerun/src/androidTest/kotlin/com/learnrun/feature/prerun/CheckInFlowTest.kt)

### Implementation for User Story 1

- [ ] T017 [US1] `PreRunValidator`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/PreRunValidator.kt)
- [ ] T018 [US1] `ObservePreRunState`에 화면 분기(FR-004: `NEEDS_ONBOARDING` → 002, `NEEDS_FIRST_ASSESSMENT` → 측정 모드, `NEEDS_LADDER_SELECTION` → 003 결과 화면 선택), `todayPlan`, `resolvedTarget`, `weekOrdinal = completedRuns + 1`을 채운다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunState.kt)
- [ ] T019 [US1] `TodayRunCard`에 종류·목표(시간·거리·목표 기록)·목표 페이스 범위·이번 주 회차와 재측정 교체 미리보기(`pendingReplacement`)를 보여 주고, 004 `RunSelectionPanel`을 넣어 고른 종류·단계를 draft(`selectionKind`, `selectionLowerStage`)에 저장한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/TodayRunCard.kt)
- [ ] T020 [US1] `CheckInSection`(통증 있음·없음, 부위 복수 선택, 피로도 1~5, 통증 안내 한 번)과 `SaveCheckIn` use case를 만든다. `checkInCompletedAt`과 `painNoticeShownAt`을 draft에 남긴다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/CheckInSection.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SaveCheckIn.kt)
- [ ] T021 [US1] 측정 모드: 화면 맨 위에 003 안내 카드를 두고 체크인·종류 선택을 숨기며, 스테이지 순서와 목표 페이스 범위를 보여 주지 않는다(US1-7, FR-001, FR-002, FR-003) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt)
- [ ] T022 [US1] `BuildHandoff`로 draft·004 해석 결과·003 안내를 `PreRunHandoff`로 묶는다(draftId, preparedAt, localDate, zoneId, runKind, checkIn) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/BuildHandoff.kt)
- [ ] T023 [US1] `StartRun` use case: `RunLauncher.start(handoff)` 성공이면 draft 삭제, `SELECTION_STALE`·`CHALLENGE_UNAVAILABLE`·`STAGE_NOT_READY`면 최신 `TodayRunPlan`을 다시 보여 주고 draft 유지. 006 구현 전에는 fake로 검증한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/StartRun.kt)

**Checkpoint**: 시작 화면에서 오늘의 달리기 확인·선택·체크인을 끝내고 handoff를 만들 수 있다. MVP 시연 가능

---

## Phase 4: User Story 2 - 워치를 찰지, 휴대폰을 어디에 둘지 고른다 (Priority: P1)

**Goal**: 워치 상태에 따라 달리기 방식을 고르고, 휴대폰만이면 휴대폰 위치를 받는다. 지난 값은 접힌 한 줄로 보여 주고, 인터벌·측정·워치 상태 때문에 기본값을 못 쓰면 펼친다. 워치만이면 GPS 대기 없이 워치로 넘긴다.

**Independent Test**: 워치 없이 휴대폰 위치를 고르고 출발한 뒤 다음 시작 화면에 같은 값이 미리 선택되어 있고 handoff에 휴대폰 위치가 있으면 통과. 워치 연결 fake로 "휴대폰+워치"를 고르면 휴대폰 위치 단계가 사라지고 handoff 방식이 `PHONE_WATCH`면 통과

### Tests for User Story 2

- [ ] T024 [P] [US2] `RunModePolicy` 테스트: 워치 미연결이면 PHONE 고정, `NO_PERMISSION`·`DISCONNECTED`면 워치 방식 두 개 잠금, 인터벌이면 WATCH 잠금, 측정이면 WATCH 잠금, 기본값 WATCH가 잠기거나 휴대폰 위치 이력이 없으면 펼친 상태(FR-011, FR-015, research §7) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/RunModePolicyTest.kt)
- [ ] T025 [P] [US2] Compose UI test: 처음 사용자는 주머니·암밴드·손이 기본 선택 없이 펼쳐지고 케이던스 안내가 보임, 지난 값은 "휴대폰만 · 암밴드 · 자동 일시정지 켜짐" 한 줄, 휴대폰+워치면 위치를 묻지 않고 "케이던스와 심박은 워치로 재요", 잠긴 방식은 이유와 설정 이동(US2-1·2·4·5·7·8·9) (android/feature/prerun/src/androidTest/kotlin/com/learnrun/feature/prerun/RunModeSectionTest.kt)

### Implementation for User Story 2

- [ ] T026 [US2] `RunModePolicy`로 선택지·잠금 이유·접힘/펼침을 계산한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/RunModePolicy.kt)
- [ ] T027 [US2] 휴대폰 위치 선택 이력(`phonePosition`이 있는 run이 있는지)을 001 `RunRepository`에서 읽어 처음 사용자를 판단한다(research §11 임시 처리) (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/PhonePositionHistory.kt)
- [ ] T028 [US2] `RunModeSummary` 섹션(접힌 한 줄, 펼친 방식 선택, 휴대폰 위치 3개, 케이던스 안내, 잠금 이유)을 만들고 013 `WatchStatusProvider` 상태를 연결한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/RunModeSummary.kt)
- [ ] T029 [US2] handoff에 `runMode`·`phonePosition`(PHONE일 때만)을 넣고, 출발·전달 성공 때 `ProfileRepository.patch`로 `defaultRunMode`·`defaultPhonePosition`을 바꾼다. 취소한 준비는 기본값을 바꾸지 않는다(FR-013, FR-014, research §6) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/BuildHandoff.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/StartRun.kt)
- [ ] T030 [US2] `SendToWatch` use case: 워치만이면 시작 버튼 대신 "워치로 보내기"를 두고, 휴대폰 GPS·위치 권한으로 막지 않으며, `ResolvedRunTarget`·`localDate`를 함께 013 `WatchPrepSender.send`로 넘긴 뒤 "워치에서 시작해 주세요"를 보여 준다(US2-6, FR-016, research §8) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SendToWatch.kt)
- [ ] T031 [US2] 시작 화면에서 인터벌로 바꿨는데 방식이 워치만이면 방식 섹션을 펼치고 "휴대폰+워치"로 바꾸라고 안내한다(Edge Cases) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)

**Checkpoint**: 방식·휴대폰 위치가 기록과 프로필 기본값에 남고 워치만 전달이 동작한다

---

## Phase 5: User Story 3 - GPS가 잡힌 뒤에 출발한다 (Priority: P1)

**Goal**: 위치 정확도 20m 안의 최신 fix가 들어올 때까지 시작 버튼을 잠그고, 잡히면 자동으로 켠다. 권한이 없거나 위치 서비스가 꺼져 있으면 시작 버튼 자리에 권한 카드를 둔다. 화면을 벗어나면 GPS 요청을 멈춘다.

**Independent Test**: FakeLocationSource로 신호가 없을 때 시작 버튼이 잠기고, 정확도 15m fix를 넣으면 조작 없이 켜지면 통과. 권한 없음·위치 서비스 꺼짐이면 권한 카드가 보이고 시작만 막히며, 허용 후 돌아오면 GPS를 다시 찾는지 확인

### Tests for User Story 3

- [ ] T032 [P] [US3] `GpsReadinessEvaluator` 테스트: 25m → 18m(나이 1초) SEARCHING → READY, 18m·나이 30초는 SEARCHING, READY 뒤 30m 8초 유지·12초 SEARCHING, 60초 못 잡으면 SLOW, 권한 NONE·위치 서비스 꺼짐 상태, 권한 획득·위치 서비스 켜짐 때 60초 타이머 재시작(FR-017, FR-018, FR-020, research §1) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/GpsReadinessEvaluatorTest.kt)
- [ ] T033 [P] [US3] `GpsFixMonitor` 테스트: STARTED일 때만 구독, ON_STOP이면 FakeLocationSource 구독 0, 출발 때는 006 요청 등록 ack를 받은 뒤 해제, 워치만이면 구독하지 않음(FR-022) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/location/GpsFixMonitorTest.kt)
- [ ] T034 [P] [US3] READY가 아닌 상태에서는 PHONE·PHONE_WATCH handoff를 만들 수 없고 `primaryAction.Start(enabled = false)`인지 검사한다(SC-002) (android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/usecase/StartGateTest.kt)
- [ ] T035 [P] [US3] Compose UI test: "GPS를 찾는 중이에요" → fix 주입 → "잡혔어요"·버튼 활성·첫 구간 튐 안내 한 번, 60초 뒤 "하늘이 보이는 곳으로 나가 보세요", 권한 NONE·위치 서비스 꺼짐이면 권한 카드(스테이지·측정 모드 모두)(US3-1~5, SC-005) (android/feature/prerun/src/androidTest/kotlin/com/learnrun/feature/prerun/GpsStartBarTest.kt)

### Implementation for User Story 3

- [ ] T036 [US3] `LocationSource`를 FusedLocationProviderClient(`PRIORITY_HIGH_ACCURACY`, 1초, 최소 500ms)로 구현한다. 006 추적과 같은 정확도 기준을 쓰도록 맞춘다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/location/LocationSource.kt)
- [ ] T037 [P] [US3] `LocationServiceStatusProvider`를 `LocationManagerCompat.isLocationEnabled`와 `PROVIDERS_CHANGED_ACTION`으로 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/location/LocationServiceStatusProvider.kt)
- [ ] T038 [US3] `GpsReadinessEvaluator`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/GpsReadinessEvaluator.kt)
- [ ] T039 [US3] `GpsFixMonitor`를 `repeatOnLifecycle(STARTED)`로 구현하고 `ObservePreRunState.gps`와 `primaryAction` 규칙에 연결한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/prerun/location/GpsFixMonitor.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/ObservePreRunState.kt)
- [ ] T040 [US3] `GpsStartBar`(상태 문구, 시작 버튼, 첫 구간 튐 안내 한 번·`gpsJumpNoticeShownAt` 저장)를 만들고 handoff에 `lastFix`를 넣는다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/GpsStartBar.kt)
- [ ] T041 [US3] `LocationPermissionCard`: 001 `PermissionStateProvider.requestNext()`/`openSettings()`, 위치 서비스 꺼짐이면 `Settings.ACTION_LOCATION_SOURCE_SETTINGS`, 돌아오면 GPS 재탐색. 화면 밖 다른 기능은 막지 않는다(FR-021) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/LocationPermissionCard.kt)

**Checkpoint**: GPS가 잡히기 전에는 출발할 수 없고 권한 문제는 시작만 막는다

---

## Phase 6: User Story 4 - 오늘 바람을 미리 안다 (Priority: P2)

**Goal**: 서버가 기상청 초단기예보를 대신 받아 지금부터 3시간 풍속·풍향을 보여 주고, 강풍이면 한 번 안내한다. 받은 값은 달리기 기록에 넘기고, 실패해도 시작은 막지 않는다.

**Independent Test**: 시간별 풍속·풍향이 보이고, 5m/s 이상이면 안내가 한 번만 뜨며, handoff의 `weather`에 같은 값이 들어 있으면 통과. FakeWeatherApi 실패에서 시작이 막히지 않는지 확인

### Tests for User Story 4

- [ ] T042 [P] [US4] 서버 격자 변환 테스트: 서울시청(37.57, 126.98) → (60, 127), 격자 범위 밖 좌표 → `OUT_OF_COVERAGE` (server/src/test/kotlin/com/learnrun/weather/KmaGridConverterTest.kt)
- [ ] T043 [P] [US4] 서버 WireMock 테스트: `WSD`·`VEC`가 정시 오름차순 3개 `hours`로 바뀜, 같은 격자 두 번째 요청은 외부 호출 없음, 외부 503·타임아웃 → 503, 범위 밖 → 422, 요청 로그에 lat·lon 원문 없음 (server/src/test/kotlin/com/learnrun/weather/WeatherServiceTest.kt)
- [ ] T044 [P] [US4] 계약 테스트: `GET /weather/wind` 응답이 weather-api.yaml과 일치(`provider`, `issuedAt`, `servedAt`, `hours`, `attribution`, Cache-Control) (server/src/test/kotlin/com/learnrun/weather/WeatherApiContractTest.kt)
- [ ] T045 [P] [US4] `WeatherFreshnessPolicy`·`WindRules` 테스트: fetchedAt 59분 재사용·61분 재요청, 질의 위치와 fix 9km 재사용·11km 재요청, 1시간 넘은 값은 재요청 실패 시 Unavailable, 풍속 [3.2, 5.0, 4.1] 강풍(FR-024, FR-027, FR-028) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/prerun/WeatherFreshnessPolicyTest.kt)
- [ ] T046 [P] [US4] `WeatherRepository` 테스트: GPS 전 `lastLocation`으로 요청, 좌표를 소수 둘째 자리로 줄여 보냄, 5초 타임아웃·실패 → Unavailable·캐시 미저장, 오프라인에서 1시간 안 캐시 표시(US4-4·5, SC-007) (android/core/data/src/test/kotlin/com/learnrun/core/data/weather/WeatherRepositoryTest.kt)

### Implementation for User Story 4

- [ ] T047 [US4] `KmaGridConverter`(위경도 → Lambert 격자)를 구현한다 (server/src/main/kotlin/com/learnrun/weather/KmaGridConverter.kt)
- [ ] T048 [US4] `WeatherProvider` port와 `KmaUltraShortForecastClient`(`getUltraSrtFcst`, RestClient, 타임아웃 3초), FAKE provider를 구현한다 (server/src/main/kotlin/com/learnrun/weather/WeatherProvider.kt, server/src/main/kotlin/com/learnrun/weather/kma/KmaUltraShortForecastClient.kt)
- [ ] T049 [US4] `WeatherService`(격자·발표 시각 키 Caffeine 캐시 최대 65분, 3시간 slice)와 `WeatherController`(`GET /weather/wind`, Cache-Control, 좌표 미저장·미로그)를 구현한다 (server/src/main/kotlin/com/learnrun/weather/WeatherService.kt, server/src/main/kotlin/com/learnrun/weather/WeatherController.kt)
- [ ] T050 [P] [US4] `WindRules.STRONG_WIND_MPS = 5.0`(006과 공유)과 `WeatherFreshnessPolicy`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/weather/WindRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/WeatherFreshnessPolicy.kt)
- [ ] T051 [US4] `WeatherApi` Retrofit과 `FakeWeatherApi`(성공·실패·지연)를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/weather/remote/WeatherApi.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/prerun/FakeWeatherApi.kt)
- [ ] T052 [US4] `WeatherRepositoryImpl`을 Room 캐시 우선, 1시간·10km 재요청, 실패 시 빈 값으로 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/weather/WeatherRepositoryImpl.kt)
- [ ] T053 [US4] `WeatherSection`(시간별 풍속·풍향, 출처 표시, "날씨를 못 가져왔어요", 강풍 안내 한 번·`windNoticeShownAt` 저장)을 만들고 handoff `weather`에 화면에 보인 값을 복사한다. 실패면 `[]`이고 시작 버튼 조건에 날씨를 넣지 않는다(FR-025, FR-026) (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/WeatherSection.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/BuildHandoff.kt)

**Checkpoint**: 바람 예보가 보이고 기록에 넘어가며, 날씨 실패가 출발을 막지 않는다

---

## Phase 7: User Story 5 - 자동 일시정지를 켜고 끈다 (Priority: P3)

**Goal**: 설정 화면과 시작 화면에서 같은 001 프로필 값으로 자동 일시정지를 켜고 끄며, 시작 화면에서 바꾼 값을 이번 달리기와 프로필에 바로 반영한다.

**Independent Test**: 설정에서 끄면 시작 화면도 꺼짐, 시작 화면에서 켜면 설정도 켜짐, handoff `autoPause`가 같은 값이면 통과

### Tests for User Story 5

- [ ] T054 [P] [US5] Compose UI test: 신규 설치는 켜짐, 설정에서 끄면 시작 화면 꺼짐, 시작 화면에서 켜면 설정 켜짐과 handoff `autoPause = true`(US5-1~3, FR-029~031) (android/feature/prerun/src/androidTest/kotlin/com/learnrun/feature/prerun/AutoPauseSyncTest.kt)

### Implementation for User Story 5

- [ ] T055 [US5] `RunModeSummary`에 자동 일시정지 토글을 넣고 바꾸는 즉시 `ProfileRepository.patch`로 저장한다. handoff에는 이번 값을 넣는다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/section/RunModeSummary.kt, android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/BuildHandoff.kt)
- [ ] T056 [US5] 001 설정 화면 뼈대의 "목표·달리기" 그룹에 자동 일시정지 항목을 넣는다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/settings/AutoPauseSettingItem.kt)

**Checkpoint**: 두 화면의 자동 일시정지 값이 항상 같다

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: 다른 spec 실제 연동, 저장 결과 검증, quickstart 확인

- [ ] T057 004 `ObserveTodayRunPlan`·`ResolveRunSelection`·`RunSelectionPanel`과 003 측정 안내 카드를 fake 대신 실제 구현으로 연결한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunScreen.kt)
- [ ] T058 006 시작 명령에 `PreRunHandoff`를 넘기는 adapter를 만들고, 006 위치 요청 등록 ack 뒤 005 GPS 요청을 해제하는 흐름을 실제 서비스로 확인한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/RunLauncherAdapter.kt)
- [ ] T059 013 `WatchStatusProvider`·`WatchPrepSender` 실제 구현을 연결하고 워치만 전달을 확인한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/usecase/SendToWatch.kt)
- [ ] T060 [P] Room 조회 테스트: 출발한 모든 fixture run에 checkIn(측정 제외)·mode가 있고 PHONE이면 phonePosition이 있음(SC-003) (android/core/data/src/test/kotlin/com/learnrun/core/data/prerun/RunStartFieldsTest.kt)
- [ ] T061 [P] 첫 프레임을 Room 값만으로 그리고 날씨·GPS는 뒤에 채우는지 확인하고, 체크인·방식 선택 시간(SC-001)과 방식 변경 없이 진행한 비율(SC-006)을 남길 로그 이벤트를 추가한다 (android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/PreRunViewModel.kt)
- [ ] T062 quickstart.md 1~3절을 처음부터 끝까지 실행하고 결과를 MR 설명에 남긴다 (specs/005-pre-run-checkin/quickstart.md)

---

## Dependencies & Execution Order

### Phase Dependencies

- **001 선행**: 001 Setup·Foundational(모노레포, Room DB, 001 엔티티·repository, 코치 문구 파일과 checker, 설정 화면 뼈대, debug 메뉴, 서버 공통 패키지)이 끝나야 Phase 1을 시작한다.
- **004 선행(부분)**: T001이 `feature:stage` 모듈에 의존하므로 004 Phase 1이 먼저 있어야 한다. 004 기능 구현은 기다리지 않고 004 샘플 시나리오와 fake로 진행한다.
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다.
- **US1 (Phase 3)**: Foundational 뒤. `BuildHandoff`·`StartRun`을 만들어 이후 스토리가 붙인다.
- **US2 (Phase 4)**: US1의 `BuildHandoff`·`StartRun` 뒤(T029가 같은 파일을 고친다).
- **US3 (Phase 5)**: Foundational 뒤 domain·data task(T032, T033, T036~T038)는 US1과 병렬 가능. 화면 연결(T039~T041)은 US1 뒤.
- **US4 (Phase 6)**: 서버 task(T042~T044, T047~T049)는 Foundational 뒤 Android 작업과 병렬로 할 수 있다. T053은 US1의 `BuildHandoff` 뒤.
- **US5 (Phase 7)**: US2의 `RunModeSummary` 뒤.
- **Polish (Phase 8)**: 모든 User Story 뒤. T057~T059는 각각 004·003, 006, 013 구현이 들어온 뒤.

### 다른 spec과의 관계

- 003: 측정 모드 안내 카드. 005는 내용을 만들지 않는다.
- 004: `TodayRunPlan`, `ResolveRunSelection`, `RunSelectionPanel`, `prepareStart` 오류 코드.
- 006: 시작 명령과 위치 소스. `WindRules`·`PreRunConfig.GPS_READY_ACCURACY_M`을 함께 쓴다.
- 013: 워치 상태, 워치 전달. 워치 GPS 대기는 013이 맡는다.

### 001 계약 1.1.0 요청 (research §11)

아래는 임시 처리로 구현하고 001 계약 1.1.0에서 정리할 항목이다. 005 task에서 001을 직접 고치지 않는다.

- 001 계약 1.1.0의 `CheckIn.painAreas: List<PainArea>` 필드 필요: 지금은 `painArea` 문자열에 쉼표로 이어 넣는다(T005, T022).
- 001 계약 1.1.0의 `RunStart.autoPause: Boolean` 필드 필요: 지금은 handoff로만 넘기고 run에 남지 않는다(T055).
- 001 계약 1.1.0의 `UserProfile.defaultPhonePosition` nullable 필요: 지금은 휴대폰 위치 이력으로 처음 사용자를 판단한다(T027).
- 001 `PermissionState`에 위치 서비스 상태가 없어 별도 provider를 둔다(T037).

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- domain 규칙 → data → use case → 화면 순서로 간다.
- 체크박스 하나를 끝내면 바로 커밋하고 `[x]`를 표시한다.

## Parallel Example: Phase 2 Foundational

```text
T005 PainArea                  (domain/prerun/PainArea.kt)
T006 모델                      (domain/prerun/model/)
T007 draft 저장소 테스트       (data/test/prerun/)
T008 Room 엔티티               (data/prerun/room/)
T011 다른 spec fake            (fixtures/prerun/)
T012 코치 문구                 (shared/coach/coach-rules.json)
```

## Parallel Example: User Story 4

```text
서버 담당:   T042 → T043 → T044 → T047 → T048 → T049
Android 담당: T045 → T046 → T050 → T051 → T052 → T053
```

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1: 오늘의 달리기 카드·선택·체크인·handoff
3. 멈추고 확인: 004 샘플로 US1 Independent Test 통과

### Incremental Delivery

1. US1 → US2(방식·휴대폰 위치) → US3(GPS 대기, SC-002)까지가 P1 묶음이고, 이 셋이 끝나야 006에 실제로 출발을 넘길 수 있다
2. US4 날씨는 서버 담당이 Phase 2 뒤부터 병렬로 진행한다
3. US5 자동 일시정지
4. Polish에서 004·003·006·013 실제 연동과 quickstart 전체 확인
