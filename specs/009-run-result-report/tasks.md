# Tasks: 달리기 결과 리포트

**Input**: `specs/009-run-result-report/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(모노레포, Room, `RunRepository.supplementReport`, `JudgementEngine`·`CalorieEstimator` port, `SampleRunGenerator`, `CoachPhraseRuleChecker`, 서버 공통 오류·인증)

**Tests**: SC-002가 손계산 100% 일치를 요구하고 plan·quickstart가 단위 테스트, golden 표본, Compose UI test, Macrobenchmark, 서버 Testcontainers·계약 테스트를 정했으므로 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶었다. 계산은 `android/core/domain/report`의 순수 함수, 차트·경로 그림은 011과 같이 쓰므로 `android/core/designsystem`, 화면·종료 처리는 `android/feature/report`, DEM 조회는 서버 `elevation` 패키지가 맡는다.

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
- 서버: `server/src/main/kotlin/com/learnrun/elevation/`, `server/src/main/kotlin/com/learnrun/run/report/`, `server/src/test/kotlin/com/learnrun/`
- 규칙 원본: `shared/rules/report-rules.json`, `shared/coach/coach-rules.json`

---

## Phase 1: Setup

**Purpose**: 009 모듈·패키지와 판정 기준 원본을 만든다. 저장소 전체 초기화는 001 Setup에서 끝났다고 본다.

- [ ] T001 `android/feature/report` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `android/feature/report/build.gradle.kts`에 `core:domain`·`core:data`·`core:designsystem`·Navigation Compose·Activity(`PickVisualMedia`) 의존성을 001 version catalog로 추가
- [ ] T002 [P] Macrobenchmark용 `android/benchmark` 모듈을 만들고 `android/settings.gradle.kts`에 등록, release 대상 앱 설정 (`android/benchmark/build.gradle.kts`)
- [ ] T003 [P] 서버 `elevation`·`run/report` 패키지를 만들고 `server/build.gradle.kts`에 `mil.nga:tiff` 의존성 추가
- [ ] T004 [P] research 13절 초안 값 전부와 `version: "report-1.0.0"`을 담은 `shared/rules/report-rules.json` 작성
- [ ] T005 `report-rules.json` 스키마 검사와 `ReportRuleSet` Kotlin 객체 생성 Gradle task를 `android/core/domain/build.gradle.kts`에 추가하고 검사 실패 시 빌드를 멈추게 설정

---

## Phase 2: Foundational

**Purpose**: 모든 User Story가 기다리는 GAP·1분 페이스 계산, 고도 조회 port, 009 추가 저장소, golden 표본 골격을 만든다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다.

- [ ] T006 [P] Minetti 비용식 GAP 거리, ±0.30 경사 자르기, 30m 평활화·20m 구간 경사, null 고도 구간을 "GAP 없음"으로 두는지 보는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/gap/GradeAdjustedPaceTest.kt`)
- [ ] T007 [P] 이동 시간 1분 창이 자동·수동 일시정지와 멈춤 구간을 빼고, 마지막 창을 실제 길이로 넣고, 위치를 잃은 창을 빼는지 보는 테스트 작성 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/gap/MinutePaceSeriesTest.kt`)
- [ ] T008 `ReportRuleSet` 구현과 JSON 생성 결과 연결 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportRuleSet.kt`)
- [ ] T009 [P] `GradeAdjustedPace.gapDistance`·`profileGrades`·`splits` 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/gap/GradeAdjustedPace.kt`)
- [ ] T010 [P] `MinutePaceSeries.build(route, pauses, grades?)` 구현. 008과 같이 쓰는 공개 함수 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/gap/MinutePaceSeries.kt`)
- [ ] T011 [P] `ReportResult`, `ReportDetail`, `Improvement`, `JudgementSkippedReason`, `GapSource`, `ElevationProfile`, `ElevationPoint` 타입 정의(data-model 1·2절) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/ReportModels.kt`)
- [ ] T012 [P] `ElevationRepository` port와 `run_elevation_profiles` Room entity·DAO 작성, 001 Room DB에 등록하고 migration 추가 (`android/core/data/src/main/kotlin/com/learnrun/core/data/elevation/`)
- [ ] T013 [P] `run_report_details` Room entity·DAO와 `ReportDetailRepository` 작성, 001 Room DB에 등록하고 migration 추가. 변동계수 컬럼 이름은 `splitPaceCv` (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/`)
- [ ] T014 [P] 고정 고도·`Unavailable`·지연을 고를 수 있는 `FakeElevationRepository` 작성 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/FakeElevationRepository.kt`)
- [ ] T015 [P] 손계산 표본 `G01`~`G10` 골격과 seed `9009`, clock `2026-10-20T06:00:00Z`, 목표 범위 `fast=360, slow=420` 기본값 작성 (`android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/ReportGoldenSamples.kt`)
- [ ] T016 `feature/report` Hilt 모듈 골격과 결과 화면 route `report/{runId}?entry=FINISH|RECORDS|NOTIFICATION` 등록 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/di/ReportModule.kt`, `android/feature/report/src/main/kotlin/com/learnrun/feature/report/navigation/ReportNavigation.kt`)

