Epic: S15P31E104-321

# Tasks: 달리는 중 실제 경로 지도

**Input**: `specs/017-run-map-kakao/`의 spec.md, plan.md, research.md, data-model.md, contracts/live-route-map.md, quickstart.md

**Prerequisites**: 006 기록 엔진·중간 저장·이어 달리기, 009 카카오맵 초기화·선택·release 차단과 결과 지도, 015 시뮬레이터가 있는 현재 코드. 구현 전에 `/speckit-jira`로 phase별 Jira 키를 채운다.

**Tests**: SC-001~007과 quickstart의 단위·Robolectric/Compose·실기기 검증을 따른다. 테스트 task를 구현 task보다 먼저 두고, 구현 전 실패를 확인한다. JVM에서는 항상 fallback을 그리며 SDK 호출은 대역으로만 검증한다. 실제 카카오맵 렌더링 증거는 ARM 실기기에서 남긴다.

**Organization**: User Story별로 묶었다. 공용 SDK 설정·초기화·사용 조건은 `core:map`, 경로 port는 `core:domain`, 발행·변환·화면 연결은 `feature:tracking`, SDK 없는 표시 모델·공용 그림은 `core:designsystem`이 맡는다. phase 하나는 Jira Story/Task 하나와 MR 하나에 대응하고, 체크박스 하나는 독립적으로 커밋할 수 있는 단위다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 같은 병렬 묶음의 앞 task에 의존하지 않아 병렬로 할 수 있다. 선행 조건은 Dependencies에서 확인한다.
- **[Story]**: User Story phase의 task만 `[US1]`~`[US3]`를 붙인다.
- 모든 task 끝 괄호에 작업 대상 경로를 적는다. 신규 파일도 기존 패키지 경로를 따른다.

## 경로 기준

- 도메인: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/`
- 도메인 테스트: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/`
- 공용 지도: `android/core/map/src/main/kotlin/com/learnrun/core/map/`
- 공용 지도 테스트: `android/core/map/src/test/kotlin/com/learnrun/core/map/`
- 디자인 시스템: `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/{component,route}/`
- 디자인 시스템 테스트: `android/core/designsystem/src/test/kotlin/com/learnrun/core/designsystem/`, `android/core/designsystem/src/androidTest/kotlin/com/learnrun/core/designsystem/`
- 기능 모듈: `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/{engine,ui,ui/map,di}/`
- 기능 테스트: `android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/`, `android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/`
- 결과 지도: `android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/`
- 앱 시작: `android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt`
- 시뮬레이터: `android/core/simulator/src/main/resources/scenarios/`, `android/app/src/debug/kotlin/com/learnrun/app/simulator/`
- 검증 기록: `specs/017-run-map-kakao/verification.md`를 구현 단계에 만들고 측정 결과를 누적한다.

---

## Phase 1: Setup (S15P31E104-322)

**Purpose**: 009의 SDK 설정 소유권을 새 `:core:map` 모듈로 옮기고 소비 모듈을 연결한다.

- [x] T001 Android library `:core:map` 골격과 namespace `com.learnrun.core.map`을 만들고 settings에 등록한다. 기존 Android·Kotlin·JUnit5 설정과 SDK 2.15.2 version catalog를 사용한다 (`android/core/map/build.gradle.kts`, `android/settings.gradle.kts`)
- [x] T002 report의 `KAKAO_NATIVE_APP_KEY`·`KAKAO_MAP_ENABLED` BuildConfig, kakao-maps 의존성, consumer 규칙, release 단위 테스트 활성화·패키지 필터를 core:map으로 옮긴다. Gradle property 우선·키 기본 빈 값·플래그 기본 false·release false/빈 키 고정을 유지하고 SDK 타입을 사용하는 소비 모듈까지 의존성이 전달되게 한다 (`android/core/map/build.gradle.kts`, `android/core/map/consumer-rules.pro`, `android/feature/report/build.gradle.kts`, `android/feature/report/consumer-rules.pro`)
- [x] T003 report·tracking·app에 core:map 의존성을 연결한다. tracking에서 report를 참조하지 않고 designsystem에는 SDK를 넣지 않는다 (`android/feature/report/build.gradle.kts`, `android/feature/tracking/build.gradle.kts`, `android/app/build.gradle.kts`)
- [x] T004 현재 레포의 모듈별 dependency locking을 따라 core:map lockfile을 생성하고 의존성 이동으로 달라진 lockfile을 갱신한다. 009 T082의 SDK 2.15.2 고정을 유지하고 무관한 버전 변경이 없는지 확인한다 (`android/core/map/gradle.lockfile`, `android/feature/report/gradle.lockfile`, `android/feature/tracking/gradle.lockfile`, `android/app/gradle.lockfile`)

**Checkpoint**: SDK 설정·키·release 차단의 소유 모듈이 하나이고 소비 모듈의 의존성이 연결됐다.

---

## Phase 2: Foundational (S15P31E104-323)

**Purpose**: 공용 지도 기반, 실시간 경로 발행·변환, GPS 상태와 공용 그리기를 준비한다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

### Tests for Foundational

