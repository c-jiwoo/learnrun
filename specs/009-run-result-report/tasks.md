Epic: S15P31E104-180

# Tasks: 러닝 결과 리포트

**Input**: `specs/009-run-result-report/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, Room, `RunRepository.supplementReport`, `JudgementEngine`·`CalorieEstimator` port, `SampleRunGenerator`, `CoachPhraseRuleChecker`, 서버 공통 오류·인증, 001 계약 1.1.0의 `Report.splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`, `Tracking.segments`). 006 `core/domain/tracking/gap/GapCalculator`, 006 종료 저장(`RunEngine`·`RunRecovery`, dev 머지됨)

**Tests**: SC-002가 손계산 100% 일치를 요구하고 plan·quickstart가 단위 테스트, golden 표본, Compose UI test, Macrobenchmark, 서버 계약 테스트를 정했으므로 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶었다. 계산은 `android/core/domain/report`의 순수 함수(GAP 식은 006 `GapCalculator`), 차트·경로 그림은 011과 같이 쓰므로 `android/core/designsystem`(선·막대 기본형은 011이 만든다), 화면·종료 처리와 카카오맵 구현(`KakaoRouteMap`)은 `android/feature/report`, DEM 조회는 서버 `elevation` 패키지가 맡는다. 짧은 기록 전송 보류는 001 sync(`core/data`)와 006 종료 저장(`feature/tracking`)을 고친다(research 15절).

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task만 `[US1]`~`[US5]`를 붙인다

## 경로 기준

- 도메인: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/`
- 도메인 테스트: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/`
- 디자인 시스템: `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/{chart,route}/`
- 저장: `android/core/data/src/main/kotlin/com/learnrun/core/data/{elevation,report}/`
- 기능 모듈: `android/feature/report/src/main/kotlin/com/learnrun/feature/report/`
- 기능 테스트: `android/feature/report/src/test/...`, `android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/`
- fixture: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/`
- 벤치마크: `android/benchmark/src/main/kotlin/com/learnrun/benchmark/`
- 서버: `server/src/main/java/com/learnrun/elevation/`, `server/src/main/java/com/learnrun/run/report/`, `server/src/test/java/com/learnrun/`
- 규칙 원본: `shared/rules/report-rules.json`, `shared/coach/coach-rules.json`
- 006 종료 연동: `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/`, 테스트 `android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/`
- 앱 시작: `android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt`

---

## Phase 1: Setup (S15P31E104-181)

**Purpose**: 009 모듈·패키지와 판정 기준 원본을 만든다. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [x] T001 `android/feature/report` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `android/feature/report/build.gradle.kts`에 `core:domain`·`core:data`·`core:designsystem`·Navigation Compose·Activity(`PickVisualMedia`) 의존성을 001 version catalog로 추가
- [x] T002 [P] Macrobenchmark용 `android/benchmark` 모듈을 만들고 `android/settings.gradle.kts`에 등록, release 대상 앱 설정 (`android/benchmark/build.gradle.kts`)
- [x] T003 [P] 서버 `elevation`·`run/report` 패키지를 만들고 `server/build.gradle.kts`에 `mil.nga:tiff` 의존성 추가
- [x] T004 [P] research 13절 초안 값 전부와 `version: "report-1.0.0"`을 담은 `shared/rules/report-rules.json` 작성
- [x] T005 `report-rules.json` 스키마 검사와 `ReportRuleSet` Kotlin 객체 생성 Gradle task를 `android/core/domain/build.gradle.kts`에 추가하고 검사 실패 시 빌드를 멈추게 설정
- [x] T082 [P] 카카오맵 SDK 설정: `android/settings.gradle.kts` `dependencyResolutionManagement`에 maven `https://devrepo.kakao.com/nexus/repository/kakaomap-releases/` 추가, version catalog에 `com.kakao.maps.open:android:2.15.2` 추가하고 `feature/report`에 의존성 연결, `local.properties`·Gradle property `learnrun.kakaoNativeAppKey`를 읽어 `BuildConfig.KAKAO_NATIVE_APP_KEY`로 넣기(없으면 빈 문자열, 저장소에 커밋 안 함), 같은 방식으로 `learnrun.kakaoMapEnabled`를 읽어 `BuildConfig.KAKAO_MAP_ENABLED`로 넣기(기본 false), `LearnRunApplication`에서 플래그가 켜져 있고 키가 있을 때만 `KakaoMapSdk.init`, lockfile 갱신. 완료 기준: 플래그를 넣지 않은 빌드는 키가 있어도 `KAKAO_MAP_ENABLED=false`이고, release 빌드는 001이 카카오맵 사용을 결정하기 전까지 property 값과 상관없이 false로 고정(research 5절) (`android/settings.gradle.kts`, `android/gradle/libs.versions.toml`, `android/feature/report/build.gradle.kts`)

---

## Phase 2: Foundational (S15P31E104-182)

**Purpose**: 모든 User Story와 008이 기다리는 1분 페이스 계산, 종료 GAP 확정 함수, 고도 조회 port, 009 기기 보조값 저장소, golden 표본 골격을 만든다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [x] T006 [P] 종료 GAP 확정 테스트 작성: DEM 고도가 있으면 006 `GapCalculator`로 1km `gapSplits`·점 사이 GAP 거리를 다시 만들고 `gapSource=DEM`, DEM이 없고 006 `gapSplits`가 있으면 그대로 두고 기기 고도 GAP 거리로 `DEVICE`, 둘 다 없으면 `NONE`·null. 009 안에 별도 GAP 식이 없는지 확인 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/gap/FinalGapResolverTest.kt`)
- [x] T007 [P] 이동 시간 1분 창 테스트 작성: 자동·수동 일시정지와 `segments`의 `STOPPED_EXCLUDED`를 빼고 시계를 멈춤, `SIGNAL_LOST`·`APP_GAP`에서 창을 끊음, `HEADWIND`는 계산에 영향 없음, 점 사이 GAP 거리가 null이면 원 거리, 마지막 창은 실제 길이, 위치를 잃은 창은 뺌 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/MinutePaceSeriesTest.kt`)
- [x] T008 `ReportRuleSet` 구현과 JSON 생성 결과 연결 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportRuleSet.kt`)
- [x] T009 [P] `FinalGapResolver.resolve(run, elevation)` 구현. GAP 계산은 006 `GapCalculator`만 부른다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/gap/FinalGapResolver.kt`)
- [x] T010 [P] `MinutePaceSeries.build(route, pauses, segments, gapDistances?)` 구현. 008과 같이 쓰는 공개 함수 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/MinutePaceSeries.kt`)
- [x] T011 [P] `ReportResult`, `ReportDetail`, `Improvement`, `JudgementSkippedReason`, `GapSource`(`DEM`/`DEVICE`/`NONE`), `FinalGap`, `ElevationProfile`, `ElevationPoint` 타입 정의(data-model 1·2절) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportModels.kt`)
- [x] T012 [P] `ElevationRepository` port 작성. 결과는 따로 캐시하지 않고 001 1.1.0 `Report.elevationProfile`로 저장한다 (`android/core/data/src/main/kotlin/com/learnrun/core/data/elevation/ElevationRepository.kt`)
- [x] T013 [P] 기기 보조값 `run_report_details` Room entity·DAO와 `ReportDetailRepository` 작성, 001 Room DB에 등록하고 migration 추가. 서버 동기화 없음 (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/`)
- [x] T014 [P] 고정 고도·`Unavailable`·지연을 고를 수 있는 `FakeElevationRepository` 작성 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/FakeElevationRepository.kt`)
- [x] T015 [P] 손계산 표본 `G01`~`G10` 골격과 seed `9009`, clock `2026-10-20T06:00:00Z`, 목표 범위 `fast=360, slow=420` 기본값 작성 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/ReportGoldenSamples.kt`)
- [x] T016 `feature/report` Hilt 모듈 골격과 결과 화면 route `report/{runId}?entry=FINISH|RECORDS|NOTIFICATION` 등록 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/di/ReportModule.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/navigation/ReportNavigation.kt`)

**Checkpoint**: 샘플 기록으로 GAP 1분 페이스를 만들 수 있고(008도 쓸 수 있음), 종료 GAP 확정 함수와 009 기기 보조값 저장소가 생긴다.

---

## Phase 3: User Story 1 - 러닝을 끝내면 목표 페이스 유지 결과와 요약을 바로 본다 (Priority: P1) 🎯 MVP (S15P31E104-183)

**Goal**: 종료 직후 `gapSplits`를 확정하고 범위 안 시간 비율·구간 페이스 변동계수·통과·목표 거리 실측 기록·칼로리를 계산해 001 report 영역에 한 번 쓰고, 판정 줄·경로·요약·자리 블록을 FR-008 순서로 보여 준다.

**Independent Test**: `ReportGoldenSamples` 10개와 001 샘플을 넣어 비율·변동계수·통과가 손계산 값과 같고(SC-002), 결과 화면 블록이 screen-slots 순서대로 보이면 통과. 006 없이 검증한다.

### Tests for User Story 1