**Checkpoint**: 샘플 기록으로 GAP 1분 페이스를 만들 수 있고, 009 추가 저장소가 Room에 생긴다.

---

## Phase 3: User Story 1 - 달리기를 끝내면 목표 페이스 유지 결과와 요약을 바로 본다 (Priority: P1) 🎯 MVP

**Goal**: 종료 직후 범위 안 시간 비율·구간 페이스 변동계수·통과·목표 거리 실측 기록·칼로리를 계산해 001 report 영역에 한 번 쓰고, 판정 줄·경로·요약·자리 블록을 정해진 순서로 보여 준다.

**Independent Test**: `ReportGoldenSamples` 10개와 001 샘플을 넣어 비율·변동계수·통과가 손계산 값과 같고(SC-002), 결과 화면 블록이 screen-slots 순서대로 보이면 통과. 006 없이 검증한다.

### Tests for User Story 1

- [ ] T017 [P] [US1] 표본 `G01`~`G10` 입력·손계산 기대값을 채우고, 비율·변동계수를 소수 넷째 자리까지 비교하는 golden 테스트 작성(SC-002) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/ReportGoldenSampleTest.kt`)
- [ ] T018 [P] [US1] 범위 안 시간 비율 테스트 작성: 판정 창 0이면 null, 화면 백분율 내림(0.6958 → 69%) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/InRangeRatioCalculatorTest.kt`)
- [ ] T019 [P] [US1] 1km GAP 구간 변동계수 테스트 작성: 완주 구간만, 모표준편차 ÷ 평균, 2개 미만 null, 고름 정도 4%·8% 경계 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/SplitPaceVariationTest.kt`)
- [ ] T020 [P] [US1] 목표 거리 실측 기록 테스트 작성: 두 점 사이 시간 선형 보간, 일시정지·멈춤 제외 이동 시간, 못 채우면 null, 측정 기록도 계산 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/TargetDistanceMeasurerTest.kt`)
- [ ] T021 [P] [US1] MET 칼로리 테스트 작성: 2011 표 선형 보간, 6.4km/h 경계, 001 `NO_WEIGHT` 5km 30분 → MET 9.991·65kg·324.7kcal(±0.1)·`weightSource=DEFAULT`, 이동 시간 0이면 null (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/calorie/MetCalorieEstimatorTest.kt`)
- [ ] T022 [P] [US1] 판정 엔진 테스트 작성: 일반 `ratio ≥ 0.70`, RECORD 기록 도전 실측 기록·목표 기록 조건(FR-035), 측정은 비율·통과 null(`NO_TARGET_PACE`), 짧은 기록(500m·3분)과 004 목표 달성 예외, 인터벌 통과는 007 빠른 구간 평균 달성률, `durationGoalAchieved` 복사, 같은 입력 같은 결과 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngineTest.kt`)
- [ ] T023 [P] [US1] 서버 DEM 조회 테스트 작성: Testcontainers 없이 GeoTIFF 샘플 타일로 쌍선형 보간, 바다 점 null, 4,001개 400, 응답 `dataset`, 로그에 좌표 없음 (`server/src/test/kotlin/com/learnrun/elevation/ElevationLookupTest.kt`)
- [ ] T024 [P] [US1] `contracts/openapi.yaml`의 `lookupElevation` 계약 테스트 작성 (`server/src/test/kotlin/com/learnrun/elevation/ElevationContractTest.kt`)
- [ ] T025 [P] [US1] 서버 report 일관성 검사 테스트 작성: 비율 0.69 + `passed=true`, RECORD 도전 실측 null + `passed=true`, 확정 비율 변경 mutation을 각각 422(`REPORT_FINALIZED` 포함)로 거절 (`server/src/test/kotlin/com/learnrun/run/report/ReportConsistencyValidatorTest.kt`)
- [ ] T026 [P] [US1] 종료 처리 순서 테스트 작성: "워치만" 수신 미완료면 report 미작성·004 `PENDING`, DEM → GAP 확정 → 008 `FatigueFinalizer.finish` → `evaluate` → `supplementReport` 한 트랜잭션 → `StageRepository.finalizeJudgement`, DEM 실패 시 `gapSource=NONE`, 재열람에서는 실행하지 않음 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCaseTest.kt`)
- [ ] T027 [P] [US1] Compose UI 테스트 작성: 블록 순서(판정 줄 → 경로 → 요약 → `INTERVAL` → `FATIGUE` → 고칠 점 → 추천 → `AI_FEEDBACK` → 체감 강도 → 축하·카드·자세히 보기), 점수·별 없음, "목표 페이스로 달린 시간 88% · 기준 70%", 케이던스 없음 "측정 안 됨", 판정 중 "판정 중"·"계산 중", 무효 측정은 이유·"다시 재기"만, 짧은 기록 "저장할까요?", 자리 모델이 비어도 순서 유지 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ResultScreenTest.kt`)
- [ ] T028 [P] [US1] 비교 대상 축하 테스트 작성: 011 `DistanceMilestone`의 `celebratedAt`이 null인 행만 종료 직후 한 번 축하하고 `markCelebrated` 호출, 재열람·이미 축하한 대상은 축하 없음 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/CelebrationTest.kt`)
- [ ] T029 [P] [US1] 화면 이동 테스트 작성: `FINISH`·`NOTIFICATION` 닫기 → 홈(뒤로 가기로 결과 재진입 없음), `RECORDS` → 011 상세, 측정 기록 → 003 결과 route (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/ReportNavigationTest.kt`)