- [x] T005 [P] report의 `KakaoMapBuildConfigTest`·`KakaoMapInitializerTest`를 core:map 패키지로 옮긴다. 설정 우선순위·기본값·release 강제 false/빈 키와 조건 미충족 시 초기화 생략·실패 격리를 검증한다 (`android/core/map/src/test/kotlin/com/learnrun/core/map/KakaoMapBuildConfigTest.kt`, `android/core/map/src/test/kotlin/com/learnrun/core/map/KakaoMapInitializerTest.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/KakaoMapBuildConfigTest.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/KakaoMapInitializerTest.kt`)
- [x] T006 [P] 공용 사용 조건 행렬 테스트 작성: enabled·키·초기화 성공·armeabi-v7a/arm64-v8a 조합, 빈 ABI·x86_64·실패 조건에서는 사용 불가. 기존 009 선택 결과와 같아야 한다 (`android/core/map/src/test/kotlin/com/learnrun/core/map/KakaoMapAvailabilityTest.kt`)
- [x] T007 [P] 공용 생명주기 helper 테스트 작성: ON_RESUME·ON_PAUSE·dispose에 맞는 resume·pause·finish, observer 해제와 중복 연결 방지를 SDK 대역으로 확인한다 (`android/core/map/src/test/kotlin/com/learnrun/core/map/MapViewLifecycleTest.kt`)
- [x] T008 [P] LiveRoute 모델·port 계약 테스트 작성: 시작은 빈 경로, 활성 run 없음은 null, 불변 목록과 runId, 중첩 current·kilometer·point를 포함한 모든 toString에 좌표가 나오지 않아야 한다(data-model 1·6절, 계약 1절) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/tracking/LiveRouteTest.kt`)
- [x] T009 [P] RunEngine 발행 테스트 작성: store 직후 점 추가, weak의 counted=false 조기 반환 전 발행, 정확도 20m/초과 경계, onSplit 완료 km·마지막 저장 점·구간 페이스 발행과 후속 발행의 km 덮어쓰기 방지, SIGNAL_LOST 열기·닫기·위치 없는 tick 발행을 검증한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineLiveRouteTest.kt`)
- [x] T010 [P] 복원 테스트 작성: 저장 routePoints·segments·APP_GAP 재조립, 위치 필터 재실행으로 완료 1km 위치 재계산·split 페이스 연결, 지점 미발견 시 marker 생략, 복원 전 기본색·이후 구간색과 새 점 추가를 검증한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/RunEngineLiveRouteRestoreTest.kt`)
- [x] T011 [P] holder 테스트 작성: 신규 구독자가 최신 전체 경로를 받으며 snapshot 주기와 독립적으로 갱신되고 clear 후 null이 된다. RunSessionReader와 LiveRouteReader가 같은 holder를 읽는 계약도 확인한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/ActiveRunSessionHolderTest.kt`)
- [x] T012 [P] 변환기 테스트 작성: 10초 정확히/초과 경계, 닫힌 gap 겹침·열린 gap·APP_GAP 분리와 연결선 0개, 연속 weak 점선과 정상↔weak 경계, paceState·policyTag 색 span 우선순위, 목표 없음·미확인 태그 기본색, 완료 split만 km 표시·null 페이스 순서 보존, 빈 경로·한 점과 원본 불변을 검증한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapperTest.kt`)
- [x] T013 [P] 표시 모델의 중첩 좌표·bounds까지 toString이 숨기는지 테스트한다 (`android/core/designsystem/src/test/kotlin/com/learnrun/core/designsystem/route/LiveRouteMapDataTest.kt`)
- [x] T014 [P] research 3절의 dot 매핑 테스트 작성: 권한 없음·위치 꺼짐 NONE, 첫 점 전 SEARCH, 위치가 있으면 signalLost→LOST·weak→WEAK 우선, PAUSE/AUTO_PAUSE·GOAL·RUN, 방향 없음·정지 중 부채꼴 숨김을 확인한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/RunMapDotTest.kt`)
- [x] T015 [P] RunMap 공용 그리기 추출 전 상태별 Preview·스크린샷 기준을 확보한다. 기존 스크린샷 테스트가 있으면 그대로 사용하고 없으면 동일 입력 비교 테스트를 추가해 점·태그·말풍선의 추출 전후 결과가 같은지 확인한다 (`android/core/designsystem/src/androidTest/kotlin/com/learnrun/core/designsystem/component/RunMapDrawingTest.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMap.kt`)

### Implementation for Foundational