- [x] T017 [P] [US1] 표본 `G01`~`G10` 입력·손계산 기대값을 채우고, 비율·`splitPaceCv`를 소수 넷째 자리까지 비교하는 golden 테스트 작성(SC-002) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/ReportGoldenSampleTest.kt`)
- [x] T018 [P] [US1] 범위 안 시간 비율 테스트 작성: 판정 창 0이면 null, 화면 백분율 내림(0.6958 → 69%) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/InRangeRatioCalculatorTest.kt`)
- [x] T019 [P] [US1] 1km GAP 구간 변동계수 테스트 작성: 완주 구간만, 모표준편차 ÷ 평균, 2개 미만 null, 고름 정도 4%·8% 경계 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/SplitPaceVariationTest.kt`)
- [x] T020 [P] [US1] 목표 거리 실측 기록 테스트 작성: 두 점 사이 시간 선형 보간, 일시정지·멈춤 제외 이동 시간, 못 채우면 null, 측정 기록도 계산 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/TargetDistanceMeasurerTest.kt`)
- [x] T021 [P] [US1] MET 칼로리 테스트 작성: 2011 표 선형 보간, 6.4km/h 경계, 001 `NO_WEIGHT` 5km 30분 → MET 9.991·65kg·324.7kcal(±0.1)·`weightSource=DEFAULT`, 이동 시간 0이면 null (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/calorie/MetCalorieEstimatorTest.kt`)
- [x] T022 [P] [US1] 판정 엔진 테스트 작성: 일반 `ratio ≥ 0.70`, RECORD 기록 도전 실측 기록·목표 기록 조건(FR-035), 측정은 비율·통과 null(`NO_TARGET_PACE`), 짧은 기록(500m·3분)과 004 목표 달성 예외, 인터벌 통과는 007 빠른 구간 평균 달성률, `durationGoalAchieved` 복사, 같은 입력 같은 결과 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngineTest.kt`)
- [x] T023 [P] [US1] 서버 DEM 조회 테스트 작성: 001 `ApiIntegrationTest`(Testcontainers PostgreSQL 16, Docker 없으면 embedded) 위에서 저장소의 샘플 GeoTIFF 타일(`server/src/test/resources/elevation/`)로 쌍선형 보간, 타일 밖 점 null, 바다 점 null, 4,001개 400, 응답 `dataset`, 로그에 좌표 없음, `learnrun.elevation.tile-dir`가 설정되지 않았거나 빈 디렉터리면 503 `ELEVATION_UNAVAILABLE`(001 오류 형식) (`server/src/test/java/com/learnrun/elevation/ElevationLookupTest.java`)
- [x] T024 [P] [US1] `contracts/openapi.yaml`의 `lookupElevation` 계약 테스트 작성(200·400·503 응답 형식) (`server/src/test/java/com/learnrun/elevation/ElevationContractTest.java`)
- [x] T025 [P] [US1] 서버 report 일관성 검사 테스트 작성: 비율 0.69 + `passed=true`, RECORD 도전 실측 null + `passed=true`, 앞의 둘은 422 `INVALID_TRANSITION`(reason `REPORT_INCONSISTENT`), 확정 비율 변경 mutation은 001 계약대로 409 `INVALID_TRANSITION`(reason `REPORT_FINALIZED`)으로 거절 (`server/src/test/java/com/learnrun/run/report/ReportConsistencyValidatorTest.java`)
- [x] T026 [P] [US1] 종료 처리 순서 테스트 작성: "워치만" 수신 미완료면 report 미작성·004 `PENDING`, DEM 조회 → `FinalGapResolver` 결과를 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Gap(gapSplits, gapSource))`으로 한 번만 씀(`gapSource=DEM`, DEM 실패면 006 값 유지 `DEVICE`) → 008 `FatigueFinalizer.finish(runId)` 정확히 한 번 → `evaluate` → `supplementReport` 한 트랜잭션(001 1.1.0 `splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`을 채우고 deprecated `splitPaceVariationSecPerKm`는 null) → `StageRepository.finalizeJudgement`, 재열람에서는 실행하지 않고 DEM도 다시 조회하지 않음 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCaseTest.kt`)
- [x] T027 [P] [US1] Compose UI 테스트 작성: FR-008 블록 순서(판정 줄·`XP` 자리 → 경로 → 요약 → `INTERVAL` → `FATIGUE` → 고칠 점 → 추천 → `AI_FEEDBACK` → 체감 강도 → 축하·카드·자세히 보기), 점수·별 없음, "목표 페이스로 달린 시간 88% · 기준 70%", 케이던스 없음 "측정 안 됨", 판정 중 "판정 중"·"계산 중", 무효 측정은 이유·"다시 재기"만, 짧은 기록 "저장할까요?"(보관 / 버리기), hold가 풀린 뒤(프로세스 종료 후 다음 실행) 복원된 결과 화면에는 "저장할까요?"가 없음, 종료 영역이 이미 ack된 기록에서 "버리기"를 누르면 기록을 지우지 않고 "판정 없이 보관" 문구를 보임, "워치만" 짧은 기록은 결과 알림 진입에서 같은 질문이 보이고 "버리기"를 눌러도 "판정 없이 보관" 문구를 보임, 인터벌 기록의 판정 줄은 통과와 "빠른 구간 평균 달성률 82% · 기준 70%"만 보이고 "목표 페이스로 달린 시간"·구간 페이스 고르기가 없음, 경로 블록은 테스트 환경에서 `RouteCanvas`로 그려짐, 자리 모델이 비어도 순서 유지 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ResultScreenTest.kt`)
- [x] T028 [P] [US1] FR-002 Compose UI 테스트 작성: 판정 줄에 "구간 페이스 고르기" 지표가 "구간 페이스 차이 N%"와 고름 정도(고름 / 보통 / 들쭉날쭉)로 보이고, `G03_UNEVEN_SPLITS`(비율 0.96, 변동계수 0.0817)는 통과로 보이며 지표만 "들쭉날쭉", 완주 구간 2개 미만이면 지표 줄이 빠지고 0~100 점수로 바뀐 값이 없음, 인터벌 기록은 변동계수가 있어도 지표 줄이 없음 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/SplitEvennessIndicatorTest.kt`)
- [x] T029 [P] [US1] 비교 대상 축하 테스트 작성: 011 `DistanceMilestone`의 `celebratedAt`이 null인 행만 종료 직후 한 번 축하하고 `markCelebrated` 호출, 재열람·이미 축하한 대상은 축하 없음 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/CelebrationTest.kt`)
- [x] T083 [P] [US1] 경로 지도 선택 테스트 작성: `KAKAO_MAP_ENABLED=false`면 키가 있어도 `RouteCanvas`, 앱 키 빈 문자열·SDK 초기화/인증 실패(`onMapError`)·지원하지 않는 ABI면 `RouteCanvas`, 키가 있고 초기화 성공이면 `KakaoRouteMap`, 지도 실패가 다른 블록 표시를 막지 않음, `RouteCanvas`가 출발·도착·`SIGNAL_LOST`·시각 차 10초 초과 끊김·"경로 없음"을 그림, 경로 좌표가 서버 API·로그로 나가지 않음 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/route/RouteMapSelectorTest.kt`, `android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/route/RouteCanvasTest.kt`)
- [x] T085 [P] [US1] 짧은 기록 전송 보류 테스트 작성(001 sync 쪽): `ShortRunPolicy`가 500m·3분 경계, 004 목표 달성(`completed=true`)·측정·`START_FAILED` 제외를 지킴, hold 행이 있으면 `SyncCoordinator`가 그 run의 `START`만 보내고 `TRACKING`·보충 묶음·`REPORT`·`JUDGEMENT`는 남김, "보관"·화면 이탈 해제 뒤 바로 전송, 프로세스 재시작 때 `ReleaseStaleUploadHolds`가 남은 hold를 모두 풀고 전송, "버리기"는 hold·보내지 않은 outbox·run 집계·`run_report_details`를 한 트랜잭션에 지우고 서버 요청 0건, 종료 tracking이 이미 ack된 기록은 버리기여도 지우지 않음, "버리기" 때 `SYNCING`인 outbox 행(전송 중인 `START` 등)은 지우지 않고 남김, 그 뒤 ack가 왔을 때 대상 outbox 행이나 run 행이 없으면 오류 없이 무시하고 sync가 실패·재시도로 빠지지 않음 (`android/core/data/src/test/kotlin/com/learnrun/core/data/report/UploadHoldRepositoryTest.kt`, `android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/ShortRunPolicyTest.kt`)
- [x] T086 [P] [US1] 006 종료 연동 테스트 작성: 짧은 기록을 `RunEngine.finish`로 끝내면 종료 tracking과 hold 행이 같은 트랜잭션에 쓰이고(중간에 sync가 돌아도 tracking 행이 나가지 않음), 저장 실패 후 `retryFinish`·`RunRecovery`로 확정한 경우도 같음, 004 목표를 채운 짧은 기록·측정·일반 길이 기록은 hold 없음, 006 기존 종료 테스트 결과는 그대로 (`android/feature/tracking/src/test/kotlin/com/learnrun/feature/tracking/engine/ShortRunHoldTest.kt`)
- [x] T030 [P] [US1] 화면 이동 테스트 작성: `FINISH`·`NOTIFICATION` 닫기 → 홈(뒤로 가기로 결과 재진입 없음), `RECORDS` → 011 상세, 측정 기록 → 003 결과 route (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ReportNavigationTest.kt`)

### Implementation for User Story 1

- [x] T092 [US1] AI 대기·완료 영역을 최대 2문장·각 60자와 반응 버튼 기준의 같은 높이로 그리고 좁은 화면·큰 글씨에서도 전환 전후 다음 항목 y 좌표가 유지되는지 검증한다. 실패·시간 초과는 접는다 (T043 변경) (S15P31E104-277)

- [x] T031 [P] [US1] 범위 안 시간 비율 계산기 구현. `MinutePaceSeries` 창을 쓰고 `inRangeMs`·`judgedMs`·`fastOutMs`·`slowOutMs`도 함께 반환 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/InRangeRatioCalculator.kt`)
- [x] T032 [P] [US1] 구간 페이스 변동계수 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/SplitPaceVariation.kt`)
- [x] T033 [P] [US1] 목표 거리 실측 기록 구현. 006과 같은 `DistanceAccumulator` 사용 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/TargetDistanceMeasurer.kt`)
- [x] T034 [P] [US1] 001 `CalorieEstimator` 구현체로 MET 칼로리 추정기 구현, `metVersion = met-1.0.0` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/calorie/MetCalorieEstimator.kt`)
- [x] T035 [US1] 001 `JudgementEngine` 구현체로 `ReportJudgementEngine.evaluate(start, tracking, fatigue, elevation, rules)` 구현. 고칠 점은 스토리 3 전까지 `report.fix.none` 기본값을 넣는 선택기 인터페이스로 받는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`)
- [x] T036 [P] [US1] `ReportResult`를 001 1.1.0 report 영역으로 옮기는 매퍼 구현: `splitPaceCv`, `improvement`, `gapSource`, `elevationProfile`을 채우고 deprecated `splitPaceVariationSecPerKm`는 null, 나머지 보조값은 `ReportDetail`로 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportRecordMapper.kt`)
- [x] T037 [P] [US1] 서버 DEM 타일 로더와 쌍선형 보간 구현. 임시 데이터셋 `copernicus-glo30`, 타일 경로는 설정값(`learnrun.elevation.tile-dir`), `local`·`test` profile은 샘플 타일을 가리킴, 타일 범위 밖·바다 점은 null, 타일 디렉터리가 설정되지 않았거나 비어 있으면 조회 불가 상태로 알림(T038이 503으로 바꿈). 한반도 전체 타일 적재는 Phase 9 T089 (`server/src/main/java/com/learnrun/elevation/DemTileStore.java`)
- [x] T038 [US1] `POST /elevation:lookup` 컨트롤러·서비스 구현. 4,000점 초과 400, 타일 디렉터리 미설정·빈 디렉터리면 503 `ELEVATION_UNAVAILABLE`(001 오류 형식, 코드는 009 openapi에 정의), 좌표 로그·저장 없음 (`server/src/main/java/com/learnrun/elevation/ElevationController.java`)
- [x] T039 [P] [US1] `ReportConsistencyValidator` 구현과 001 run sync의 report 영역 저장 경로에 연결 (`server/src/main/java/com/learnrun/run/report/ReportConsistencyValidator.java`)
- [x] T040 [US1] `ElevationRepository` 구현: 10m 간격 최대 4,000점 표본 추출, timeout 1.5초·재시도 없음, 503 `ELEVATION_UNAVAILABLE`을 포함한 실패와 값이 모두 null인 응답은 `Unavailable`, 결과를 따로 저장하지 않음 (`android/core/data/src/main/kotlin/com/learnrun/core/data/elevation/ElevationRepositoryImpl.kt`)
- [x] T041 [US1] 종료 처리 use case 구현: 013 수신 확인 → DEM 조회 → `FinalGapResolver` 결과를 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Gap(gapSplits, gapSource))`으로 한 번 쓰기(유일한 최종 writer) → 008 `FatigueFinalizer.finish(runId)` → `evaluate` → `ReportRecordMapper` → `supplementReport`(report·칼로리·실측 기록·`ReportDetail`·outbox 한 트랜잭션) → 004 `finalizeJudgement` (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCase.kt`)
- [x] T042 [P] [US1] 경로 지도 인터페이스와 fallback 구현: `RouteMapRenderer` 인터페이스와 지도 배경 없는 `RouteCanvas`(경로 선, 출발·도착 점, `segments`의 `SIGNAL_LOST`와 연속 점 시각 차 10초 초과를 끊긴 구간으로 표시, 경로 없음 문구). 앱 키가 없거나 SDK를 못 쓰는 환경(테스트·에뮬레이터·키 미설정)에서 쓴다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/RouteMapRenderer.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/RouteCanvas.kt`)
- [x] T084 [US1] 카카오맵 경로 지도 구현: `MapView`·`KakaoMap` 위에 RouteLine으로 경로 선, 끊긴 구간은 선을 나눠 다른 스타일, 출발·도착 라벨, 경로 경계 상자로 카메라 맞춤, `MapView` 생명주기 연결. 플래그(`KAKAO_MAP_ENABLED`)·키·초기화·ABI 조건으로 `RouteCanvas`와 고르는 `RouteMapSelector` 포함. 경로 좌표는 SDK 밖으로 보내지 않음. 완료 기준: 플래그가 꺼져 있으면 키가 있어도 `KakaoRouteMap`을 만들지 않고 `RouteCanvas`를 쓰며, release 빌드는 001 결정 전까지 플래그가 꺼진 상태로 나감 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/KakaoRouteMap.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/RouteMapSelector.kt`)
- [x] T087 [US1] 짧은 기록 전송 보류 구현(001 sync 쪽): `ShortRunPolicy.shouldHold`, Room `run_upload_holds` entity·DAO·migration과 `UploadHoldRepository`(`hold`·`release`·`discard`·`releaseAll`), `RunRepository.finish`에 `holdUpload` 인자(기본 false, 같은 트랜잭션에서 hold 행 작성), `SyncCoordinatorImpl`이 hold 중인 run의 `START` 외 행을 건너뜀, `LearnRunApplication` 시작 때 계정 DB를 연 뒤 `ReleaseStaleUploadHolds` 실행 후 sync 예약. 001 data-model 16절 outbox 삭제 규칙의 예외는 `discard` 하나뿐임을 주석으로 남김. `discard`는 `SYNCING`인 outbox 행을 건드리지 않고(`PENDING` 행만 지움), sync의 ack 처리는 대상 outbox 행이나 run 행이 없으면 오류 없이 무시하도록 고침. 서버에 남는 미종료 run 정리는 T090 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ShortRunPolicy.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/report/UploadHoldRepository.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt`)
- [x] T088 [US1] 006 종료 연동 구현: `RunEngine.persist`와 `RunRecovery`의 종료 저장에서 `ShortRunPolicy.shouldHold`로 `holdUpload`를 정해 `RunRepository.finish`에 넘김. 006 종료 흐름·결과 화면 이동은 바꾸지 않음 (`android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt`, `android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunRecovery.kt`)
- [x] T043 [P] [US1] 자리 렌더러 구현: `FATIGUE`(008 `FatigueSectionModel`), `INTERVAL`(007 `IntervalSectionModel`), `AI_FEEDBACK`(010 `AiFeedbackSlot` 4상태), `XP`(012 `XpBadge`). 모델이 null이면 블록을 그리지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/sections/`)
- [x] T044 [US1] `ResultViewModel`과 `ResultUiState` 구현: Room 관찰, 004 `judgement.status`별 통과 자리(기록 도전은 judgement, 그 외 report `passed`), 인터벌 판정 줄은 통과와 007 `IntervalSectionModel`의 "빠른 구간 평균 달성률 N% · 기준 70%"만(비율 줄·구간 페이스 고르기 없음), 구간 페이스 고르기 표시값, 짧은 기록 "저장할까요?"는 hold가 있거나 "워치만" 짧은 기록(`ShortRunPolicy` 조건을 채우고 결과 알림 `entry=NOTIFICATION`으로 들어온 경우)일 때만 묻고 hold가 풀린 뒤 복원된 화면에서는 묻지 않음(hold 여부는 캐시하지 않고 Room에서 다시 읽음), "보관"·응답 없이 화면 이탈(`onCleared`)이면 `UploadHoldRepository.release`, "버리기"면 `discard`(종료 영역이 이미 ack됐거나 "워치만" 기록이면 지우지 않고 "판정 없이 보관" 문구를 보임), 갱신된 자리만 다시 그림 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)
- [x] T045 [US1] `ResultScreen` 구현: FR-008 순서의 판정 줄(구간 페이스 고르기·`XP` 자리, 인터벌은 통과·빠른 구간 평균 달성률만)·경로(`RouteMapSelector`)·요약(측정 안 됨 처리)·자리 블록·고칠 점 자리·추천 자리·체감 강도 자리·축하·카드·"자세히 보기" 블록, 짧은 기록의 "저장할까요?"와 "판정 없이 보관" 문구, 무효 측정 화면, 측정 기록은 003 결과 흐름으로 넘김 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`)
- [x] T046 [US1] 비교 대상 축하 구현: 011 `DistanceMilestoneRepository.observeForRun`으로 `celebratedAt` null 행만 종료 직후 한 번 보이고 `markCelebrated`로 `MARK_CELEBRATED` sync. 009 전용 축하 API·테이블은 만들지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/CelebrationBanner.kt`)
- [x] T047 [US1] FR-037 닫기 동작 구현: `FINISH`·`NOTIFICATION`은 `popUpTo(stage)`, `RECORDS`는 `popBackStack()`, `ASSESSMENT`는 003 route (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/navigation/ReportNavigation.kt`)