### Implementation for User Story 1

- [ ] T030 [P] [US1] 범위 안 시간 비율 계산기 구현. `inRangeMs`·`judgedMs`·`fastOutMs`·`slowOutMs`도 함께 반환 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/InRangeRatioCalculator.kt`)
- [ ] T031 [P] [US1] 구간 페이스 변동계수 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/SplitPaceVariation.kt`)
- [ ] T032 [P] [US1] 목표 거리 실측 기록 구현. 006과 같은 `DistanceAccumulator` 사용 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/TargetDistanceMeasurer.kt`)
- [ ] T033 [P] [US1] 001 `CalorieEstimator` 구현체로 MET 칼로리 추정기 구현, `metVersion = met-1.0.0` (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/calorie/MetCalorieEstimator.kt`)
- [ ] T034 [US1] 001 `JudgementEngine` 구현체로 `ReportJudgementEngine.evaluate(start, tracking, fatigue, elevation, rules)` 구현. 고칠 점은 스토리 3 전까지 `report.fix.none` 기본값을 넣는 선택기 인터페이스로 받는다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/judge/ReportJudgementEngine.kt`)
- [ ] T035 [P] [US1] 서버 DEM 타일 로더와 쌍선형 보간 구현. 임시 데이터셋 `copernicus-glo30`, 한반도 범위 타일 경로는 설정값 (`server/src/main/kotlin/com/learnrun/elevation/DemTileStore.kt`)
- [ ] T036 [US1] `POST /elevation:lookup` 컨트롤러·서비스 구현. 4,000점 초과 400, 좌표 로그·저장 없음 (`server/src/main/kotlin/com/learnrun/elevation/ElevationController.kt`)
- [ ] T037 [P] [US1] `ReportConsistencyValidator` 구현과 001 run sync의 report 영역 저장 경로에 연결 (`server/src/main/kotlin/com/learnrun/run/report/ReportConsistencyValidator.kt`)
- [ ] T038 [US1] `ElevationRepository` 구현: 10m 간격 최대 4,000점 표본 추출, timeout 1.5초·재시도 없음, 결과를 `run_elevation_profiles`에 저장하고 같은 기록은 저장값 반환, 실패는 `Unavailable` (`android/core/data/src/main/kotlin/com/learnrun/core/data/elevation/ElevationRepository.kt`)
- [ ] T039 [US1] 종료 처리 use case 구현: 013 수신 확인 → DEM 조회 → DEM GAP으로 `gapSplits` 확정해 tracking 영역에 한 번 쓰기 → 008 `FatigueFinalizer` → `evaluate` → `supplementReport`(report·칼로리·실측 기록·`ReportDetail`·outbox 한 트랜잭션) → 004 `finalizeJudgement` (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/FinalizeRunResultUseCase.kt`)
- [ ] T040 [P] [US1] 지도 없는 경로 그림 구현: `RouteMapRenderer` 인터페이스와 `RouteCanvas`(경로 선, 출발·도착 점, 연속 점 시각 차 10초 초과를 끊긴 구간으로 표시, 경로 없음 문구) (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route/RouteCanvas.kt`)
- [ ] T041 [P] [US1] 자리 렌더러 구현: `FATIGUE`(008 `FatigueSectionModel`), `INTERVAL`(007 `IntervalSectionModel`), `AI_FEEDBACK`(010 `AiFeedbackSlot` 4상태), `XP`(012 `XpBadge`). 모델이 null이면 블록을 그리지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/sections/`)
- [ ] T042 [US1] `ResultViewModel`과 `ResultUiState` 구현: Room 관찰, 004 `judgement.status`별 통과 자리(기록 도전은 judgement, 그 외 report `passed`), 인터벌 판정 줄은 "빠른 구간 평균 달성률 N% · 기준 70%", 짧은 기록 저장·버리기(서버 ack 전 기록만 로컬 삭제), 갱신된 자리만 다시 그림 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)
- [ ] T043 [US1] `ResultScreen` 구현: screen-slots 순서의 판정 줄·경로·요약(측정 안 됨 처리)·자리 블록·고칠 점 자리·체감 강도 자리, 무효 측정 화면, 측정 기록은 003 결과 흐름으로 넘김 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultScreen.kt`)
- [ ] T044 [US1] 비교 대상 축하 구현: 011 `DistanceMilestoneRepository.observeForRun`으로 `celebratedAt` null 행만 종료 직후 한 번 보이고 `markCelebrated`로 `MARK_CELEBRATED` sync. 009 전용 축하 API·테이블은 만들지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/CelebrationBanner.kt`)
- [ ] T045 [US1] FR-037 닫기 동작 구현: `FINISH`·`NOTIFICATION`은 `popUpTo(stage)`, `RECORDS`는 `popBackStack()`, `ASSESSMENT`는 003 route (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/navigation/ReportNavigation.kt`)

**Checkpoint**: 샘플 기록으로 판정 값이 손계산과 일치하고 결과 화면 블록이 순서대로 보인다. 004가 `passed`를 읽을 수 있다.

---

## Phase 4: User Story 2 - 얼마나 힘들었는지 토끼 표정으로 남긴다 (Priority: P1)

**Goal**: 결과 화면에서 체감 강도 1~5를 받아 001 `perceivedExertion`에 저장한다.

**Independent Test**: 결과 화면에서 표정을 고르면 1~5가 저장되고, 고르지 않고 나가면 null로 저장되면 통과.

### Tests for User Story 2

- [ ] T046 [P] [US2] Compose UI 테스트 작성: "힘들어요" → 4 저장·강조, 다른 표정으로 변경, 고르지 않고 닫기 → null, 무효 측정은 블록 없음 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/PerceivedExertionTest.kt`)
- [ ] T047 [P] [US2] 체감 강도 저장 use case 테스트 작성: `supplementReport`로 `perceivedExertion`만 바꾸고 확정 값(비율·통과·실측 기록·칼로리)은 그대로, 011 상세 진입에서도 같은 use case 사용 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/UpdatePerceivedExertionUseCaseTest.kt`)

### Implementation for User Story 2

- [ ] T048 [P] [US2] 체감 강도 저장 use case 구현. 011이 쓰도록 공개 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/UpdatePerceivedExertionUseCase.kt`)
- [ ] T049 [P] [US2] 토끼 표정 5단계(거뜬해요·괜찮아요·적당해요·힘들어요·한계예요) 선택 컴포넌트 구현 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/PerceivedExertionPicker.kt`)
- [ ] T050 [US2] `ResultScreen`·`ResultViewModel`에 체감 강도 블록 연결, 선택할 때마다 저장 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)

**Checkpoint**: 체감 강도가 기록에 남고 008(민감 기준)·011이 읽을 수 있다. 추천 재계산(US2-4)은 US3에서 연결한다.

---

## Phase 5: User Story 3 - 다음에 고칠 점 하나와 다음 달리기 추천을 받는다 (Priority: P1)

**Goal**: 고칠 점을 정확히 하나 고르고, 기록 유지·기록 도전·제안 없음 추천과 "알겠어요" 응답을 저장한다.

**Independent Test**: 피로 신호·비율·체감 강도·체크인 조합 샘플로 고칠 점 문구와 추천 종류가 quickstart US3 표대로 나오면 통과.

### Tests for User Story 3

- [ ] T051 [P] [US3] 고칠 점 선택 테스트 작성: 008 `ImprovementHint` → 변동계수 ≥ 0.08 → 범위 밖 시간 10% 이상이면 빠름·느림 중 긴 쪽 → 없음, 모든 표본에서 정확히 1개(SC-003) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/ImprovementSelectorTest.kt`)
- [ ] T052 [P] [US3] 추천 정책 테스트 작성: `CHALLENGE`·비율 ≥ 0.95·억제 없음일 때만 `CHALLENGE`, 억제 사유 `FATIGUE_SIGNAL`·`RPE_HIGH`·`CHECKIN_FATIGUE_HIGH`·`BELOW_THRESHOLD`·`NOT_CHALLENGE`, 측정 `NONE`, 억제 조건 하나라도 있으면 `CHALLENGE` 0건(SC-004) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicyTest.kt`)
- [ ] T053 [P] [US3] Compose UI 테스트 작성: 고칠 점 하나, 추천 문구와 "알겠어요" 버튼 하나, 체감 4~5 선택 시 추천이 `MAINTENANCE`로 바뀜, 닫을 때 `recommendationClosedAt` 확정, 004 예약 생성 0건 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/RecommendationTest.kt`)