- [x] T016 KakaoMapInitializer와 사용 가능 조건을 core:map으로 옮긴다. 플래그 꺼짐·키 없음·ABI 미지원이면 초기화하지 않고, 초기화 실패가 앱 시작을 막지 않게 한다 (`android/core/map/src/main/kotlin/com/learnrun/core/map/KakaoMapInitializer.kt`, `android/core/map/src/main/kotlin/com/learnrun/core/map/KakaoMapAvailability.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/KakaoMapInitializer.kt`)
- [x] T017 RouteMapSelector의 조건 판정을 공용 availability에 위임하고 LearnRunApplication이 core.map 초기화를 호출하게 바꾼다. 결과 화면의 renderer 매핑·빈 경로 처리는 유지하며 기존 RouteMapSelectorTest를 통과시킨다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/RouteMapSelector.kt`, `android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/RouteMapSelectorTest.kt`)
- [x] T018 MapView 생명주기 helper를 추출하고 KakaoRouteMap에 연결한다. 화면 해제 시 observer와 MapView를 정리한다 (`android/core/map/src/main/kotlin/com/learnrun/core/map/MapViewLifecycle.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/KakaoRouteMap.kt`)
- [x] T019 [P] LiveRoute·점·gap·완료 kilometer·current 모델과 읽기 전용 LiveRouteReader StateFlow port를 정의한다. 좌표 보유 타입의 toString을 숨기고 기존 RunSessionReader·snapshot·서버 DTO에는 경로 목록을 추가하지 않는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LiveRoute.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/LiveRouteReader.kt`)
- [x] T020 ActiveRunSessionHolder에 LiveRouteReader·발행·clear를 구현하고 TrackingModule에서 두 reader port를 같은 holder 인스턴스에 바인딩한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/ActiveRunSessionHolder.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/di/TrackingModule.kt`)
- [x] T021 RunEngine에서 시작·store 직후·weak 조기 반환 전·onSplit·SIGNAL_LOST 시작/종료·tick에 최신 경로를 발행한다. UI를 위한 거리·GPS 재판정 없이 저장 당시 paceState·policyTag와 마지막 위치·방향을 전달한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt`)
- [x] T022 RunEngine 복원 시 저장 경로·gap·APP_GAP·완료 km를 재조립해 발행한다. data-model 5절대로 위치 필터를 다시 돌려 km를 구하고 복원 전 색은 기본색으로 두며 Room·checkpoint 형식은 바꾸지 않는다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt`)
- [x] T023 [P] SDK 없는 LiveRouteMapData를 정의한다. pieces·gap 분리 정보·색 span·weak·완료 km·current·bounds를 담고 모든 좌표 보유 타입의 toString을 숨긴다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/LiveRouteMapData.kt`)
- [x] T024 LiveRouteMapper를 구현해 T012의 경계·색·km 규칙을 적용한다. 009의 분리 기준만 따르고 gap 연결선은 만들지 않으며 원본 기록을 수정하지 않는다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapper.kt`)
- [x] T025 RunScreen의 mapDotOf를 research 3절 우선순위로 고친다. signalLost는 마지막 위치의 LOST, 끊김이 아닌 저장 weak 점은 WEAK로 구분하고 권한·위치 서비스 문제의 006 중단 이유를 유지한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt`)
- [x] T026 RunMap의 점·방향·정확도 원·태그·말풍선 그리기를 공용 함수로 추출한다. 기존 Preview와 스크린샷 결과를 동일하게 유지하고 LearnRunTheme 토큰을 사용한다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMap.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMapOverlay.kt`)
- [x] T027 공용 모듈 이동 뒤 009 회귀 검증: 초기화·선택·release 정책·빈 경로·출발/도착·기존 gap 표시·SDK 오류 fallback을 확인하고 core:map debug/release 및 report 테스트 결과를 기록한다 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/RouteMapSelectorTest.kt`, `specs/017-run-map-kakao/verification.md`)

**Checkpoint**: 두 지도에 전달할 경로·상태와 공용 SDK 기반이 준비됐고, 009 결과 지도와 기존 공용 그림의 회귀 검증이 통과했다.

---

## Phase 3: User Story 1 - 달리는 중 실제 지도에서 달린 길과 지금 위치를 본다 (Priority: P1) 🎯 MVP (S15P31E104-324)

**Goal**: 작은 지도에 실제 경로와 상태별 현재 위치를 표시하고 가려지지 않는 영역 가운데로 따라간다.

**Independent Test**: 사용 조건을 충족한 ARM 로컬 debug 빌드에 정상·약함·끊김 경로를 넣는다. 펼친 지도 없이 실제 위치·색·끊긴 선·말풍선·제스처 차단·화면 꺼짐을 확인한다. 이 단계는 MVP의 지도 부분이며 배포 범위는 US2까지다.

### Tests for User Story 1