- [x] T091 [US1] AI 미동의 상태를 감춤·피드백 없음과 구분하고 010의 기존 동의 안내를 결과 화면에 연결한다. 설정 열기는 앱의 개인정보·동의로 이동한다. 상태 매핑·반응 미생성·블록 순서·실제 설정 이동을 테스트한다 (T043·T045·T047 변경) (S15P31E104-276)
- [x] T093 [US1] 목표를 채운 뒤 계속 달린 기록은 `goalCompletedAt`까지의 경로로만 범위 안 시간 비율을 계산한다(006 FR-025, spec FR-003). 이후 구간이 비율을 바꾸지 않는지 판정 엔진 테스트로 확인한다 (T035 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`) (S15P31E104-301)
- [x] T108 [US1] 판정 변경(FR-001·FR-003): 처음 3분 제외, 3분 평균이 느린 쪽 경계+5초 안인 시간 70%, 5분 평균이 경계+30초를 넘으면 실패. 규칙 버전·서버 검증기·결과 문구를 맞추고 테스트·에뮬레이터로 확인 (T031·T035·T039·T044 변경) (S15P31E104-432)
- [x] T109 [US1] 판정 그래프(FR-041): 결과 화면 판정 줄 아래와 011 기록 상세에 3분 평균 페이스·목표 범위 띠·출발 구간·추세선과 한 줄 요약을 그린다. 판정과 같은 창 값을 쓰고 옛 규칙 기록은 1분 창으로 그린다. 테스트·에뮬레이터로 확인 (T044·T045 변경) (S15P31E104-434)
- [x] T110 [US1] 판정 그래프 보정(FR-041): 옛 규칙 기록은 범례를 "1분 평균 페이스"로 쓰고, 30초 미만 창(러닝 끝 몇 초 등)은 그래프 점에서 뺀다. 실제 기기 기록으로 확인 (T109 변경) (S15P31E104-435)
- [x] T111 [US1] 판정 통합(FR-003·FR-035): 기록 유지와 기록 도전을 같은 기준으로 판정한다. 통과는 목표 양 완료 + 페이스 조건 + 기록 줄이기면 목표 기록 이내. 규칙 버전 report-1.2.0, 결과 화면에 목표 양·목표 기록 미달 줄. 테스트·에뮬레이터로 확인 (T035·T044·T108 변경) (S15P31E104-441)
- [x] T112 [P] [US1] 고정 시간 안 거리 테스트를 쓴다(FR-042): 출발부터 이동 시간(직접 일시정지·멈춤 제외)이 고정 시간에 처음 닿은 시점까지의 거리를 두 점 사이 선형 보간으로 계산, 30분을 넘겨 32분에 끝내도 30분 시점 4.7km(AS16), 15분 이동·3분 멈춤·15분 이동이면 누적 이동 30분 시점 거리(AS17), 고정 시간에 못 닿으면 null(총 거리·평균 페이스로 추정하지 않음), 측정·늘리기가 아닌 run은 계산하지 않음 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/FixedTimeDistanceMeasurerTest.kt`) (S15P31E104-479)
- [x] T113 [P] [US1] 판정 엔진 여정별 테스트를 쓴다(FR-003·FR-034·FR-035·FR-043): 늘리기 통과 = 006 완료 + 비율 70%·깊이 가드 + 고정 시간 안 거리 ≥ `goalSnapshot.goal.distanceMeters`(AS15 4.5km < 4.6km 실패, AS16 통과, AS17 최대 연속 15분이라 실패), 고정 시간 안 거리가 비면 실패, 줄이기는 axis `DISTANCE` + journeyKind `REDUCE`에서 목표 거리 실측 기록·목표 기록 조건, 목표 거리 실측 기록은 거리 고정 측정에서도 계산, 버티기는 공통 조건만, journeyKind가 없는 1.6.0 전 `RECORD` run은 같은 결과, ruleVersion `report-1.3.0` (T022 변경) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngineTest.kt`) (S15P31E104-479)
- [x] T114 [P] [US1] 서버 report 일관성 테스트를 더한다(FR-042): 시작 조건 journeyKind `EXTEND`인데 `passed=true`이고 고정 시간 안 거리가 없거나 목표 거리보다 짧음, `fixedDurationMs`가 목표 `durationMs`와 다름, `EXTEND`가 아닌데 고정 시간 안 거리가 있음은 422 `INVALID_TRANSITION`(reason `REPORT_INCONSISTENT`), `REDUCE`는 목표 거리 실측 기록을 같은 방식으로 확인, journeyKind가 없는 이전 run은 기존 규칙, 확정 뒤 고정 시간 안 거리 변경은 409 `REPORT_FINALIZED` (T025 변경) (`server/src/test/java/com/learnrun/run/report/ReportConsistencyValidatorTest.java`) (S15P31E104-479)
- [x] T115 [P] [US1] 결과 화면 늘리기 여정 표시 테스트를 쓴다(FR-036·FR-043): 판정 줄 아래 "30분 안에 4.5km · 목표 4.6km", 목표 거리보다 짧아 실패면 그 이유 줄, 이동 시간이 고정 시간에 못 닿았으면 "고정 시간 미달", 판정 중이면 값 자리 "계산 중", 줄이기는 기존 목표 거리 기록 줄 그대로 (T027 변경) (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ResultScreenTest.kt`) (S15P31E104-479)
- [x] T116 [US1] `FixedTimeDistanceMeasurer`를 만든다. `TargetDistanceMeasurer`와 같은 이동 시간 계산(`DistanceAccumulator`, 일시정지·`STOPPED_EXCLUDED` 제외)을 쓴다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/FixedTimeDistanceMeasurer.kt`) (S15P31E104-479)
- [x] T117 [US1] 판정·저장을 여정 종류별로 바꾼다: `ReportJudgementEngine`이 시작 조건 journeyKind(없으면 저장된 축)로 늘리기 FR-043·줄이기 FR-035 조건을 고르고 목표 거리 실측 기록을 거리 고정(줄이기·거리 고정 측정)에서 계산, `ReportResult`·`ReportRecordMapper`에 `fixedTimeDistanceMeasurement`, 종료 처리 `supplementReport` 한 트랜잭션에 함께 저장, 규칙 버전 `report-1.3.0`. 001 T216·T218 뒤에 한다 (T035·T036·T041·T111 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportModels.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportRecordMapper.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/report/FinalReportWriterImpl.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/usecase/FinalizeRunResultUseCase.kt`, `shared/rules/report-rules.json`) (S15P31E104-479)
- [x] T118 [US1] 서버 `ReportConsistencyValidator`가 시작 조건 journeyKind로 늘리기·줄이기 조건을 맞춰 보게 하고 `ReportRulesParityTest`의 규칙 버전을 맞춘다 (T039 변경) (`server/src/main/java/com/learnrun/run/report/ReportConsistencyValidator.java`) (S15P31E104-479)
- [x] T119 [US1] 결과 화면에 고정 시간 안 거리 줄("N분 안에 Xkm · 목표 Ykm", "계산 중", "고정 시간 미달")과 실패 이유 줄을 붙인다 (T044·T045 변경) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultUiState.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`, `android/feature/report/src/main/res/values/strings.xml`) (S15P31E104-479)
- [x] T124 [US1] 줄이기 여정(1.6.0 전 `RECORD` 포함)은 기록 유지·기록 도전 모두 목표 기록을 `challengeGoal`이 아니라 그 러닝 목표(`goalSnapshot.goal.targetTimeMs`)에서 읽게 한다. 엔진의 기록 도전 `challengeGoal` 우선 분기를 없애고, `report-1.3.0` 전 규칙 버전으로 저장된 report는 재열람·동기화 수신에서 다시 판정하지 않는다는 것을 테스트로 고정한다 (FR-035) (T113·T117 보완) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`, `android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngineTest.kt`) (S15P31E104-479)
- [x] T125 [US1] 서버 `ReportConsistencyValidator`가 `REDUCE`(1.6.0 전 `RECORD` 포함)에서 기록 도전만이 아니라 기록 유지도 검사하고, 목표 기록을 `start.challengeGoal` 대신 `goalSnapshot.goal`에서 읽게 한다. 기록 유지 불일치 report가 422가 되는 케이스를 테스트에 더한다 (FR-035) (T114·T118 보완) (`server/src/main/java/com/learnrun/run/report/ReportConsistencyValidator.java`, `server/src/test/java/com/learnrun/run/report/ReportConsistencyValidatorTest.java`) (S15P31E104-479)
- [x] T126 [US1] 고정 시간 안 거리 계산 시점을 종료 처리 순서 테스트로 고정한다. "워치만" 기록은 013 수신 완료 뒤에만 계산하고, 결과·상세 재열람(011·알림)이나 다른 기기에서 run을 받을 때는 `FixedTimeDistanceMeasurer`를 부르지 않고 저장값만 읽는다 (FR-042) (T117 보완) (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCaseTest.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/usecase/FinalizeRunResultUseCase.kt`) (S15P31E104-479)
- [x] T127 [US1] 결과 화면의 줄이기 판별을 `Axis.RECORD` 대신 시작 조건 `journeyKind`(없으면 저장된 축, 1.6.0 전 `RECORD`)로 바꿔 거리 고정 줄이기(axis `DISTANCE`) 기록에도 목표 거리 기록 줄을 보이고, 시간 고정 목표 달성 줄은 늘리기·버티기 여정(1.6.0 전 `DURATION`)에서만 보인다. ViewModel·Compose UI 테스트를 더한다 (FR-007, FR-036) (T115·T119 보완) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultUiState.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultParts.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/ResultViewModelTest.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/StageGoalRowsTest.kt`) (S15P31E104-479)