### Implementation for User Story 3

- [ ] T054 [P] [US3] `report.fix.variation`·`report.fix.fast`·`report.fix.slow`·`report.fix.none`과 추천 문구를 코치 규칙 원본에 추가 (`shared/coach/coach-rules.json`)
- [ ] T055 [P] [US3] 고칠 점 선택기 구현하고 `ReportJudgementEngine`의 기본 선택기를 대체 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/ImprovementSelector.kt`)
- [ ] T056 [P] [US3] 추천 정책 구현. 008 신호는 저장된 `fatigueSignals`(또는 `FatigueSignalFeed.hasFatigueOrOverload`)로 판단 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/RecommendationPolicy.kt`)
- [ ] T057 [US3] `ResultViewModel`에 고칠 점·추천 블록 연결: 체감 강도를 고를 때 추천 재계산, "알겠어요" → `userChoice=ACKNOWLEDGED`·`chosenAt`, 화면 이탈 때 `recommendationClosedAt` 확정 후 재계산 중단, 004에 아무것도 넘기지 않음 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)
- [ ] T058 [US3] 010이 읽는 `ReportForFeedback` 매퍼 구현(`inRangeTimeRatio`, `passed`, `improvement.kind`·`phraseKey`·`numbers`, `recommendation.kind`·`reason`) (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/coaching/ReportForFeedback.kt`)

**Checkpoint**: P1 범위(US1~US3) 완성. 결과 화면에서 판정·요약·고칠 점·추천·체감 강도가 모두 동작한다.

---

## Phase 6: User Story 4 - 달린 뒤 지표 그래프로 흐름을 본다 (Priority: P2)

**Goal**: 페이스·GAP·케이던스·고도·심박을 같은 시간축의 작은 차트로 쌓고 공유 커서와 배경 띠를 그린다. 011도 같은 컴포넌트를 쓴다.

**Independent Test**: 1시간·2시간 샘플로 지표별 차트가 같은 시간축으로 쌓이고, 커서 값이 원본 값이며, 띠 시작·끝이 기록 구간과 일치하면 통과.

### Tests for User Story 4

- [ ] T059 [P] [US4] 차트 시리즈 테스트 작성: 페이스 10초 이동 평균, LTTB 지표당 600점 이하, 커서 값은 원본에서 이진 탐색, 신뢰 심박만, 값 없는 구간 `gaps`, 띠 `FIRST_KM`·`AFTER_FATIGUE`·`PAUSE`·`FAST`·`RECOVERY`·`TARGET_RANGE` 시작·끝이 기록 값과 100% 일치(SC-007), `HEADWIND`는 비움 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/chart/ChartSeriesBuilderTest.kt`)
- [ ] T060 [P] [US4] Compose UI 테스트 작성: 지표별 차트 세로 쌓기·한 차트에 단위 다른 선 없음, 20분 지점 탭 → 커서와 모든 지표 값, 인터벌 띠 추가, 고도 없음 "없음", 심박 backfill 뒤 빈 구간 채워짐 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/MetricDetailScreenTest.kt`)

### Implementation for User Story 4

- [ ] T061 [US4] `ChartSeriesBuilder.build(run, elevationProfile, fatigue, intervals)` 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/chart/ChartSeriesBuilder.kt`)
- [ ] T062 [P] [US4] 같은 Canvas 기반 선 차트 컴포넌트 구현. 축 서식·색 token·점 marker·접근성 설명 포함, 011 성장세·체중 추이도 쓸 수 있게 공개 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/LineChart.kt`)
- [ ] T063 [P] [US4] 같은 Canvas 기반 막대 차트 컴포넌트 구현. 011 요일별 막대·1km 구간 막대가 쓸 수 있게 공개 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/BarChart.kt`)
- [ ] T064 [US4] 쌓인 차트와 공유 커서 구현: 지표별 y축, 시간 구간 배경 띠, 누르기·끌기 위치를 `cursorAt` 하나로 공유, 선 `Path`는 데이터 변경 때만 생성, 커서는 `drawWithContent` 위 레이어만 다시 그림 (`android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/SyncedMetricCharts.kt`)
- [ ] T065 [US4] "자세히 보기" 지표 그래프 화면 구현과 결과 화면·011 상세 진입 연결, Room 갱신 시 늦게 온 심박 구간만 다시 그림 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/charts/MetricDetailScreen.kt`)

**Checkpoint**: 결과 화면과 011 상세에서 같은 그래프가 열린다.

---

## Phase 7: User Story 5 - 오늘의 한 장을 카드로 만들어 공유한다 (Priority: P3)

**Goal**: 사진 카드나 자동 카드를 만들어 공유 시트로 보내고 011 앨범에 넣는다.

**Independent Test**: 사진을 골라 카드 미리보기 → 공유 시트가 3번 탭 안에 열리고, 사진 없이 나가면 `AUTO` 카드가 저장되면 통과.

### Tests for User Story 5

- [ ] T066 [P] [US5] 카드 내용 테스트 작성: 스테이지·달린 시간·"목표 페이스로 달린 시간 N%"(내림, 비율 null이면 줄 생략)·선택한 비교 문구만, 좌표·경로·닉네임 없음(SC-008) (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/report/card/CardContentBuilderTest.kt`)
- [ ] T067 [P] [US5] Compose UI·계측 테스트 작성: "오늘의 한 장" → 사진 선택 → 공유 3번 탭 이내, 비교 문구 켜기, 결과 PNG에 EXIF·좌표 문자열 없음, 선택기 취소 → 자동 카드만, 사진 없이 닫기 → `AUTO` 저장 (`android/feature/report/src/androidTest/kotlin/com/learnrun/feature/report/RecordCardTest.kt`)