- [x] T028 [P] [US1] LiveRouteMap 계약 테스트 작성: 동일 LiveRouteMapData·dot·tag·padding이 renderer 대역에 그대로 전달되고 runId가 다른 snapshot·경로는 조합되지 않으며 접근성 설명 뒤 GPS 상태 문장이 붙고 좌표는 노출되지 않아야 한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapTest.kt`)
- [ ] T029 [P] [US1] 화면 생명주기 테스트 작성: ON_PAUSE 이후 Compose draw·overlay 애니메이션·SDK 갱신 호출이 0회이고 엔진 기록은 계속된다. ON_RESUME에서 누적 경로·최신 상태를 반영하고 dispose 시 정리한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapLifecycleTest.kt`)
- [x] T030 [P] [US1] 경로 청크 테스트 작성: 500점 경계·연속 청크 경계 점 공유·gap 미연결·색/weak/km 경계 보존, 일반 append 때 마지막 청크만 재구성, 소급 gap은 해당 청크만 무효화·복원은 전체 재구성한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteChunksTest.kt`)

### Implementation for User Story 1

- [x] T031 [US1] Figma MCP get_design_context·get_screenshot으로 248:2·249:2를 확인한 뒤 `### 달리기`에 가상 시안과의 차이인 실제 지도·배경 없는 실제 경로·GPS 끊김 회색 점을 적는다. 확인 전에는 시안 차이를 확정해 쓰지 않는다 (`docs/design/screens.md`) (U3 브랜치 T047 커밋에서 함께 기록)
- [x] T032 [US1] KakaoRunMap의 RouteLine 경로 렌더링을 구현한다. 500점 청크의 완료 부분을 고정하고 마지막 청크만 갱신하며 gap은 잇지 않는다. 갱신·제거·색 span·점선은 research 5절의 확인 필요 항목을 구현 때 2.15.2 문서로 검증한 방식으로 연결한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteChunks.kt`)
- [x] T033 [US1] 공용 점·태그·말풍선을 Compose overlay로 올리고 작은 지도 FOLLOW를 구현한다. 카드 밖 영역 중심에 현재 점을 두고 제스처를 끄며 업체 로고·저작권이 가리지 않게 한다. 좌표→화면 변환·listener·비대칭 여백·제스처 차단·로고 위치는 research 6절의 확인 필요 항목을 2.15.2 문서로 검증한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`)
- [x] T034 [US1] 계약 3절의 LiveRouteMap 진입점을 만들고 renderer 대역 주입·접근성·생명주기를 연결한다. ON_PAUSE에서 그리기·애니메이션·SDK 갱신을 멈추고 ON_RESUME에서 최신 경로를 반영한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMap.kt`)
- [x] T035 [US1] RunScreen에서 LiveRouteReader를 구독하고 snapshot과 runId가 일치할 때만 변환해 작은 지도에 전달한다. 첫 점 전 SEARCH·권한 없음 NONE·현재 말풍선을 유지하고 거리로 가상 경로를 만들지 않는다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt`)
- [ ] T036 [US1] quickstart 3·4절대로 ARM 실기기에서 실제 도로·하천변 수동 검증을 한다. 정상 경로 정합·끊김 연결선 0개(SC-006), 새 점 1초 이내 반영(SC-001), 상태·말풍선·접근성(SC-007), 작은 지도 제스처 차단·업체 표기·화면 off/on 결과를 남긴다 (`specs/017-run-map-kakao/verification.md`)
- [x] T063 [US1] 펼친 지도처럼 화면이 이미 RESUMED일 때 MapView.start 전에 resume을 불러 NullPointerException이 나는 문제를 고친다. 생명주기 연결을 AndroidView 뒤로 옮긴다. 에뮬레이터(arm64 설치)에서 펼친 지도에 경로·지금 위치가 안 보이던 원인이다 (T033 변경) (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`)

**Checkpoint**: 로컬 debug의 작은 실제 지도만으로 US1을 검증할 수 있다. release용 MVP는 다음 US2를 포함한다.

---

## Phase 4: User Story 2 - 카카오맵을 쓸 수 없어도 러닝을 계속한다 (Priority: P1) (S15P31E104-325)

**Goal**: 배경 없이 실제 경로를 그리고 SDK 사용 불가·오류 때 지도 자리만 바꾼다. 같은 run에서 오류 전환을 유지한다.

**Independent Test**: 카카오맵 없이 fallback만으로 빈 경로·한 점·상태·접근성·기록과 조작을 검증한다. US1의 LiveRouteMap 진입점을 공유하지만 실제 SDK나 키는 필요 없다. JVM 테스트는 항상 fallback을 렌더링하고 오류는 대역으로 주입한다.

### Tests for User Story 2

- [x] T037 [P] [US2] fallback 투영·그리기 테스트 작성: 첫 점 기준 동쪽 x·남쪽 y와 위도 cos 보정, 비대칭 padding, gap 연결선 0개·색/weak 경계, 빈 경로·한 점의 0 크기 bounds, BLANK에 강·도로·건물·가상 코스 없음과 좌표 타입 toString 숨김을 확인한다 (`android/core/designsystem/src/test/kotlin/com/learnrun/core/designsystem/component/LiveRouteTrackTest.kt`)
- [x] T038 [P] [US2] run 오류 latch 테스트 작성: 오류 뒤 펼침·접기·화면 off/on·화면 재생성·같은 run 복구에서도 mapFailedForRun을 유지하고 새 run에서만 초기화한다(data-model 3절) (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapStateTest.kt`)
- [x] T039 [P] [US2] Robolectric/Compose 실패 행렬 테스트 작성: flag off·release·키 없음·ABI 미지원·초기화/인증 실패·onMapError 각각 fallback, 불가 조건에서 MapView 생성 생략, 오류 뒤 1초 이내 지도만 교체를 확인한다. 타일만 미수신이면 기존 경로·점 갱신을 유지하고 SDK 오류와 구분한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteFallbackTest.kt`)
- [x] T040 [P] [US2] Compose 통합 테스트 작성: 동일 입력의 지도 없는 실행과 거리·시간 일치, 코칭 누락·pause/resume/finish 실패 0건, 다른 블록 유지, 모든 GPS 상태의 접근성 문장 일치, 권한 회수·위치 꺼짐의 006 중단을 fallback이 재개하지 않음을 확인한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/RunMapFailureIntegrationTest.kt`)

### Implementation for User Story 2

- [x] T041 [US2] RunMapJumpTrack에서 미터→화면 투영만 추출하고 실제 위경도→로컬 미터 변환과 안전한 빈 경로·한 점 처리를 구현한다. 원본 좌표를 바꾸지 않고 회전 시 방향 부채꼴에도 같은 변환을 적용한다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMapJumpTrack.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LiveRouteTrack.kt`)
- [x] T042 [US2] RunMapScenery.BLANK와 실제 track 입력을 추가하고 조각·색·weak·현재 점·말풍선을 그린다. 출발 전·카운트다운·측정 무효 화면의 meters-only 모드는 유지한다. SEARCH·RUN·PAUSE·AUTO_PAUSE·WEAK·LOST·GOAL·NONE·빈 경로·한 점 Preview를 추가한다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMap.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMapScene.kt`)
- [x] T043 [P] [US2] runId 단위 mapFailedForRun holder와 저장 가능한 화면 상태 연결을 구현한다. MapView·펼친 지도 내부 remember에 두지 않고 같은 run 복구에도 보존하며 새 run에서만 초기화한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapState.kt`)
- [x] T044 [US2] 공용 availability와 run latch로 LiveRouteMap renderer를 선택하고 RunScreen에서 작은/펼친 지도보다 위에 오류 상태를 둔다. onMapError는 지도만 fallback으로 바꾸고 타일 미수신은 전환 원인으로 삼지 않는다. 거리·시간·코칭·러닝 조작과 접근성은 유지한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMap.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt`)