- [x] T140 [US1] 워밍업 3분 미만 기록 미저장(FR-006, 2026-11-06): `ShortRunPolicy.shouldDiscard`로 이동 시간이 008 `warmupExcludeMs` 미만이면 006 종료 저장 직후 `UploadHoldRepository.discard`로 지우고, `ActiveRunSessionHolder.discardedRun`으로 결과 화면 대신 홈으로 보내 "3분 미만 러닝은 저장하지 않아요"를 띄운다. 거리만 짧은 기록은 그대로 묻는다 (T086 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ShortRunPolicy.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngine.kt, android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/RunEngineFactory.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-487)

### 완료 후 늘리기 거리·실패 이유 변경 (2026-11-09, C3)

(2026-11-16 취소, S15P31E104-622) spec FR-042·FR-043의 2026-11-16 개정으로 경사 보정 거리·0.99 여유·`paceCollapsed` 저장을 폐기해 아래 T131~T138은 하지 않는다. 앱 판정과 서버 검사는 이미 실제 거리 ≥ 목표 거리다.

001 계약 1.7.0 뒤에 테스트(T131~T134)를 먼저 쓰고, GAP 거리 계산(T135) → 판정·저장(T136) → 서버 검사(T137) → 화면(T138) 순서로 구현한다. 완료된 T112~T127은 당시 구현 이력으로 남긴다.

- [ ] T131 [US1] 판정 엔진 테스트: 목표 × 0.99 경계(5km 목표에 4.95km 통과·바로 아래 실패, 4.97km 통과), 판정 거리 = gapDistanceMeters ?: distanceMeters, 경사 보정 통과, 기록 유지·도전 같은 기준, paceCollapsed true·false·미판정 null 저장, 줄이기·버티기 회귀와 report-1.4.0을 확인한다 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngineTest.kt`) (T113 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T132 [US1] FixedTimeDistanceMeasurer 테스트: 같은 이동 시간 구간의 실제·GAP 거리와 끝점 보간, 일시정지·멈춤 제외, 32분 종료여도 30분까지만 계산, DEM → 기기 고도 → 없음(null), 재열람·다른 기기 수신에서 재계산하지 않음을 확인한다 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/FixedTimeDistanceMeasurerTest.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCaseTest.kt`) (T112·T126 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T133 [US1] 서버 일관성 테스트: report-1.4.0의 EXTEND 통과는 판정 거리 ≥ 목표 × 0.99, GAP null이면 실제 거리, paceCollapsed=true이면 passed=false, gapDistanceMeters 음수 거절·0 허용, 이전 버전은 예전 규칙으로 검사하며 재판정하지 않음을 확인한다. ReportRulesParityTest에 버전·0.99 일치를 고정한다 (`server/src/test/java/com/learnrun/run/report/ReportConsistencyValidatorTest.java`, `server/src/test/java/com/learnrun/run/report/ReportRulesParityTest.java`) (T114·T118 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T134 [US1] 결과 화면 테스트: 실패 이유 미완료 → 처짐 → 범위 70% 미달 → 거리 부족 또는 목표 기록 미달, 처짐·거리 부족 동시 실패, 이유와 무관한 거리·기록 줄, 경사 반영 거리, 거리만 부족한 문구, paceCollapsed 저장값 우선과 1.7.0 전 null의 기존 소거법을 확인한다 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/ResultViewModelTest.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/StageGoalRowsTest.kt`, `android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ResultScreenTest.kt`) (T115·T127 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T135 [US1] FixedTimeDistanceMeasurer가 페이스 판정과 같은 FinalGap의 점 사이 GAP 거리로 같은 구간의 gapDistanceMeters를 계산하게 한다. 고도 자료가 없으면 null이며 고정 시간 끝점까지 보간한다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/FixedTimeDistanceMeasurer.kt`) (T116 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T136 [US1] 판정 엔진을 목표 거리 × 0.99와 판정 거리 기준으로 바꾸고 paceCollapsed를 true·false·미판정 null로 남긴다. ReportResult·ReportRecordMapper·종료 저장 경로에 두 선택 필드를 전달해 한 트랜잭션으로 저장하고 공통 규칙 버전을 report-1.4.0으로 올린다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportModels.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportRecordMapper.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/report/FinalReportWriterImpl.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/usecase/FinalizeRunResultUseCase.kt`, `shared/rules/report-rules.json`) (T117 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T137 [US1] 서버 ReportConsistencyValidator에 report-1.4.0의 판정 거리 ≥ 목표 × 0.99 조건·처짐 결과·GAP 거리 0 이상 검사를 넣고 ReportRulesParityTest의 버전·거리 여유를 공통 규칙과 맞춘다. 이전 report는 해당 버전의 검사 규칙을 유지한다 (`server/src/main/java/com/learnrun/run/report/ReportConsistencyValidator.java`, `server/src/test/java/com/learnrun/run/report/ReportRulesParityTest.java`) (T118·T125 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)
- [ ] T138 [US1] 결과 화면이 저장된 paceCollapsed를 읽고 1.7.0 전 null만 기존 소거법으로 처리하게 한다. 실패 이유 우선순위를 적용하고 실제 거리·목표 기록 줄을 항상 보이며 판정 거리가 실제 거리와 다르면 경사 반영 거리를 함께 표시한다. 거리만 부족하면 원래 목표와 판정 거리의 차이로 이유를 표시한다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultUiState.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultParts.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`, `android/feature/report/src/main/res/values/strings.xml`) (T119·T127 변경) (S15P31E104-504) (2026-11-16 취소, S15P31E104-622)

**Checkpoint**: 샘플 기록으로 판정 값이 손계산과 일치하고 결과 화면 블록이 순서대로 보인다. 확정 `gapSplits`가 한 번만 쓰이고 004가 `passed`를 읽을 수 있다. 경로 지도는 카카오맵 플래그가 꺼져 있거나 키가 없으면 `RouteCanvas`로 그려지고, 짧은 기록은 사용자가 답할 때까지 서버로 나가지 않는다. DEM은 로컬 서버·Testcontainers로 확인한다.

---

## Phase 4: User Story 2 - 얼마나 힘들었는지 토끼 표정으로 남긴다 (Priority: P1) (S15P31E104-184)

**Goal**: 결과 화면에서 체감 강도 1~5를 받아 001 `perceivedExertion`에 저장한다.

**Independent Test**: 결과 화면에서 표정을 고르면 1~5가 저장되고, 고르지 않고 나가면 null로 저장되면 통과.

### Tests for User Story 2

- [x] T048 [P] [US2] Compose UI 테스트 작성: "힘들어요" → 4 저장·강조, 다른 표정으로 변경, 고르지 않고 닫기 → null, 무효 측정은 블록 없음 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/PerceivedExertionTest.kt`)
- [x] T049 [P] [US2] 체감 강도 저장 use case 테스트 작성: `supplementReport`로 `perceivedExertion`만 바꾸고 확정 값(비율·통과·실측 기록·칼로리)은 그대로, 011 상세 진입에서도 같은 use case 사용 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/UpdatePerceivedExertionUseCaseTest.kt`)