### Implementation for User Story 5

- [ ] T068 [P] [US5] `record_cards` Room entity·DAO와 `RecordCardRepository` 작성, 기록당 `AUTO`·`PHOTO` 각 1개(새로 만들면 교체), 001 Room DB 등록과 migration 추가. 서버 동기화 없음 (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/RecordCardEntity.kt`)
- [ ] T069 [P] [US5] 카드 내용 builder 구현 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/card/CardContentBuilder.kt`)
- [ ] T070 [US5] 카드 렌더러 구현: 미리보기 composable을 `rememberGraphicsLayer()`로 기록해 1080×1350 PNG 저장(사진은 Bitmap으로 다시 그려 EXIF 제거), 자동 카드는 디자인 시스템 배경 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/CardRenderer.kt`)
- [ ] T071 [US5] 카드 화면 구현: `PickVisualMedia(ImageOnly)` 사진 선택·취소 처리, 011 `DistanceMilestoneRepository.phrasesFor` 비교 문구 켜기·끄기, 미리보기 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/RecordCardScreen.kt`)
- [ ] T072 [US5] 공유 실행 구현: `FileProvider` URI로 `ACTION_SEND` + `Intent.createChooser`, `sharedAt` 갱신, manifest에 `FileProvider` 등록 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/ShareLauncher.kt`)
- [ ] T073 [US5] 결과 화면 이탈 때 사진 카드가 없으면 `AUTO` 카드를 만들어 저장하도록 `ResultViewModel`에 연결 (`android/feature/report/src/main/kotlin/com/learnrun/feature/report/ResultViewModel.kt`)

**Checkpoint**: 모든 User Story가 각자 동작한다.

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: 성능 검증, 문구 검사, 다른 spec과 실제 연동, 001 계약 개정 반영.

- [ ] T074 [P] 결과 화면 문구 전체(판정 줄·고칠 점·추천·카드·"측정 안 됨"·"판정 중")를 001 `CoachPhraseRuleChecker`로 검사하는 테스트 작성 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/ReportPhraseRuleTest.kt`)
- [ ] T075 [P] Macrobenchmark `finishToResult`(종료 → 판정 줄·경로·요약·고칠 점 3초 이내, DEM 1.4초 지연 fake, 중앙값·P90)와 `dragCursor`(2시간 기록 커서 드래그 프레임 드롭 0) 작성 (`android/benchmark/src/main/kotlin/com/learnrun/benchmark/ReportBenchmark.kt`)
- [ ] T076 008 실제 `FatigueFinalizer`·`FatigueSectionMapper`, 007 `IntervalSectionModel`, 010 `FeedbackRepository.observe`, 012 `XpBadge`를 fake 대신 연결하는 통합 테스트 작성 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/ReportSlotsIntegrationTest.kt`)
- [ ] T077 004 `StageRepository.finalizeJudgement`·`judgement.status`와 실제 연동해 기록 도전 통과 → 승급, 추천 응답으로 예약이 생기지 않음(SC-004)을 확인하는 통합 테스트 작성 (`android/feature/report/src/test/kotlin/com/learnrun/feature/report/StageJudgementIntegrationTest.kt`)
- [ ] T078 001 계약 1.1.0의 `Report.splitPaceCv`(기존 `splitPaceVariationSecPerKm` 개명) 필드 필요: 개정 뒤 report 동기화 매핑을 새 이름으로 바꾸기 (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/ReportSyncMapper.kt`)
- [ ] T079 001 계약 1.1.0의 `Report.reportDetail`·`Report.elevationProfile` 선택 필드 필요: 개정 뒤 `ReportDetail`·`ElevationProfile`을 run sync에 실어 보내고 다른 기기에서 복원 (`android/core/data/src/main/kotlin/com/learnrun/core/data/report/ReportSyncMapper.kt`)
- [ ] T080 quickstart 명령(도메인·기능 단위 테스트, `connectedDebugAndroidTest` API 28·37, `connectedBenchmarkAndroidTest`, 서버 테스트와 `curl` 조회)을 모두 돌려 표의 기대 결과와 일치하는지 확인 (`specs/009-run-result-report/quickstart.md`)