**Checkpoint**: fallback만으로 US2를 검증할 수 있고 US1+US2의 P1 MVP가 완성됐다. 001 결정 전 release는 모두 이 fallback을 쓴다.

---

## Phase 5: User Story 3 - 펼친 지도에서 달린 길 전체와 구간 페이스를 살펴본다 (Priority: P2) (S15P31E104-326)

**Goal**: 두 renderer 모두 전체 맞춤·실측 1km 말풍선·직접 움직임·내 위치 복귀를 제공한다.

**Independent Test**: 완료한 여러 km·null 페이스·끊김이 있는 같은 경로로 펼침→조작→내 위치→접기를 확인한다. JVM fallback과 ARM 카카오맵에서 같은 모드·padding·말풍선 규칙을 검증한다.

### Tests for User Story 3

- [x] T045 [P] [US3] 카메라 상태 holder 단위 테스트 작성: 작은 지도 FOLLOW, 펼침 FIT_ALL, 사용자 조작 FREE, 내 위치 FOLLOW·일시적 정확도 원 강조, 접기 FOLLOW. 화면 off/on은 모드 유지, 새 점은 FOLLOW 추종·FIT_ALL 재맞춤·FREE 시점 유지여야 한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteCameraStateTest.kt`)
- [x] T046 [P] [US3] ExpandedMap Compose 테스트 작성: 위 흐린 띠·아래 시트 밖 전체 경로, 완료 km만 해당 페이스로 표시·null 순서 보존, 현재/1km 말풍선 겹침 회피, 조작→내 위치→접기와 오류 latch 공유를 renderer 대역 및 fallback으로 검증한다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/ExpandedMapTest.kt`)

### Implementation for User Story 3