### Implementation for User Story 2

- [x] T050 [P] [US2] 체감 강도 저장 use case 구현. 011이 쓰도록 공개 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/UpdatePerceivedExertionUseCase.kt`)
- [x] T051 [P] [US2] 토끼 표정 5단계(거뜬해요·괜찮아요·적당해요·힘들어요·한계예요) 선택 컴포넌트 구현 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/PerceivedExertionPicker.kt`)
- [x] T052 [US2] `ResultScreen`·`ResultViewModel`에 체감 강도 블록 연결, 선택할 때마다 저장 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)

**Checkpoint**: 체감 강도가 기록에 남고 008(민감 기준)·011이 읽을 수 있다. 추천 재계산(US2-4)은 다음 phase에서 연결한다.

---

## Phase 5: User Story 3 - 다음에 고칠 점 하나와 다음 러닝 추천을 받는다 (Priority: P1) (S15P31E104-185)

**Goal**: 고칠 점을 정확히 하나 고르고, 기록 유지·기록 도전·제안 없음 추천과 "알겠어요" 응답을 저장한다.

**Independent Test**: 피로 신호·비율·체감 강도·체크인 조합 샘플로 고칠 점 문구와 추천 종류가 quickstart US3 표대로 나오면 통과.

### Tests for User Story 3

- [x] T053 [P] [US3] 고칠 점 선택 테스트 작성: 008 `ImprovementHint` → 변동계수 ≥ 0.08 → 범위 밖 시간 10% 이상이면 빠름·느림 중 긴 쪽 → 해당 없으면 `report.fix.none` 기본 문구, 모든 표본에서 정확히 1개(SC-003) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/ImprovementSelectorTest.kt`)
- [x] T054 [P] [US3] 추천 정책 테스트 작성: `CHALLENGE`·비율 ≥ 0.95·억제 없음일 때만 `CHALLENGE`, 억제 사유 `FATIGUE_SIGNAL`·`RPE_HIGH`·`CHECKIN_FATIGUE_HIGH`·`BELOW_THRESHOLD`·`NOT_CHALLENGE`, 측정 `NONE`, 억제 조건 하나라도 있으면 `CHALLENGE` 0건(SC-004) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicyTest.kt`)
- [x] T055 [P] [US3] Compose UI 테스트 작성: 고칠 점 하나, 추천 문구와 "알겠어요" 버튼 하나, 체감 4~5 선택 시 추천이 `MAINTENANCE`로 바뀜, 닫을 때 `recommendationClosedAt` 확정, 004 예약 생성 0건 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/RecommendationTest.kt`)

### Implementation for User Story 3

- [x] T056 [P] [US3] `report.fix.variation`·`report.fix.fast`·`report.fix.slow`·`report.fix.none`과 추천 문구를 코치 규칙 원본에 추가 (`shared/coach/coach-rules.json`)
- [x] T057 [P] [US3] 고칠 점 선택기 구현하고 `ReportJudgementEngine`의 기본 선택기를 대체 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/ImprovementSelector.kt`)
- [x] T058 [P] [US3] 추천 정책 구현. 008 신호는 저장된 `fatigueSignals`(또는 `FatigueSignalSource.observe`의 `hasFatigueOrOverload`)로 판단 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicy.kt`)
- [x] T059 [US3] `ResultViewModel`에 고칠 점·추천 블록 연결: 체감 강도를 고를 때 추천 재계산, "알겠어요" → `userChoice=ACKNOWLEDGED`·`chosenAt`, 화면 이탈 때 `recommendationClosedAt` 확정 후 재계산 중단, 004에 아무것도 넘기지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)
- [x] T060 [US3] 010이 읽는 `ReportForFeedback` 매퍼 구현(`inRangeTimeRatio`, `passed`, `improvement.kind`·`phraseKey`·`numbers`, `recommendation.kind`·`reason`) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/ReportForFeedback.kt`)
- [x] T120 [P] [US3] 결과 수준 안내 정책 테스트를 쓴다(FR-044, AS8~10): 004 `ResultLevelGuide`가 `CAN_CLEAR_HIGHER`면 `levelGuidance{CAN_CLEAR_HIGHER, stageNumber}`·`kind=CHALLENGE`·`reason=null`(기록 유지도 범위 판정만 통과하면), `TRY_AGAIN`은 기록 도전 실패에만 쓰고 stageNumber null, 피로 신호·체감 강도 4~5·체크인 피로 4~5 중 하나라도 있으면 안내 null이고 `MAINTENANCE`, `NONE`이면 FR-019·FR-020 그대로, stageNumber는 같은 여정 안 번호이고 현재(승급했으면 새 현재)보다 큼, `ReportDetail.levelBasis`는 004 `basisValue` 복사 (T054 변경) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicyTest.kt`) (S15P31E104-480)
- [x] T121 [P] [US3] 결과 수준 안내 UI 테스트를 쓴다(FR-044): 추천 자리에 "오늘 기록이면 7단계도 깰 수 있어요"·"다시 도전해 볼까요?"가 버튼 없이 보이고 FR-019·FR-020 추천 문구는 없음, 체감 강도 5를 고르면 기록 유지 추천으로 바뀜, 화면을 닫은 뒤에는 다시 계산하지 않음, 004 예약 생성 0건 (T055 변경) (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/RecommendationTest.kt`) (S15P31E104-480)
- [x] T122 [US3] `RecommendationPolicy`에 결과 수준 안내를 더하고 `ReportDetail.levelBasis`를 저장한다. `run_report_details` 열은 001 T218과 같은 Room version에 넣는다 (T058 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicy.kt`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportModels.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/report/RunReportDetailEntity.kt`, `android/core/data/src/main/kotlin/com/learnrun/core/data/report/ReportDetailRepositoryImpl.kt`) (S15P31E104-480)
- [x] T123 [US3] 결과 화면이 004 `ResultLevelRule.evaluate(ladder, state, run)` 결과로 추천을 계산해 안내 문구를 보이고, 체감 강도를 바꾸면 `recommendationClosedAt` 전까지 다시 계산한다. 004 `ResultLevelRule` 뒤에 한다 (T059 변경) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/usecase/RecommendationUpdates.kt`). 안내 문구는 strings.xml이 아니라 T129의 `ReportPhrases`에서 읽는다 (S15P31E104-480)
- [x] T128 [US3] 종료 처리에서도 결과 수준 안내를 저장한다. 004 `finalizeJudgement`(종료 처리 6단계) 뒤에 004 `ResultLevelRule.evaluate`를 불러 억제 조건을 거친 `levelGuidance`·`levelBasis`를 report에 보충해, 결과 화면을 열지 않아도 남게 한다. 판정이 `PENDING`이면 비워 두고, 009는 스테이지 목표와 비교해 수준을 다시 계산하지 않는다([contracts/result-values.md](contracts/result-values.md) 7단계). 종료 처리 순서 테스트에 더한다 (FR-044) (T041·T122 보완) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/usecase/FinalizeRunResultUseCase.kt`, `android/feature/report/src/test/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCaseTest.kt`) (S15P31E104-480)
- [x] T129 [US3] 결과 수준 안내 문구("오늘 기록이면 N단계도 깰 수 있어요", "다시 도전해 볼까요?")를 기존 추천 문구처럼 코치 규칙 원본과 `ReportPhrases`에 두고 `checkCoachPhrases` 검사를 받게 한다. "N단계"는 FR-044가 정한 예외라 용어 검사에 걸리면 예외로 둔다 (FR-044, FR-008) (T056·T123 보완) (`shared/coach/coach-rules.json`, `android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/ReportPhrases.kt`, `android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/ReportPhrasesTest.kt`) (S15P31E104-480)
- [x] T130 [US3] `ReportForFeedback`이 결과 수준 안내가 있는 report를 `recommendation.kind=CHALLENGE`·`reason=null`로 넘겨 010이 따로 읽지 않아도 다음 행동이 어긋나지 않는지 테스트로 확인한다 (FR-044, SC-004) (T060 보완) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/ReportForFeedbackTest.kt`) (S15P31E104-480)

**Checkpoint**: P1 범위(스토리 1~3) 완성. 결과 화면에서 판정·요약·고칠 점·추천·체감 강도가 모두 동작한다.

---

## Phase 6: User Story 4 - 달린 뒤 지표 그래프로 흐름을 본다 (Priority: P2) (S15P31E104-186)

**Goal**: 페이스·GAP·케이던스·고도·심박을 같은 시간축의 작은 차트로 쌓고 공유 커서와 배경 띠를 그린다. 011이 만든 `LineChart` 기본형을 확장하고, 011 상세도 같은 컴포넌트를 쓴다.

**Independent Test**: 1시간·2시간 샘플로 지표별 차트가 같은 시간축으로 쌓이고, 커서 값이 원본 값이며, 띠 시작·끝이 기록 구간과 일치하면 통과.

### Tests for User Story 4

- [x] T061 [P] [US4] 차트 시리즈 테스트 작성: 페이스 10초 이동 평균, LTTB 지표당 600점 이하, 커서 값은 원본에서 이진 탐색, 신뢰 심박만, 값 없는 구간 `gaps`(`SIGNAL_LOST`·`APP_GAP` 포함), 띠 `FIRST_KM`·`AFTER_FATIGUE`·`PAUSE`(`pauses`+`STOPPED_EXCLUDED`)·`HEADWIND`(`segments`)·`FAST`·`RECOVERY`·`TARGET_RANGE` 시작·끝이 기록 값과 100% 일치(SC-007) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/chart/ChartSeriesBuilderTest.kt`)
- [x] T062 [P] [US4] FR-027 시각 맞춤 테스트 작성: 워치 시각이 휴대폰보다 3초 빠른 기록(013이 휴대폰 기준으로 보정해 저장)에서 심박 점이 경로 점과 같은 시간축에 ±2초 안으로 놓이고 009가 두 번 보정하지 않음, "워치만" 기록은 워치 경로 점 시각을 축으로 씀, 나중에 채운 심박도 같은 축에 들어감 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/chart/ChartTimeAlignmentTest.kt`)
- [x] T063 [P] [US4] Compose UI 테스트 작성: 지표별 차트 세로 쌓기·한 차트에 단위 다른 선 없음, 20분 지점 탭 → 커서와 모든 지표 값, 인터벌 띠 추가, 맞바람 띠 표시, 고도 없음 "없음", 심박 backfill 뒤 빈 구간 채워짐 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/MetricDetailScreenTest.kt`)

### Implementation for User Story 4