---

## Dependencies & Execution Order

### Phase 의존성

- **선행 spec**: 001 Setup·Foundational이 끝나야 Phase 1을 시작한다.
- **Setup(1)** → **Foundational(2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다.
- **US1(3)**: Foundational만 필요. MVP. 008·007·010·012 자리는 null 모델로 검증한다.
- **US2(4)**: Foundational 이후 시작 가능. 화면 연결(T050)은 T043 이후.
- **US3(5)**: 도메인 task(T051·T052·T055·T056)는 Foundational 이후 바로 가능. 화면 연결(T057)은 T050 이후(체감 강도 → 추천 재계산, US2-4).
- **US4(6)**: Foundational 이후 시작 가능. T065는 T043 이후.
- **US5(7)**: Foundational 이후 시작 가능. T073은 T043 이후.
- **Polish(8)**: 대상 User Story가 끝난 뒤.
- `ResultViewModel.kt`를 고치는 T042·T050·T057·T073은 이 순서대로 한다.

### 다른 spec·계약 의존

- 004: `StageRepository.finalizeJudgement`, `judgement.status`. 그 전에는 fake로 검증하고 T077에서 실제 연동.
- 006: tracking 영역(경로·구간·일시정지·멈춤·`durationGoalAchieved`), `DistanceAccumulator`. GAP 계산식이 006 `GapCalculator`(±0.25, 30m 창)와 009 `GradeAdjustedPace`(±0.30, 20m 구간)로 갈려 있어 구현 전 한쪽으로 맞춰야 한다.
- 007: `IntervalSectionModel`, 빠른 구간 평균 달성률.
- 008: `FatigueFinalizer.finish`, `FatigueSectionModel`·`ImprovementHint`. 그 전에는 null·fake로 검증.
- 010: `AiFeedbackSlot`, `FeedbackRepository.observe`. `ReportForFeedback`(T058)를 010이 읽는다.
- 011: `DistanceMilestoneRepository`(`observeForRun`, `markCelebrated`, `phrasesFor`)와 `POST /me/distance-milestones:sync`. 009는 축하 이력 API·테이블을 따로 만들지 않고 `celebratedAt`만 채운다. 011은 009의 `SyncedMetricCharts`·`LineChart`·`BarChart`·`RouteCanvas`·`UpdatePerceivedExertionUseCase`를 그대로 쓴다.
- 012: `XpBadge`.
- 013: "워치만" 수신 완료 신호, 심박 backfill.
- 001 계약 1.1.0 요청(모아 둔 것):
  - `Report.splitPaceCv` 개명 — T078 (개정 전에는 기존 자리에 0~1 변동계수를 넣는다)
  - `Report.reportDetail`·`Report.elevationProfile` 선택 필드 — T079 (개정 전에는 Room에만 둔다)
  - 맞바람 구간 목록 — 생기기 전까지 `HEADWIND` 띠를 그리지 않는다
  - `Pause.kind`의 멈춤 값 — 008 요청과 같음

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
T023 ElevationLookupTest.kt (서버)
T025 ReportConsistencyValidatorTest.kt (서버)
```

## Parallel Example: User Story 1 구현

```text
도메인: T030 InRangeRatioCalculator, T031 SplitPaceVariation, T032 TargetDistanceMeasurer, T033 MetCalorieEstimator
서버:   T035 DemTileStore, T037 ReportConsistencyValidator
UI:     T040 RouteCanvas, T041 sections/
→ T034 ReportJudgementEngine → T039 FinalizeRunResultUseCase → T042 ResultViewModel → T043 ResultScreen
```

---

## Implementation Strategy

### MVP (User Story 1만)

1. Phase 1 Setup, Phase 2 Foundational
2. Phase 3 US1: 판정 값 계산·저장과 결과 화면
3. **멈추고 검증**: golden 10개 100% 일치(SC-002), 블록 순서 UI 테스트, 004가 `passed`를 읽는지 확인

### 점진 추가

1. US2 체감 강도 → US3 고칠 점·추천(P1 범위 완성, 코칭 핵심)
2. US4 지표 그래프(011 상세가 같은 컴포넌트를 쓰므로 011보다 먼저 끝내는 편이 좋다)
3. US5 기록 카드
4. Polish → 성능 벤치마크(SC-001·SC-006), 문구 검사, 다른 spec 실제 연동, 001 1.1.0 반영