- [x] T047 [US3] Figma MCP get_design_context·get_screenshot으로 227:2를 확인하고 `### 달리기`에 실제 경로 전체 맞춤·실측 1km 말풍선·fallback과 시안의 차이를 기록한다 (`docs/design/screens.md`)
- [x] T048 [US3] 화면 state/작은 holder에 FOLLOW·FREE·FIT_ALL과 내 위치 강조 전이를 구현한다. 카메라 객체를 ViewModel에 넣지 않고 화면 off/on에 모드를 유지한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteCameraState.kt`)
- [x] T049 [US3] KakaoRunMap에 CameraUpdateFactory.fitMapPoints 기반 전체 맞춤·직접 움직임·내 위치 복귀를 연결한다. 흐린 띠·시트·옆 여백과 업체 표기를 반영하고 비대칭 여백·좌표 변환·사용자 제스처 구분은 research 6절의 확인 필요 항목을 2.15.2 문서로 확인한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`)
- [x] T050 [P] [US3] fallback 투영에 FIT_ALL·FREE·FOLLOW, 끌기·확대와 내 위치 정확도 원 강조를 연결한다. 실제 accuracy 값을 바꾸지 않고 SDK 지도와 같은 padding·새 점 처리 규칙을 적용한다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LiveRouteTrack.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMap.kt`)
- [x] T051 [US3] 공용 overlay에 완료 km 표시·구간 페이스 말풍선과 현재 말풍선 겹침 회피를 구현한다. 두 renderer에서 공유하고 결측 페이스가 다음 marker로 밀리지 않게 한다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/RunMapOverlay.kt`)
- [x] T052 [US3] RunCards.kt의 ExpandedMap을 LiveRouteMap·실측 kilometers·공유 오류 상태·카메라 holder에 연결한다. 펼칠 때 FIT_ALL, 접을 때 FOLLOW로 바꾸고 RunDemo.kilometerPaces 필드와 가짜 값을 삭제한다 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunCards.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunScreen.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/RunDemo.kt`)
- [ ] T053 [US3] 두 renderer에서 quickstart 3절의 펼친 지도 시나리오를 확인한다. 큰 글꼴·좁은 화면에서도 전체 경로·1km 말풍선·업체 표기가 가리지 않고 모드 전이·gap 미연결·오류 전환 후 접기/펼치기가 유지되는지 기록한다 (`specs/017-run-map-kakao/verification.md`)
- [x] T071 [US3] 경로가 한 점이거나 아주 짧을 때 카카오맵 전체 맞춤이 타일 없는 확대 수준까지 들어가 펼친 지도가 하얗게 보이는 문제를 고친다. 경로 폭이 약 170m보다 작으면 따라가기 확대 수준으로 가운데에 둔다. 실기기(Galaxy S25 Ultra)에서 제자리로 시작한 러닝의 펼친 지도에서 발견했다 (T049 변경) (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`)
- [x] T072 [US3] 카카오맵 비대칭 여백(setPadding)이 기대한 대로 중심을 옮기지 않아, 펼친 지도에서 지금 위치가 아래 시트 밑에 그려지는 문제를 고친다. 여백 대신 화면 좌표로 카메라를 가려지지 않는 영역 가운데로 옮기고, 지금 위치는 늘 좌표→화면 변환으로 그린다. 실기기에서 발견했다 (T033·T049 변경) (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/KakaoRunMap.kt`)

**Checkpoint**: 실제 지도와 fallback 모두 펼친 지도 조작·실측 km를 제공하고 각 User Story를 독립 검증할 수 있다.

---

## Phase 6: Polish & Cross-Cutting Concerns (S15P31E104-327)

**Purpose**: 좌표 보호·성능·화면 꺼짐 배터리·시뮬레이터·009 회귀를 검증하고 001 결정 요청을 넘긴다.

- [x] T054 [P] SC-004 좌표 로그 검사 테스트 작성: 정상·fallback·지도 오류·화면 꺼짐·이어 달리기의 Log/Timber·예외 출력과 semantics에서 직접/중첩 좌표가 0건인지 확인한다. 실패 메시지도 좌표 대신 인덱스·개수로 남긴다 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/ui/map/LiveRoutePrivacyTest.kt`)
- [ ] T055 [P] 2시간 7,200점과 이후 1Hz 입력용 실기기 Compose 성능 계측을 작성한다. quickstart 5절대로 draw·Android 프레임 trace·입력→반영·오류→fallback·조작 지연, SDK 전달 점 수·청크 재구성을 재고 SC-001·002·003 임계값을 검사한다. 2시간 파생 시나리오의 endAtMs·조기 FINISH·목표·반복 횟수도 맞춘다 (`android/feature/tracking/src/androidTest/kotlin/com/learnrun/feature/tracking/ui/map/LiveRouteMapPerformanceTest.kt`, `android/core/simulator/src/main/resources/scenarios/live-route-two-hours.json`)
- [ ] T056 T055를 같은 ARM 로컬 debug 기기에서 Kakao on/fallback 각각 실행한다. 7,200점 이후 최소 5분 1Hz와 지도·러닝 조작을 수행해 멎음 1초 이상·조작 지연 1초 초과 0건(SC-002), 중앙값·P90·최댓값, 청크 비용·복원 비용·원본 보존을 기록한다 (`specs/017-run-map-kakao/verification.md`)
- [x] T057 015 normal-run·gps-outage·interval-run을 실제 RunEngine→holder→화면 연결로 재생한다. 같은 seed·clock으로 두 renderer와 지도 없는 기록의 거리·시간·코칭·조작을 비교하고 weak/LOST·열린/닫힌 gap·인터벌 색·복원 결과를 남긴다 (`android/core/simulator/src/main/resources/scenarios/normal-run.json`, `android/core/simulator/src/main/resources/scenarios/gps-outage.json`, `android/core/simulator/src/main/resources/scenarios/interval-run.json`, `specs/017-run-map-kakao/verification.md`)
- [ ] T058 quickstart 5절대로 화면을 끈 채 같은 기기·입력으로 60분 배터리를 지도 없는 기준과 비교한다(SC-005). 충전선을 빼고 조건을 맞춰 각각 최소 3회 번갈아 측정하며 Compose draw·overlay 애니메이션·SDK 렌더링 0회와 기록 지속을 확인한다. 소모량·편차·계측 한계를 기록하고 판단 불가면 미확인으로 남긴다 (`specs/017-run-map-kakao/verification.md`)
- [ ] T059 quickstart 6절대로 정상·fallback·오류·화면 off·복원의 로그와 네트워크를 검사한다(SC-004). 우리 서버·지도 밖 요청의 좌표 0건, 지도 제공 측은 타일의 보이는 영역 외 위치 정보 0건인지 SDK 문서·실측으로 확인하고 암호화 등 미확인 항목을 구분해 기록한다 (`specs/017-run-map-kakao/verification.md`)
- [x] T060 최종 009 결과 화면 회귀 검증을 수행한다. 공용 초기화·선택·release 차단·빈 경로·출발/도착·기존 gap 표현·오류 fallback이 그대로이며 러닝 종료→결과 화면도 정상인지 테스트·실기기로 확인한다 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/RouteMapSelectorTest.kt`, `specs/017-run-map-kakao/verification.md`)
- [ ] T061 001 담당에게 결정 요청을 넘긴다. 009의 정적 지도와 달리 실시간 추종으로 현재 위치 범위가 계속 전달되는 점, 타일 외 전송 확인 결과·처리 방침·동의 범위를 포함하고 결정 결과만 017 research 9절에 덧붙인다. 이번 작업에서 001 문서를 고치거나 release 차단을 해제하지 않는다 (`specs/017-run-map-kakao/research.md`)
- [ ] T062 quickstart 전체 명령·화면 시나리오·수동/성능/배터리/개인정보 검증 기록을 마무리한다. 명령·일시·기기·빌드·seed·통과/실패 수·최대 지연·배터리 편차·001 결정과 남은 미확인 항목을 남기고 실행하지 못한 검증을 통과로 표시하지 않는다 (`specs/017-run-map-kakao/verification.md`)

**Checkpoint**: SC-001~007 증거와 미확인 항목을 구분해 기록했고, 001의 실시간 위치 범위 결정 요청 결과가 research 9절에 남았다.

---

## Phase 7: User Story 4 - 측정이 무효로 끝나도 실제로 달린 길을 지도에서 본다 (Priority: P2) (S15P31E104-336)

**Goal**: 측정 무효 결과 화면(003)의 지도를 저장된 실제 경로로 바꾼다. 카카오맵을 쓸 수 있으면 카카오맵, 아니면 지도 배경 없는 경로다(FR-020·FR-022).

**Independent Test**: 경로 점이 있는 무효 측정 샘플로 결과 화면을 열어 실제 경로와 사유·"다시 재기"가 함께 보이면 통과.

- [x] T064 [P] [US4] 무효 결과 화면 지도 슬롯 테스트 작성: 슬롯이 있으면 가상 지도·가짜 튄 경로 대신 슬롯을 그리고 사유 타일·제목·"다시 재기"는 그대로, 슬롯이 없으면(화면 미리보기·테스트) 기존 그림을 쓴다 (`android/feature/assessment/src/test/kotlin/com/learnrun/feature/assessment/result/InvalidResultMapTest.kt`)
- [x] T065 [US4] InvalidResultScreen·AssessmentResultScreen·AssessmentNavGraph에 run 경로 지도 슬롯을 더하고, feature:assessment는 다른 feature를 참조하지 않게 한다 (`android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/InvalidResultScreen.kt`, `android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/AssessmentNavGraph.kt`)
- [x] T066 [US4] app에서 무효 측정 run의 저장 경로를 읽어 009 경로 지도(카카오맵·RouteCanvas)로 그리는 슬롯을 연결한다. 경로가 없으면 경로 없음 상태를 그린다 (`android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`)

---

## Phase 8: User Story 5 - 출발 전에 내 위치를 실제 지도에서 확인한다 (Priority: P2) (S15P31E104-337)

**Goal**: 출발 전 지도 카드(005)에 GPS로 잡은 지금 위치를 카카오맵 위에 보여 준다. 카카오맵을 못 쓰면 지도 배경 없이 같은 표시를 그린다(FR-021·FR-022).

**Independent Test**: GPS 상태·위치 샘플로 준비 화면을 열어 잡힘이면 그 위치에 핀, 찾는 중이면 찾는 중 표시, 권한 없음·꺼짐·워치만이면 표시 없음이면 통과.

- [x] T067 [P] [US5] 출발 전 지도 상태 테스트 작성: GPS 읽기 값의 마지막 위치를 화면 상태로 넘기고, 위치 전·권한 없음·꺼짐·워치만이면 위치를 넘기지 않는다. 지도 카드는 슬롯이 있으면 슬롯을 그리고 날씨 칩·GPS 태그는 그대로다 (`android/feature/prerun/src/test/kotlin/com/learnrun/feature/prerun/PreRunMapLocationTest.kt`)
- [x] T068 [US5] PreRun 화면 상태에 지금 위치를 더하고 PreRunMapCard에 지도 슬롯을 연결한다. feature:prerun은 tracking을 참조하지 않는다 (`android/feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/`)
- [x] T069 [US5] app에서 달리는 중 지도 진입점(LiveRouteMap, 카카오맵·대체 화면)으로 출발 전 지도 슬롯을 그린다. 경로 없이 지금 위치 핀만 보인다 (`android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/ui/map/`)
- [ ] T070 [US5] 실기기에서 출발 전 지도 카드와 측정 무효 결과 지도를 카카오맵으로 확인하고 결과를 기록한다 (`specs/017-run-map-kakao/verification.md`)

---

## Dependencies & Execution Order

### Phase 의존성

- **Setup(1) → Foundational(2) → US1(3) → US2(4) → US3(5) → Polish(6)** 순서로 통합한다.
- Setup은 T001 → T002 → T003 → T004다. 기존 SDK 설정 이동과 소비 모듈 연결을 끝내고 lockfile을 갱신한다.
- Foundational은 모든 Story를 막는다. T005~T015 테스트를 먼저 작성한다. 공용 SDK는 T016 → T017·T018, 경로 발행은 T019 → T020 → T021 → T022, 표시 변환은 T019·T023 → T024 순서다. T025는 경로 상태를 읽을 수 있어야 하며 T026은 T015 기준 확보 뒤 진행한다. T027로 공용 변경의 009 회귀를 확인한다.
- US1은 Foundational 이후 시작한다. T031 Figma 확인 뒤 UI를 구현하고 T030 → T032 → T033 → T034 → T035 → T036 순서로 연결한다. T028·T029는 해당 구현보다 먼저 작성한다.
- US2는 **US1의 LiveRouteMap 진입점(T034)**을 사용한다. 다만 fallback 그리기 T037 → T041 → T042는 Foundational 이후 US1과 병렬로 진행할 수 있다. T038 → T043과 fallback 준비가 끝난 뒤 T044에서 통합한다. 펼침·접기 latch 테스트는 이 단계에서는 지도 mount/unmount 대역으로 검증하고 US3에서 실제 ExpandedMap으로 다시 확인한다.
- US3는 US1·US2의 공용 입력·오류 상태를 사용한다. T047 Figma 확인과 T045·T046 테스트 뒤 T048 → T049·T050 → T051 → T052 → T053 순서다.
- Polish는 세 Story 이후 진행한다. T056은 T055 이후, T062는 나머지 검증·인계 결과를 모으는 마지막 작업이다. 같은 verification.md에 결과를 쓰는 작업은 순서대로 반영한다.

### 다른 spec·계약 의존

- 006: 저장 점·위치 필터·split·중간 저장·복원·권한/서비스 중단을 따른다. 지도 때문에 기록 판정을 바꾸지 않는다.
- 007: 저장 당시 policyTag의 접두 구간과 러닝을 보존하고 인터벌 의미색으로 변환한다.
- 009: SDK 버전·ABI·키·플래그·release 차단을 core:map으로 이동한다. 결과 지도 자체의 gap 표현은 변경하지 않는다.
- 015: 기존 시나리오와 debug simulator로 실제 엔진 입력을 재현한다. 짧은 시나리오를 그대로 2시간 검증으로 취급하지 않는다.
- 001: 타일 요청과 실시간 위치 범위 전달의 허용 여부는 담당 결정에 따른다. T061은 그 결과를 017 research 9절에만 기록한다.

### Story 안 순서

- 테스트 작성·실패 확인 → 모델/상태·순수 변환 → renderer → 화면 연결 → 독립 검증 순서다.
- UI 작업은 해당 Figma 노드를 MCP로 먼저 확인한다. 공용 UI는 designsystem을 사용하고 상태별 Preview를 둔다. 색·글자·간격·반경·그림자는 LearnRunTheme 토큰만 쓰며 부족한 값은 DESIGN.md에 먼저 추가한다.
- SDK의 미확인 기능은 research 5·6절의 확인 필요 목록을 2.15.2 문서와 대조한다. 저장소에서 쓰지 않은 메서드 이름을 추정해 구현하지 않는다.

### 병렬 작업

- Foundational의 T005~T015는 서로 다른 테스트 파일을 작성한다. T015가 RunMap 기준을 확보하는 동안 T026은 시작하지 않는다.
- 필요한 테스트를 먼저 쓴 뒤 T019·T023 모델 작성은 공용 SDK 이동과 별도 파일에서 진행할 수 있다.
- US2의 T043은 T038 이후 fallback 투영·그리기와 병렬로 진행할 수 있다.
- US3의 T049·T050은 T048과 각 테스트 이후 다른 renderer 파일에서 병렬 구현한다.
- 동일 파일을 고치는 RunEngine T021·T022, RunScreen T025·T035·T044·T052, RunMap T026·T042·T050은 순서대로 처리한다.

---

## Parallel Example: User Story 1

```text
Foundational 이후 동시에 테스트 작성:
T028 LiveRouteMapTest.kt
T029 LiveRouteMapLifecycleTest.kt
T030 LiveRouteChunksTest.kt
테스트·Figma 확인 뒤 T032 → T033 → T034 → T035 → T036
```

## Parallel Example: User Story 2

```text
Foundational 이후 동시에 테스트 작성:
T037 LiveRouteTrackTest.kt
T038 LiveRouteMapStateTest.kt
T039 LiveRouteFallbackTest.kt
T040 RunMapFailureIntegrationTest.kt
T037 뒤 T041 → T042, T038 뒤 T043은 병렬 가능
US1 T034와 위 구현이 끝나면 T044에서 연결
```

## Parallel Example: User Story 3

```text
US1·US2 이후 동시에 테스트 작성:
T045 LiveRouteCameraStateTest.kt
T046 ExpandedMapTest.kt
T047·T048 이후 T049 KakaoRunMap.kt와 T050 fallback 투영·RunMap.kt 병렬 구현
이후 T051 → T052 → T053
```

---

## 2026-11-06 자동 일시정지 제거 메모

- T014·T042의 `AUTO_PAUSE` dot 매핑과 Preview는 2026-11-06 자동 일시정지 제거(S15P31E104-459)로 지웠다. 일시정지 표시는 `PAUSE` 하나다. 체크박스는 당시 완료 기록이다.

## Implementation Strategy

### MVP (User Story 1 + User Story 2)

1. Setup과 Foundational을 끝내고 009 회귀를 통과시킨다.
2. US1의 작은 실제 지도를 로컬 debug ARM 기기에서 확인한다.
3. US2의 실제 경로 fallback과 실패 전환을 완성한다. 두 Story 모두 P1이며 MVP는 US1+US2다.
4. 각 Story의 Independent Test를 수행한다. 001 결정 전 release에서는 fallback만 표시한다. 플래그 차단 자체를 SDK 포함 release 배포 승인으로 보지 않는다.

### 점진 추가

1. P1 MVP 뒤 US3의 펼친 지도·실측 km·카메라 조작을 두 renderer에 추가한다.
2. Polish에서 실기기 2시간 성능·60분 화면 꺼짐·좌표 보호·015 재생·009 회귀를 확인한다.
3. quickstart 실행 기록과 001 결정 요청 결과를 남긴다. 미확인 항목은 별도 후속 작업으로 추적한다.

### 병렬 진행 전략

1. Setup·Foundational을 먼저 통합한다.
2. US1 SDK 지도와 US2 fallback 그림을 파일별로 나눠 진행하고, 공유 LiveRouteMap 연결은 US1 이후 US2 순서로 합친다.
3. US3 카메라 계약을 정한 뒤 Kakao와 fallback 구현을 나누고 ExpandedMap에서 통합 검증한다.

---

## Notes

- Jira 키는 아직 없다. phase 제목 끝 키는 `/speckit-jira` 단계에서 채우고 임의의 Epic 줄은 만들지 않는다.
- 체크박스 하나는 커밋 하나에 대응한다. Setup·Foundational·Polish에는 Story 라벨을 붙이지 않는다.
- 완료된 체크박스는 되돌리지 않는다. 변경이 필요하면 새 `(Txxx 변경)` task를 추가한다.
- 001 결정 전 release 플래그 false·빈 키 고정을 유지한다. 허용 정책을 feature별로 복제하지 않는다.
- 서버 API·Room 스키마·RunSessionReader 확장은 범위 밖이다. 좌표는 기기 내 표시용으로만 읽고 로그·semantics·서버 DTO에 넣지 않는다.
- Preview·JVM fallback 검증으로 실제 SDK 동작이나 도로 정합·배터리 검증을 대신하지 않는다.