- [x] T064 [US4] `ChartSeriesBuilder.build(run, elevationProfile, fatigue, intervals)` 구현. 띠는 `pauses`·`segments`·`intervals`·`fatigueSignals`에서, 심박 시각은 저장값 그대로 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/chart/ChartSeriesBuilder.kt`)
- [x] T065 [P] [US4] 011이 Foundational에서 만든 `LineChart` 기본형을 재사용하고 009에 필요한 옵션만 확장: 외부에서 주는 커서 시각, 시간 구간 배경 띠, y 범위 띠. `BarChart`는 바꾸지 않는다. 011 담당과 API를 맞춘다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/LineChart.kt`)
- [x] T066 [US4] 쌓인 차트와 공유 커서 구현: 확장한 `LineChart`를 지표별로 쌓고 지표별 y축, 누르기·끌기 위치를 `cursorAt` 하나로 공유, 선 `Path`는 데이터 변경 때만 생성, 커서는 `drawWithContent` 위 레이어만 다시 그림 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/SyncedMetricCharts.kt`)
- [x] T067 [US4] "자세히 보기" 지표 그래프 화면 구현과 결과 화면·011 상세 진입 연결, Room 갱신 시 늦게 온 심박 구간만 다시 그림 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/charts/MetricDetailScreen.kt`)

- [x] T094 [US4] 측정 공백 점선·일시정지 구분과 부드러운 곡선을 구현하고 경계·커서·심박 보충을 테스트 및 에뮬레이터로 확인한다 (`android/core/designsystem/`, `android/feature/report/`) (T064·T065·T066·T067 변경) (S15P31E104-386)

- [x] T095 [US4] 페이스 표시 평균을 5초로 줄여 짧은 변화를 보존하고 1초 간격의 가속·감속 비교 표본을 추가해 검증한다 (`shared/rules/report-rules.json`, `android/core/domain/`, `android/app/src/debug/`) (T064·T094 변경) (S15P31E104-388)

- [x] T096 [US4] 가상 비교 표본의 빠른 잔진동과 뾰족한 변화를 줄여 고도 수준의 둥근 굴곡으로 맞추되 1초 간격 샘플은 유지한다 (`android/app/src/debug/kotlin/com/learnrun/app/debug/RealScreenReport.kt`) (T095 변경) (S15P31E104-389)

- [x] T097 [US4] 실제 기록 표시선에 구간별 시간 가중 보정을 적용하고 원본·커서·공백 경계를 검증한다. 동일 실제 기록 전후 캡처와 데이터 처리 근거를 MR에 첨부한다 (`android/core/domain/`, `android/feature/report/`) (T094 변경) (S15P31E104-390)

- [x] T098 [US4] 결과 그래프 계산에 실시간 LocationFilter를 재사용해 정확도 불량·위치 점프를 제외하고 정지·신호 경계를 보존한다. 같은 입력의 실시간 채택 거리와 비교하고 MR !362에 원인·수정·검증을 기록한다 (`android/core/domain/`) (T064·T097 변경) (S15P31E104-391)

- [x] T099 [US4] 시작 저속 구간에 눌린 페이스·GAP의 주요 변화 축 확대와 전체 범위 전환·범위 밖 안내를 구현하고 실제 기록 전후를 검증한다 (`android/feature/report/`) (T067·T097 변경) (S15P31E104-392)

- [x] T100 [US4] 짧은 측정 공백의 점선을 강화하고 처음 1km·목표 페이스의 연한 파란 배경을 제거하며 실제 상태 띠의 카드 범례를 제공한다 (`android/core/designsystem/`, `android/feature/report/`) (T094·T067 변경) (S15P31E104-393)

- [x] T101 [US4] 페이스·GAP의 y축 범위를 유지하고 작은 값이 위에 오도록 표시 방향만 반전한다. 지표·곡선·배경·점선·커서와 다른 지표 축은 유지한다 (`android/core/designsystem/`, `android/feature/report/`) (T099·T100 변경) (S15P31E104-394)

- [x] T102 [US4] 5분·10분 스위치·공통 시간 이동·선택형 끊김 안내를 실제 앱에 적용한다. 원본·곡선·세로축을 유지하고 긴 기록·제스처·에뮬레이터를 검증해 MR !362에 기록한다 (T066·T067·T099·T100 변경) (S15P31E104-397)

- [x] T103 [US4] 선택형 측정 끊김·정지 안내를 앱의 작은 흰 카드·상태 아이콘·타이포·간격으로 다듬고 좁은 화면·큰 글씨·닫기·차트 위치를 검증해 MR !362에 비교 캡처를 남긴다 (T102 변경) (S15P31E104-399)

- [x] T104 [US4] 측정 끊김·정지 안내를 끊김 시점과 무관하게 선택한 그래프 중앙에 고정하고 위치·닫기·큰 글씨를 검증해 MR !362에 반영한다 (T103 변경) (S15P31E104-400)

- [x] T105 [US4] 지표 선이 축 바깥으로 미세하게 새는 영역을 제한하고 곡선·점선·축·원본은 유지하며 픽셀 테스트와 실제 앱으로 검증한다 (T065·T100 변경) (S15P31E104-402)

- [x] T106 [US4] 점선 연결 가능 여부와 안내 문구를 일치시키고 시작·끝·정지 인접 공백을 구분해 매핑·문구 회귀 테스트와 실제 앱 빌드로 검증한다 (T103 변경) (S15P31E104-404)

- [x] T139 [US4] 페이스·GAP 표시선 보정 폭을 넓혀 1분 안쪽 GPS 흔들림을 줄이고, 세로축 눈금을 30초·1분 단위로 맞춘다. 원본·커서·다른 지표 선과 축은 유지하고 같은 실제 기록의 전후 캡처로 비교한다 (`android/core/domain/`, `android/feature/report/`) (T097·T099 변경) (S15P31E104-517)

**Checkpoint**: 결과 화면과 011 상세에서 같은 그래프가 열린다.

---

**011 대기 (2026-10-22)**: T063·T065~T067 차트 화면은 011 Foundational의 `LineChart` 기본형이 dev에 들어온 뒤 한다. 그 전에는 그래프 데이터(T061·T062·T064)만 머지하고 이 phase 이슈는 진행 중으로 둔다. 2026-10-27 011 `LineChart`가 dev에 들어와 T063·T065~T067을 구현했다. Figma 238:2는 권한 오류로 열지 못해 spec과 토큰으로 그렸다(`docs/design/screens.md`).

## Phase 7: User Story 5 - 오늘의 한 장을 카드로 만들어 공유한다 (Priority: P3) (S15P31E104-187)

**Goal**: 사진 카드나 자동 카드를 만들어 공유 시트로 보내고 011 앨범에 넣는다.

**Independent Test**: 사진을 골라 카드 미리보기 → 공유 시트가 3번 탭 안에 열리고, 사진 없이 나가면 `AUTO` 카드가 저장되면 통과.

### Tests for User Story 5

- [x] T068 [P] [US5] 카드 내용 테스트 작성: 스테이지·달린 시간·"목표 페이스로 달린 시간 N%"(내림, 비율 null이면 줄 생략)·선택한 비교 문구만, 좌표·경로·닉네임 없음(SC-008) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/card/CardContentBuilderTest.kt`)
- [x] T069 [P] [US5] Compose UI·계측 테스트 작성: "오늘의 한 장" → 사진 선택 → 공유 3번 탭 이내, 비교 문구 켜기, 결과 PNG에 EXIF·좌표 문자열 없음, 선택기 취소 → 자동 카드만, 사진 없이 닫기 → `AUTO` 저장 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/RecordCardTest.kt`)

### Implementation for User Story 5

- [x] T070 [P] [US5] `record_cards` Room entity·DAO와 `RecordCardRepository` 작성, 기록당 `AUTO`·`PHOTO` 각 1개(새로 만들면 교체), 001 Room DB 등록과 migration 추가. 서버 동기화 없음 (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/RecordCardEntity.kt`)
- [x] T071 [P] [US5] 카드 내용 builder 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/card/CardContentBuilder.kt`)
- [x] T072 [US5] 카드 렌더러 구현: 미리보기 composable을 `rememberGraphicsLayer()`로 기록해 1080×1350 PNG 저장(사진은 Bitmap으로 다시 그려 EXIF 제거), 자동 카드는 디자인 시스템 배경 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/CardRenderer.kt`)
- [x] T073 [US5] 카드 화면 구현: `PickVisualMedia(ImageOnly)` 사진 선택·취소 처리, 011 `DistanceMilestoneRepository.phrasesFor` 비교 문구 켜기·끄기, 미리보기 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/RecordCardScreen.kt`)
- [x] T074 [US5] 공유 실행 구현: `FileProvider` URI로 `ACTION_SEND` + `Intent.createChooser`, `sharedAt` 갱신, manifest에 `FileProvider` 등록 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/ShareLauncher.kt`)
- [x] T075 [US5] 결과 화면 이탈 때 사진 카드가 없으면 `AUTO` 카드를 만들어 저장하도록 `ResultViewModel`에 연결 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)

- [x] T141 [US5] "인증하기"·"오늘의 한 장"이 시스템 카메라(`TakePicture`)를 먼저 열고, 자동 카드 미리보기와 카드 시트에 "앨범에서 고르기"·카드 시트에 "다시 찍기"를 둔다. 찍은 사진은 캐시에만 두고 카메라 앱이 없으면 앨범을 연다. 카메라·앨범 취소·실패 처리와 화면 테스트로 확인한다 (`android/feature/report/`) (T073 변경) (S15P31E104-522)

**Checkpoint**: 모든 User Story가 각자 동작한다.

---

## Phase 8: Polish & Cross-Cutting Concerns (S15P31E104-188)

**Purpose**: 성능 검증, 문구 검사, 다른 spec과 실제 연동, 검증 결과 기록. 실서버가 있어야 하는 DEM 확인은 Phase 9로 뺐다.

- [x] T076 [P] 결과 화면 문구 전체(판정 줄·구간 페이스 고르기·고칠 점·추천·카드·"측정 안 됨"·"판정 중"·짧은 기록 "저장할까요?"·"판정 없이 보관")를 001 `CoachPhraseRuleChecker`로 검사하는 테스트 작성 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/ReportPhraseRuleTest.kt`)
- [x] T077 [P] Macrobenchmark `finishToResult`(종료 → 판정 줄·경로·요약·고칠 점 3초 이내, DEM 1.4초 지연 fake, 중앙값·P90)와 `dragCursor`(2시간 기록 커서 드래그 프레임 드롭 0) 작성 (`android/benchmark/src/main/kotlin/com/learnrun/benchmark/ReportBenchmark.kt`)
- [x] T078 SC-001 "워치만" 경로 Macrobenchmark `watchOnlyToResult` 추가: 013 수신 완료 fake → 결과 알림(`NOTIFICATION`) 진입 → 판정 줄·경로·요약·고칠 점 3초 이내(DEM 1.4초 지연, 중앙값·P90) (`android/benchmark/src/main/kotlin/com/learnrun/benchmark/ReportBenchmark.kt`) 코드는 작성, 실기기 측정 2026-10-30(verification.md). 판정 줄까지의 앱 측정값(`timeToFullDisplay`)으로 닫았다. `ReportBenchmark` 단언은 UiAutomator 시간 초과로 아직 실패하고, 경로·요약·고칠 점까지 3초는 따로 재지 않았다
- [x] T079 008 실제 `FatigueFinalizer`·`FatigueSectionMapper`, 007 `IntervalSectionModel`, 010 `FeedbackRepository.observe`, 012 `XpBadge`를 fake 대신 연결하는 통합 테스트 작성. 종료 처리에서 `FatigueFinalizer.finish`가 GAP 확정 뒤 한 번 불리는지 포함 (`android/app/src/testDebug/kotlin/com/learnrun/app/report/ReportSlotsIntegrationTest.kt`. feature 모듈끼리 서로 참조할 수 없어 app 모듈 테스트에 둔다)
- [x] T080 004 `StageRepository.finalizeJudgement`·`judgement.status`와 실제 연동해 기록 도전 통과 → 승급, 추천 응답으로 예약이 생기지 않음(SC-004)을 확인하는 통합 테스트 작성 (`android/core/data/src/test/kotlin/com/learnrun/core/data/report/StageJudgementIntegrationTest.kt`)
- [x] T090 서버에 남는 미종료 run 정리 방식 확인: "버리기" 뒤 서버에 시작 영역만 남은 run(`endedAt` 없음)을 삭제할지·만료시킬지 001 담당과 정하고 research 15절 "확인 필요(001 담당)"를 결정으로 바꿈. 정리 API·배치가 필요하면 001 쪽 작업으로 넘기고(Jira 이슈 키를 research 15절에 적음) 009에서는 구현하지 않음. 결정 전 임시 동작(로컬만 삭제, 서버 시작 영역 유지)에서 001 `InitialRestore`와 `GET /me/runs`·011 기록 목록이 `endedAt` 없는 run을 완료 기록으로 보이지 않는지 확인해 `verification.md`에 남김 (`specs/009-run-result-report/research.md`, `specs/009-run-result-report/verification.md`)
- [x] T081 quickstart 명령(도메인·기능 단위 테스트, `connectedDebugAndroidTest` API 28·37, `connectedBenchmarkAndroidTest`, 서버 테스트와 `curl` 조회)을 모두 돌리고 명령·실행 일시·기기·통과/실패 수·벤치마크 값·quickstart 표와 다른 항목을 결과 기록 파일로 남기기 (`specs/009-run-result-report/verification.md`) — 2026-11-02 실행. API 37은 Espresso가 Android 17에서 돌지 않아 API 36으로 대신했고, 벤치마크는 10/30 실기기 값(`ReportBenchmark` UiAutomator 단언 실패는 T078 메모대로 남은 문제)을 썼다
- [x] T107 (T077 변경) `dragCursor`를 SC-006 조작에 맞춘다. 2026-11-02 지표 그래프가 "가로 끌기 = 시간 창 이동, 길게 누른 뒤 끌기 = 커서"로 바뀌어 지금 측정은 커서가 아니라 시간 창 이동을 잰다. `dragCursor`는 길게 누른 뒤 끌어 커서를 움직이고, 시간 창 이동은 `panWindow`로 따로 잰다. 실기기 `frameOverrunMs`(P50·P90·P99)를 결과 기록 파일에 남긴다 (`android/benchmark/src/main/kotlin/com/learnrun/benchmark/ReportBenchmark.kt`, `specs/009-run-result-report/verification.md`) (S15P31E104-421)

---

## Phase 9: 실서버 DEM 적재 (S15P31E104-198)

**Purpose**: 실서버에서만 할 수 있는 DEM 데이터 적재·서버 배포·실서버 확인. 처음에는 EC2 지급을 기다리려고 Phase 8과 이슈를 나눴다. 2026-11-03에 새 EC2를 기다리지 않고 지금 쓰는 개발 서버(`ssh K15E104`, learn-run.run)에 올리기로 정했다(김륜영).

- [x] T089 개발 서버(`ssh K15E104`, learn-run.run)에 DEM 데이터 적재·배포·실서버 확인: 한반도 범위 Copernicus GLO-30 타일(N33~N39, E124~E132)을 개발 서버 호스트 `/srv/learnrun/dem`에 받아 `learnrun.elevation.tile-dir`로 연결, 서버 배포, 앱 `API_BASE_URL`을 실서버로 바꾼 빌드에서 종료 처리가 `gapSource=DEM`·`elevationProfile`을 저장하는지와 응답 시간(1.5초 안)을 확인, 서버 로그에 좌표가 없는지 확인, 결과를 `verification.md`에 덧붙임. 2026-11-03 결정으로 새 EC2 지급을 기다리지 않는다 (`specs/009-run-result-report/verification.md`)

---

## 시간 표시 기준 통일 (S15P31E104-543)

- [x] T142 [US1] 결과·기록 상세에 이동 시간, 총 소요 시간, 근거가 있는 멈춤·일시정지, 목표·인정량·저장된 달성 여부와 종료 사유를 공통 표시한다. 러닝·워치·공유 카드의 elapsed 명칭을 총 소요 시간으로 맞추고 중첩 구간·앱 공백·옛 기록·목표 달성과 통과 판정 분리를 테스트한다. (`android/core/domain/`, `android/core/data/`, `android/core/designsystem/`, `android/feature/report/`, `android/feature/records/`, `android/feature/tracking/`, `android/wear/`) (S15P31E104-543)

## Phase 10: User Story 6 - 결과 화면과 기록 상세에서 같은 내용을 같은 순서로 본다 (Priority: P1) (S15P31E104-616)

**Goal**: 결과 화면과 기록 상세(기록 유지·기록 도전)를 같은 화면으로 합친다. 판정 카드는 목표 거리·목표 시간·후반 페이스 세 줄, 페이스 흐름은 3분·5분 평균 선, 경로는 판정 기준 페이스 색으로 보인다. 계산 설명은 i 버튼 설명 창으로 옮긴다(2026-11-16 결정).

**Independent Test**: 같은 기록을 러닝 결과와 기록 상세에서 열어 카드 종류·순서·값이 같은지, 늘리기·줄이기 통과·실패 기록에서 판정 줄과 실패 이유가 맞는지 확인한다.

- [x] T143 [US6] 경로를 판정 기준 페이스(3분 평균) 색으로 칠한다: `InRangeRatioCalculator.tone`·`PaceJudgementChart.spans`·`toneAt`, `RouteMapData.sections`, `RouteCanvas`·`KakaoRouteMap` 색 구간과 `RoutePaceLegend`, 결과 화면·기록 상세 지도에 같은 판정 그래프를 넘긴다. km 숫자 표시는 뺀다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/route/`, `android/app/src/main/kotlin/com/learnrun/app/map/RecordedRouteMap.kt`)
- [x] T144 [US6] 판정 그래프에 5분 평균 선과 유지 기준·후반 페이스 기준 점선을 더하고 추세선·추세 요약·범례·출발 구간 띠를 뺀다. 후반 페이스 기준을 처음 넘은 분을 함께 계산한다 (T109 변경) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/PaceJudgementChart.kt`, `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/PaceFlowChart.kt`)
- [x] T145 [P] [US6] 카드 제목 오른쪽 i 버튼과 아래에서 올라오는 설명 창을 공용 컴포넌트로 만들고 상태별 `@Preview`를 붙인다 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/LearnRunInfoSheet.kt`)
- [x] T146 [US6] 결과 상태를 새 판정 카드에 맞춘다: 목표 거리·목표 시간·후반 페이스 줄과 실패 이유(완주 → 목표 페이스 유지 → 후반 페이스 → 목표 기준), 페이스 흐름 한 줄 요약, 피로도 심박수·케이던스 시계열, 기록 카드에서 총 시간·멈춤·체중 출처를 뺀다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultUiState.kt`)
- [x] T147 [US6] 결과 화면을 새 순서로 다시 배치한다: 기록 종류 카드(날짜·XP 배지) → 기록 → 판정 → 페이스 흐름 → 달린 경로 → 피로도 → 코치 → 체감 강도 → 오늘의 한 장 → 공유하기. 디오라마 머리·큰 제목·자세히 보기·비교 대상 축하를 빼고, 판정·페이스 흐름·피로도 카드에 i 버튼 설명 창을 단다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultParts.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/sections/ResultSections.kt`, `android/feature/report/src/main/res/values/strings.xml`)
- [x] T148 [US6] 체감 강도는 한 번 고르면 바꿀 수 없게 하고, 고른 뒤에는 "3 · 적당해요"처럼 값만 보인다. 결과 화면에서 고르지 않았으면 기록 상세에서 한 번 고를 수 있다 (T052 변경) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/PerceivedExertionPicker.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/UpdatePerceivedExertionUseCase.kt`)
- [x] T149 [US6] 기록 상세에서 기록 유지·기록 도전 기록을 열면 결과 화면을 기록 상세 모드(뒤로 키, 저장 질문 없음)로 그린다. 측정 기록은 지금 011 상세를 그대로 쓴다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`, `android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`, `android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt`)
- [x] T150 [US6] 결과 화면·기록 상세 테스트를 새 구성에 맞추고 에뮬레이터에서 늘리기·줄이기 통과·실패·짧은 러닝을 확인한다 (`android/feature/report/src/test/`, `android/feature/records/src/test/`, `android/app/src/test/`)

**Checkpoint**: 같은 기록을 두 화면에서 열면 같은 카드가 같은 순서로 보인다.

---

## Phase 11: User Story 7 - 실력 측정 기록도 같은 카드 구성의 기록 상세로 본다 (Priority: P2) (S15P31E104-647)

**Goal**: 실력 측정 기록 상세를 기록 유지·기록 도전 상세와 같은 카드 모양·순서로 그리고, 판정 카드 자리에 측정 결과 카드를 둔다. 기록 상세에서는 자동 기록 카드·오늘의 한 장·공유하기를 뺀다. "첫 측정"·"재측정"은 모두 "실력 측정"으로 부른다(2026-11-16 결정, 시안 https://claude.ai/artifact/Fs8FZt1LzCrXiDdZnhMLWs).

**Independent Test**: 유효한 첫 실력 측정·다시 잰 실력 측정·무효 실력 측정 기록을 기록 상세에서 열어 기록 종류 → 기록 → 측정 결과 → 페이스 흐름 → 달린 경로 → 피로도 → 코치 → 체감 강도 순서와 측정 결과 줄이 맞는지, 기록 유지·기록 도전 상세에 자동 기록 카드·공유하기가 없는지 확인한다.

- [x] T151 [US7] 기록 상세(기록 유지·기록 도전)에서 자동 기록 카드·오늘의 한 장·공유하기를 뺀다. 러닝 직후 결과 화면은 그대로 둔다 (T149 변경) (`android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt`)
- [x] T152 [P] [US7] 사용자에게 보이는 "첫 측정"·"재측정"·기록 종류 "측정"을 "실력 측정"으로 바꾼다 (`android/**/src/main/res/values/strings.xml`, `android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt`, `web/features/`)
- [x] T153 [US7] 측정 결과 상태를 만든다: 쉬지 않고 달린 시간, 유효·무효, 이동 시간 10분·거리 300m 기준 줄, 첫 여정(여정 종류·1단계 목표·목표 페이스 범위) 또는 다시 잰 결과, 무효면 이유와 다음에 해 볼 것. 기록에 값이 없으면 그 줄을 뺀다 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultUiState.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)
- [x] T154 [US7] 측정 기록 상세를 결과 화면 상세 모드로 그린다: 기록 종류(실력 측정·XP 배지) → 기록 → 측정 결과(i 설명 창) → 페이스 흐름(3분 평균 선만) → 달린 경로 → 피로도 → 코치(AI 피드백만) → 체감 강도. 011 측정 상세를 대신한다 (T149 변경) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`, `android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt`)
- [x] T155 [US7] spec·문서를 맞춘다: 009 US7, 011 기록 상세 FR, 003 용어 "실력 측정", `docs/design/screens.md` (`specs/009-run-result-report/spec.md`, `specs/011-my-records/spec.md`, `specs/003-first-assessment/spec.md`, `docs/design/screens.md`)
- [x] T156 [US7] 테스트를 새 구성에 맞추고 에뮬레이터에서 첫 실력 측정·무효 측정·기록 도전 상세를 확인한다 (`android/feature/report/src/test/`, `android/feature/records/src/test/`, `android/app/src/test/`)
- [x] T157 [US7] 실력 측정 상세에서 코치 카드에 그릴 AI 피드백이 없으면 빈 카드를 두지 않고 카드째 뺀다 (T154 변경) (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`) (S15P31E104-655)
- [ ] T158 [US7] 기록 목록·상세의 측정 줄이 종류 표시 "실력 측정"을 되풀이하지 않게, 유효하면 줄을 두지 않고 무효면 "무효 · 사유"만 보인다 (T152 변경) (`android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt`) (S15P31E104-655)

**Checkpoint**: 실력 측정 기록도 다른 기록 상세와 같은 카드 구성으로 보이고, 앱 어디에도 "첫 측정"·"재측정"이 남지 않는다.

---

## Dependencies & Execution Order

### Phase 의존성

- **선행 spec**: 001 Setup·Foundational(계약 1.1.0 포함)이 끝나야 Phase 1을 시작한다. Foundational의 `FinalGapResolver`(T009)는 006 `GapCalculator`가 있어야 한다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다. 008 Foundational은 이 phase의 `MinutePaceSeries`(T010)를 기다린다.
- **US1(3)**: Foundational만 필요. MVP. 008·007·010·012 자리와 `FatigueFinalizer`는 null 모델·fake로 검증한다. T084는 T082·T042 이후. T087은 T008(`ReportRuleSet`) 이후, T088은 T087 이후. T044는 T087 이후(hold 해제·버리기 호출), T045는 T084 이후.
- **US2(4)**: Foundational 이후 시작 가능. 화면 연결(T052)은 T045 이후.
- **US3(5)**: 도메인 task(T053·T054·T057·T058)는 Foundational 이후 바로 가능. 화면 연결(T059)은 T052 이후(체감 강도 → 추천 재계산, US2-4).
- **US4(6)**: Foundational 이후 시작 가능. T065는 011 Foundational의 `LineChart`·`BarChart` 기본형 이후, T067은 T045 이후.
- **US5(7)**: Foundational 이후 시작 가능. T075는 T045 이후.
- **Polish(8)**: 대상 User Story가 끝난 뒤. T078은 T077 이후(같은 파일). T090은 T087 이후이고 001 담당 결정이 필요하다. T081은 Phase 8의 마지막이다. 실서버 DEM과 상관없이 Phase 8만으로 Done이 된다.
- **실서버 DEM 적재(9)**: T037·T038·T040 이후. T081 뒤에 하며 결과를 `verification.md`에 덧붙인다. 처음엔 EC2 지급을 기다렸으나 2026-11-03에 지금 개발 서버로 정했다. US1~US5와 Phase 8은 이 phase를 기다리지 않는다.
- `ResultViewModel.kt`를 고치는 T044·T052·T059·T075는 이 순서대로 한다.
- Setup의 T082는 다른 Setup task와 병렬로 할 수 있다.

### 다른 spec·계약 의존

- 001 계약 1.7.0의 선택 필드 `FixedTimeDistanceMeasurement.gapDistanceMeters`·`Report.paceCollapsed`가 먼저 들어와야 T131~T138을 시작한다. 필드 정의는 001, 계산·저장·판정·표시는 009가 맡는다. (2026-11-16 취소, S15P31E104-622)

- 004: `StageRepository.finalizeJudgement`, `judgement.status`. 그 전에는 fake로 검증하고 T080에서 실제 연동.
- 006: tracking 영역(경로·`pauses`·`segments`·기기 고도 `gapSplits`·`durationGoalAchieved`), `GapCalculator`(GAP 식은 이것 하나), `DistanceAccumulator`. 확정 `gapSplits`는 009 종료 처리만 다시 쓴다. 006 종료 저장(`RunEngine`·`RunRecovery`)은 이미 dev에 머지돼 있어 T086·T088이 그 코드를 고친다(짧은 기록 hold). 006 담당과 MR 리뷰로 맞춘다.
- 007: `IntervalSectionModel`, 빠른 구간 평균 달성률.
- 008: `FatigueFinalizer.finish(runId)`(종료 처리 4단계에서 한 번 호출), `FatigueSectionModel`·`ImprovementHint`. 008은 009 `MinutePaceSeries`를 쓴다. 그 전에는 null·fake로 검증.
- 010: `AiFeedbackSlot`, `FeedbackRepository.observe`. `ReportForFeedback`(T060)를 010이 읽는다.
- 011: `DistanceMilestoneRepository`(`observeForRun`, `markCelebrated`, `phrasesFor`)와 `POST /me/distance-milestones:sync`. 009는 축하 이력 API·테이블을 따로 만들지 않고 `celebratedAt`만 채운다. `LineChart`·`BarChart` 기본형은 011 Foundational이 만들고 009는 `LineChart`만 확장한다. 011은 009의 `SyncedMetricCharts`·`RouteCanvas`·`UpdatePerceivedExertionUseCase`를 그대로 쓴다.
- 012: `XpBadge`.
- 013: "워치만" 수신 완료 신호, 휴대폰 기준으로 보정한 심박 시각, 심박 backfill.
- 001 sync(짧은 기록 hold, T085·T087): `RunRepository.finish`에 `holdUpload` 인자 추가, `SyncCoordinatorImpl`의 run 행 건너뛰기 조건 추가, outbox 삭제 예외(`discard`, `SYNCING` 행 제외), 행이 없는 ack 무시. 서버에 시작 영역만 남는 run의 정리(삭제·만료)는 확인 필요(001 담당, research 15절, T090).
- 카카오맵(T082·T084): 지도 타일 요청으로 보이는 영역이 카카오로 가는 것이 001 research 9절 원칙에 맞는지 확인 필요(001 담당, research 5절). 결정 전까지 `learnrun.kakaoMapEnabled`(기본 off)를 켠 로컬 빌드에서만 카카오맵을 쓰고, release 빌드는 플래그를 켜지 않는다. 001이 정하기 전까지는 release 배포를 하지 않는다. `implementation`이라 플래그가 꺼져 있어도 release APK에 카카오 네이티브 라이브러리(arm64 약 19MB)가 들어가기 때문이다. 배포가 먼저 필요하면 T084에서 `debugImplementation`과 release용 빈 구현으로 나눈다.
- 013: "워치만" 짧은 기록에 hold를 걸지는 013이 정한다. 그 전까지는 hold 없이 "저장할까요?"만 묻고 "버리기"는 판정 없이 보관으로 처리한다(spec FR-006, research 15절).
- 001 계약 1.1.0(선행 조건): `Report.splitPaceCv`(새 필드, `splitPaceVariationSecPerKm`는 deprecated로 남고 009는 쓰지 않음), `Report.improvement`, `Report.gapSource`(`DEM`/`DEVICE`/`NONE`), `Report.elevationProfile`, `Tracking.segments`(`STOPPED_EXCLUDED`·`SIGNAL_LOST`·`HEADWIND`·`APP_GAP`). `Pause.kind`에는 새 값을 요청하지 않는다.

### Story 안 순서

- 테스트 → 모델 → 계산·정책 → 저장·use case → 화면 연결

---

## Parallel Example: User Story 1 테스트

```text
동시에 작성:
T017 ReportGoldenSampleTest.kt
T018 InRangeRatioCalculatorTest.kt
T019 SplitPaceVariationTest.kt
T020 TargetDistanceMeasurerTest.kt
T021 MetCalorieEstimatorTest.kt
T023 ElevationLookupTest.java (서버)
T025 ReportConsistencyValidatorTest.java (서버)
T028 SplitEvennessIndicatorTest.kt
T083 RouteMapSelectorTest.kt, RouteCanvasTest.kt
T085 UploadHoldRepositoryTest.kt, ShortRunPolicyTest.kt
T086 ShortRunHoldTest.kt (006)
```

## Parallel Example: User Story 1 구현

```text
도메인: T031 InRangeRatioCalculator, T032 SplitPaceVariation, T033 TargetDistanceMeasurer, T034 MetCalorieEstimator, T036 ReportRecordMapper
서버:   T037 DemTileStore, T039 ReportConsistencyValidator
UI:     T042 RouteMapRenderer·RouteCanvas, T043 sections/ → T084 KakaoRouteMap
보류:   T087 UploadHoldRepository·SyncCoordinator → T088 006 종료 연동
→ T035 ReportJudgementEngine → T041 FinalizeRunResultUseCase → T044 ResultViewModel → T045 ResultScreen
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup, Phase 2 Foundational
2. Phase 3 US1: 판정 값 계산·저장과 결과 화면
3. **멈추고 검증**: golden 10개 100% 일치(SC-002), 블록 순서 UI 테스트(인터벌 판정 줄 포함), 확정 `gapSplits` 한 번 쓰기, 004가 `passed`를 읽는지, 카카오맵 플래그가 꺼진 빌드(키가 있어도)에서 `RouteCanvas`, 짧은 기록이 답하기 전 서버로 나가지 않는지, DEM 조회를 로컬 서버로 확인

### 점진 추가

1. US2 체감 강도 → US3 고칠 점·추천(P1 범위 완성, 코칭 핵심)
2. US4 지표 그래프(011 Foundational의 `LineChart` 기본형이 있어야 한다)
3. US5 기록 카드
4. Polish → 성능 벤치마크(SC-001 종료·"워치만", SC-006), 문구 검사, 다른 spec 실제 연동, 검증 기록
5. Phase 9(T089)로 개발 서버에 DEM 데이터 적재·배포·실서버 확인(2026-11-03 결정, 새 EC2를 기다리지 않음)

### 완료 후 버그 보완 (S15P31E104-330)

- T025·T039 보완: 서버도 `shared/rules/report-rules.json`의 `recordChallengeRequiresTargetTime`을 읽는다. 기본값 true에서는 기존 목표 기록 조건을 유지하고, false에서는 앱과 같이 비율만 검사한다. 설정이 없거나 boolean이 아니면 서버 기동을 중단한다.
- 검증: `ReportTargetTimeRuleTest` 13개, `ReportRulesParityTest` 2개, `ReportConsistencyValidatorTest` 8개 통과. true·false 분기, 목표 기록 경계·누락, 잘못된 설정, 패키징된 공통 설정을 확인했고 `spotlessCheck`도 통과했다. 앱↔서버 실제 동기화와 CI 검증은 별도다.
